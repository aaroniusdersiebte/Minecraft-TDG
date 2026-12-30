package com.chaosstream;

import com.chaosstream.bridge.CommandDedupe;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.viewer.CommandResultManager;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileReader;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FileWatcher {
    private static final String COMMANDS_DIR = "chaos-commands";
    private static final Gson GSON = new Gson();

    private final ChaosManager chaosManager;
    private final SpawnHandler spawnHandler;
    private Thread watcherThread;
    private final AtomicBoolean running = new AtomicBoolean(false);

    // WICHTIG: Track verarbeitete Dateien um doppelte Verarbeitung zu verhindern
    // Dateiname -> Zeitstempel der Verarbeitung (ms); abgelaufene Einträge werden beim Prüfen entfernt
    private final Map<String, Long> recentlyProcessed = new ConcurrentHashMap<>();
    private static final long RECENTLY_PROCESSED_TTL_MS = 5000; // 5 Sekunden

    private final CommandDedupe dedupe = new CommandDedupe(new File("chaos-commands-seen.json"));

    public FileWatcher(ChaosManager chaosManager, SpawnHandler spawnHandler) {
        this.chaosManager = chaosManager;
        this.spawnHandler = spawnHandler;

        // Create commands directory if it doesn't exist
        File dir = new File(COMMANDS_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
            ChaosMod.LOGGER.info("Created commands directory: {}", dir.getAbsolutePath());
        }
    }

    public void start() {
        if (running.get()) {
            ChaosMod.LOGGER.warn("File watcher already running");
            return;
        }

        running.set(true);

        // WICHTIG: Initial Scan für existierende Dateien BEVOR Watcher startet!
        // Verarbeite alle JSON-Dateien die bereits im Ordner liegen
        processExistingFiles();

        watcherThread = new Thread(this::watchDirectory, "ChaosStream-FileWatcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        ChaosMod.LOGGER.info("File watcher started, monitoring: {}", new File(COMMANDS_DIR).getAbsolutePath());
    }

    public void stop() {
        running.set(false);
        if (watcherThread != null) {
            watcherThread.interrupt();
            try {
                watcherThread.join(2000); // MP9: kein Command darf in den nächsten GameContext rutschen
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        ChaosMod.LOGGER.info("File watcher stopped");
    }

    /**
     * Verarbeitet alle existierenden JSON-Dateien beim Start
     * Alte Files (>5 Minuten) werden gelöscht um doppelte Verarbeitung zu vermeiden
     */
    private void processExistingFiles() {
        File dir = new File(COMMANDS_DIR);
        if (!dir.exists() || !dir.isDirectory()) {
            return;
        }

        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null || files.length == 0) {
            ChaosMod.LOGGER.info("No existing command files found in {}", COMMANDS_DIR);
            return;
        }

        long currentTime = System.currentTimeMillis();
        long fiveMinutesAgo = currentTime - (5 * 60 * 1000); // 5 Minuten in Millisekunden

        int processedCount = 0;
        int deletedCount = 0;

        ChaosMod.LOGGER.info("Found {} existing command file(s) - checking age...", files.length);
        for (File file : files) {
            long fileAge = file.lastModified();

            if (fileAge < fiveMinutesAgo) {
                // Alte Datei - lösche sie
                if (file.delete()) {
                    ChaosMod.LOGGER.debug("Deleted old command file: {} (älter als 5 Minuten)", file.getName());
                    deletedCount++;
                } else {
                    ChaosMod.LOGGER.warn("Konnte alte Datei nicht löschen: {}", file.getName());
                }
            } else {
                // Neue Datei - verarbeite sie
                ChaosMod.LOGGER.debug("Processing existing file: {}", file.getName());
                processCommandFile(file);
                processedCount++;
            }
        }
        ChaosMod.LOGGER.info("Finished processing existing command files: {} verarbeitet, {} alte gelöscht",
            processedCount, deletedCount);
    }

    private void watchDirectory() {
        try {
            Path path = Paths.get(COMMANDS_DIR);
            WatchService watchService = FileSystems.getDefault().newWatchService();
            // WICHTIG: CREATE + MODIFY weil Windows CMD "echo > file" manchmal MODIFY statt CREATE auslöst!
            // Doppeltes Processing wird durch File.delete() verhindert (Datei wird nach Verarbeitung gelöscht)
            path.register(watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY);

            ChaosMod.LOGGER.info("Watching for command files in: {} (CREATE + MODIFY events)", path.toAbsolutePath());

            while (running.get()) {
                WatchKey key;
                try {
                    key = watchService.poll(java.util.concurrent.TimeUnit.SECONDS.toMillis(1),
                                          java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    break;
                }

                if (key == null) continue;

                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();

                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        continue;
                    }

                    @SuppressWarnings("unchecked")
                    WatchEvent<Path> ev = (WatchEvent<Path>) event;
                    Path filename = ev.context();

                    // Only process .json files
                    if (filename.toString().endsWith(".json")) {
                        Path fullPath = path.resolve(filename);
                        processCommandFile(fullPath.toFile());
                    }
                }

                key.reset();
            }

            watchService.close();
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Error in file watcher", e);
        }
    }

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final int INITIAL_DELAY_MS = 300;
    private static final int RETRY_DELAY_MS = 300;
    private static final String ERROR_DIR = COMMANDS_DIR + "/error";

    private void processCommandFile(File file) {
        try {
            String fileName = file.getName();

            // WICHTIG: Verhindere doppelte Verarbeitung (CREATE + MODIFY Events)
            long now = System.currentTimeMillis();
            recentlyProcessed.values().removeIf(ts -> now - ts > RECENTLY_PROCESSED_TTL_MS);
            if (recentlyProcessed.containsKey(fileName)) {
                ChaosMod.LOGGER.debug("File {} already processed recently, skipping", fileName);
                return;
            }

            // Wait a bit to ensure file is fully written (erhöht von 100ms auf 300ms)
            Thread.sleep(INITIAL_DELAY_MS);

            // WICHTIG: Prüfe ob Datei existiert (könnte bereits verarbeitet+gelöscht sein bei MODIFY Events)
            if (!file.exists()) {
                ChaosMod.LOGGER.debug("File {} no longer exists (already processed)", fileName);
                return;
            }

            // WICHTIG: Prüfe ob Datei lesbar ist (könnte noch geschrieben werden)
            if (!file.canRead() || file.length() == 0) {
                ChaosMod.LOGGER.debug("File {} not ready yet (unreadable or empty)", fileName);
                return;
            }

            // Markiere als verarbeitet (Eintrag läuft nach RECENTLY_PROCESSED_TTL_MS ab)
            recentlyProcessed.put(fileName, System.currentTimeMillis());

            // Retry-Mechanismus für Race-Condition mit Streamerbot
            JsonObject json = null;
            Exception lastException = null;

            for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
                try (FileReader reader = new FileReader(file)) {
                    json = GSON.fromJson(reader, JsonObject.class);

                    if (json != null && json.has("command")) {
                        // Erfolg - breche Retry-Loop ab
                        break;
                    } else {
                        ChaosMod.LOGGER.debug("Attempt {}/{}: JSON parsed but invalid, retrying...",
                            attempt, MAX_RETRY_ATTEMPTS);
                        json = null;
                    }
                } catch (Exception e) {
                    lastException = e;
                    ChaosMod.LOGGER.debug("Attempt {}/{}: Failed to parse JSON ({}), retrying...",
                        attempt, MAX_RETRY_ATTEMPTS, e.getMessage());
                }

                // Warte vor nächstem Versuch (außer beim letzten)
                if (attempt < MAX_RETRY_ATTEMPTS) {
                    Thread.sleep(RETRY_DELAY_MS);

                    // Prüfe ob Datei noch existiert
                    if (!file.exists()) {
                        ChaosMod.LOGGER.debug("File {} disappeared during retry", fileName);
                        return;
                    }
                }
            }

            // Prüfe ob Parsing erfolgreich war
            if (json == null || !json.has("command")) {
                ChaosMod.LOGGER.warn("Failed to parse command file after {} attempts: {}",
                    MAX_RETRY_ATTEMPTS, file.getName());
                if (lastException != null) {
                    ChaosMod.LOGGER.warn("Last error: {}", lastException.getMessage());
                }
                moveToErrorDir(file);
                return;
            }

            ChaosMod.LOGGER.debug("Processing command file: {}", file.getName());
            dispatch(json);

            // Delete the processed file
            if (file.delete()) {
                ChaosMod.LOGGER.debug("Deleted processed command file: {}", file.getName());
            }
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Error processing command file: {}", file.getName(), e);
            // Verschiebe fehlerhafte Dateien in error/ statt zu löschen
            moveToErrorDir(file);
        }
    }

    /**
     * Gemeinsamer Weg für Commands aus Datei und WebSocket-Bridge (MP6): Duplikat-Schutz,
     * Stream-Sicherheit, Ausführung. Synchronisiert, damit beide Quellen nie parallel laufen;
     * darf deshalb nie auf den Server-Thread warten.
     *
     * @param json Command-JSON mit Feld "command"
     */
    public synchronized void dispatch(JsonObject json) {
        String command = json.get("command").getAsString();
        String commandId = json.has("command_id") && !json.get("command_id").isJsonNull()
                ? json.get("command_id").getAsString() : null;
        if (commandId != null && !dedupe.markIfNew(commandId, System.currentTimeMillis())) {
            ChaosMod.LOGGER.debug("Command {} ({}) schon ausgeführt", command, commandId);
            return;
        }

        // MS1/MS2/MS3: Klemmwerte, Pause-Puffer, Schutzschild, Cooldown
        if (com.chaosstream.safety.StreamSafety.intercept(command, json)) {
            return;
        }

        NightLogSummary.countCommand();
        try {
            handleCommand(command, json);
        } catch (Exception e) {
            // MZ1: Zuschauer bekommt Rückmeldung + Erstattung statt Funkstille
            if (commandId != null) {
                String viewer = json.has("viewer_name") && !json.get("viewer_name").isJsonNull()
                        ? json.get("viewer_name").getAsString() : null;
                CommandResultManager.getInstance().fail(commandId, command, viewer,
                    "internal_error", "Befehl konnte nicht ausgefuehrt werden.");
            }
            throw e;
        }
    }

    /**
     * Verschiebt eine fehlerhafte Datei in den error/ Ordner zur späteren Analyse
     * statt sie zu löschen.
     */
    private void moveToErrorDir(File file) {
        try {
            File errorDir = new File(ERROR_DIR);
            if (!errorDir.exists()) {
                errorDir.mkdirs();
            }

            // Füge Timestamp hinzu um Überschreiben zu vermeiden
            String timestamp = String.valueOf(System.currentTimeMillis());
            String errorFileName = timestamp + "_" + file.getName();
            File errorFile = new File(errorDir, errorFileName);

            if (file.renameTo(errorFile)) {
                ChaosMod.LOGGER.info("Moved failed command file to: {}", errorFile.getPath());
            } else {
                // Fallback: Löschen wenn Verschieben fehlschlägt
                ChaosMod.LOGGER.warn("Could not move file to error dir, deleting: {}", file.getName());
                file.delete();
            }
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Error moving file to error dir", e);
            file.delete();
        }
    }

    /** Erster nicht-leerer String aus den Feldern (für den Event-Ticker), "unknown" zählt nicht. */
    private static String tickerName(JsonObject data, String... keys) {
        for (String key : keys) {
            if (data.has(key) && data.get(key).isJsonPrimitive()) {
                String value = data.get(key).getAsString();
                if (!value.isBlank() && !value.equalsIgnoreCase("unknown")) return value;
            }
        }
        return null;
    }

    /**
     * MS1: Führt einen nach der Pause nachgespielten Command aus (Server-Thread, ohne erneute Prüfung).
     *
     * @param command Command-Name
     * @param data    Command-JSON
     */
    public void replayCommand(String command, JsonObject data) {
        NightLogSummary.countCommand();
        handleCommand(command, data);
    }

    /**
     * MG9: Stimmen zur Kartenwahl. Sammelform {@code {round_id, votes:{zuschauer:1-3}}} (Visualizer,
     * Stimmen alter Runden verfallen) oder einzeln {@code {viewer_name, choice}}.
     */
    private void handleCardVote(JsonObject data, String commandId) {
        var cards = com.chaosstream.cards.UpgradeCardManager.getInstance();
        int counted = 0;
        boolean current = !data.has("round_id") || data.get("round_id").getAsLong() == cards.getRoundId();
        if (current && data.has("votes") && data.get("votes").isJsonObject()) {
            for (var entry : data.getAsJsonObject("votes").entrySet()) {
                if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isNumber()
                        && cards.vote(entry.getKey(), entry.getValue().getAsInt())) {
                    counted++;
                }
            }
        } else if (current && data.has("viewer_name") && data.has("choice")) {
            if (cards.vote(data.get("viewer_name").getAsString(), data.get("choice").getAsInt())) counted++;
        }
        CommandResultManager results = CommandResultManager.getInstance();
        if (counted > 0) {
            results.success(commandId, "card_vote", null, counted + " Stimme(n) gezählt.");
        } else {
            results.fail(commandId, "card_vote", null, "no_vote_open", "Gerade läuft keine passende Kartenwahl.");
        }
    }

    private void handleCommand(String command, JsonObject data) {
        // MZ1: Visualizer setzt command_id → Ergebnis landet in command-results.json
        final String commandId = data.has("command_id") && !data.get("command_id").isJsonNull()
                ? data.get("command_id").getAsString() : null;
        final CommandResultManager results = CommandResultManager.getInstance();
        // MO2 Event-Ticker: Zuschauer-Aktionen fürs Overlay
        try {
            String who = tickerName(data, "viewer_name", "user", "username", "triggered_by", "source");
            int tickerAmount = data.has("amount") && data.get("amount").isJsonPrimitive() ? data.get("amount").getAsInt() : 0;
            com.chaosstream.overlay.EventTicker.onCommand(command.toLowerCase(), who, tickerAmount);
        } catch (Exception e) {
            ChaosMod.LOGGER.debug("Event-Ticker: Command {} nicht abbildbar", command, e);
        }
        switch (command.toLowerCase()) {
            case "add_chaos":
                int amount = data.has("amount") ? data.get("amount").getAsInt() : 10;
                String source = data.has("source") ? data.get("source").getAsString() : "unknown";
                chaosManager.addChaos(amount);
                ChaosMod.LOGGER.debug("Added {} chaos from source: {}", amount, source);
                break;

            case "spawn_creeper":
                String creeperPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueCreeperSpawn(creeperPlayer);
                ChaosMod.LOGGER.debug("Queued creeper spawn for player: {}", creeperPlayer);
                break;

            case "spawn_lootbox":
                String lootboxPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueLootboxSpawn(lootboxPlayer);
                ChaosMod.LOGGER.debug("Queued lootbox spawn for player: {}", lootboxPlayer);
                break;

            case "create_villager":
                String villagerName = data.has("name") ? data.get("name").getAsString() : "Viewer";
                String villagerPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueVillagerSpawn(villagerName, villagerPlayer);
                ChaosMod.LOGGER.debug("Queued villager spawn with name: {} for player: {}", villagerName, villagerPlayer);
                break;

            case "spawn_worker":
                String workerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : "Worker";
                // Visualizer schreibt "npc_class", Fallback auf "class" für Kompatibilität
                String workerClass = data.has("npc_class") && !data.get("npc_class").isJsonNull()
                        ? data.get("npc_class").getAsString()
                        : (data.has("class") ? data.get("class").getAsString() : "stone_miner");
                String workerPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueWorkerSpawn(workerName, workerClass, workerPlayer, commandId);
                ChaosMod.LOGGER.debug("Queued worker spawn: {} (Class: {}) for player: {}", workerName, workerClass, workerPlayer);
                break;

            case "change_class":
                String viewerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : null;
                String newClass = data.has("new_class") ? data.get("new_class").getAsString() : null;

                if (viewerName != null && newClass != null) {
                    ClassChangeManager classChangeManager = ClassChangeManager.getInstance();
                    com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();

                    // Check Cooldown
                    if (!classChangeManager.canChangeClass(viewerName)) {
                        ChaosMod.LOGGER.warn("Viewer {} hat noch Cooldown für Klassen-Wechsel!", viewerName);
                        results.fail(commandId, "change_class", viewerName, "cooldown",
                            "Klassenwechsel noch im Cooldown - bitte spaeter erneut.");
                        break;
                    }

                    // Parse neue Klasse (Validierung)
                    com.chaosstream.npc.NPCClass targetClass = com.chaosstream.npc.NPCClass.fromString(newClass);
                    if (targetClass == null) {
                        ChaosMod.LOGGER.warn("Ungültige NPC-Klasse: {}", newClass);
                        results.fail(commandId, "change_class", viewerName, "invalid_class", "Ungueltige Klasse: " + newClass);
                        break;
                    }

                    // Führe Klassen-Wechsel durch
                    boolean success = npcManager.changeNPCClass(viewerName, newClass);

                    if (success) {
                        classChangeManager.applyClassChange(viewerName);
                        ChaosMod.LOGGER.debug("Viewer {} hat Klasse gewechselt zu: {}", viewerName, newClass);
                        results.success(commandId, "change_class", viewerName,
                            "Dein NPC ist jetzt " + targetClass.getDisplayName() + ".");
                    } else {
                        ChaosMod.LOGGER.warn("Klassen-Wechsel fehlgeschlagen für Viewer: {}", viewerName);
                        results.fail(commandId, "change_class", viewerName, "no_npc",
                            "Klassenwechsel nicht moeglich - kein lebender NPC gefunden.");
                    }
                } else {
                    ChaosMod.LOGGER.warn("change_class command missing viewer_name or new_class!");
                }
                break;

            case "card_vote": // MG9
                handleCardVote(data, commandId);
                break;

            case "levelup_choice":
                String levelUpViewer = data.has("viewer_name") ? data.get("viewer_name").getAsString() : null;
                int choiceId = data.has("choice") ? data.get("choice").getAsInt() : -1;

                if (levelUpViewer != null && choiceId >= 1 && choiceId <= 3) {
                    com.chaosstream.npc.stats.XPManager.ChoiceResult choice =
                        com.chaosstream.npc.stats.XPManager.getInstance().processLevelUpChoiceDetailed(levelUpViewer, choiceId);
                    if (choice.success()) {
                        ChaosMod.LOGGER.debug("Level-Up Choice verarbeitet: {} wählte Option {}", levelUpViewer, choiceId);
                        results.success(commandId, "levelup_choice", levelUpViewer, choice.message());
                    } else {
                        ChaosMod.LOGGER.warn("Level-Up Choice fehlgeschlagen für {} ({})", levelUpViewer, choice.reason());
                        results.fail(commandId, "levelup_choice", levelUpViewer, choice.reason(), choice.message());
                    }
                } else {
                    results.fail(commandId, "levelup_choice", levelUpViewer, "invalid_choice", "Bitte !upgrade 1, 2 oder 3.");
                    ChaosMod.LOGGER.warn("levelup_choice command missing viewer_name or invalid choice ({})", choiceId);
                }
                break;

            case "award_xp":
                String xpViewer = data.has("viewer_name") ? data.get("viewer_name").getAsString() : null;
                int xpAmount = data.has("amount") ? data.get("amount").getAsInt() : 100;
                String xpSource = data.has("source") ? data.get("source").getAsString() : "test";

                if (xpViewer != null) {
                    // Finde Worker via ViewerName
                    NPCManager npcManager = NPCManager.getInstance();
                    WorkerNPC worker = npcManager.getAllWorkers().stream()
                        .filter(w -> w.getViewerName().equalsIgnoreCase(xpViewer))
                        .findFirst()
                        .orElse(null);

                    if (worker != null) {
                        com.chaosstream.npc.stats.XPManager.getInstance().awardXP(worker.getUuid(), xpAmount, xpSource);
                        ChaosMod.LOGGER.debug("Awarded {} XP to {} (Source: {})", xpAmount, xpViewer, xpSource);
                    } else {
                        ChaosMod.LOGGER.warn("Worker {} not found for XP award", xpViewer);
                    }
                } else {
                    ChaosMod.LOGGER.warn("award_xp command missing viewer_name");
                }
                break;

            case "reset_chaos":
                chaosManager.reset();
                ChaosMod.LOGGER.info("Chaos level reset");
                break;

            case "get_chaos":
                ChaosMod.LOGGER.info("Current chaos level: {} (Total: {})",
                    chaosManager.getChaosLevel(), chaosManager.getTotalChaos());
                break;

            // === CHAOS CHECK SYSTEM ===
            case "trigger_chaos_check":
                // Manueller Chaos-Check Trigger (für Testing)
                String testMode = data.has("mode") ? data.get("mode").getAsString() : "normal";
                if (ChaosMod.getServer() != null) {
                    ChaosCheckManager.getInstance().forceCheckWithTestStats(ChaosMod.getServer(), testMode);
                    ChaosMod.LOGGER.debug("Chaos-Check manuell getriggert (Modus: {})", testMode);
                } else {
                    ChaosMod.LOGGER.warn("Server nicht verfügbar für Chaos-Check!");
                }
                break;

            // Trolling Commands
            case "spawn_tnt":
                String tntPlayer = data.has("player") ? data.get("player").getAsString() : null;
                int tntCount = data.has("count") ? data.get("count").getAsInt() : 3;
                int fuseTicks = data.has("fuse") ? data.get("fuse").getAsInt() : 80;
                spawnHandler.queueTNTSpawn(tntPlayer, tntCount, fuseTicks);
                ChaosMod.LOGGER.debug("Queued TNT spawn (count: {}) for player: {}", tntCount, tntPlayer);
                break;

            case "random_teleport":
                String teleportPlayer = data.has("player") ? data.get("player").getAsString() : null;
                int teleportRadius = data.has("radius") ? data.get("radius").getAsInt() : 150;
                spawnHandler.queueRandomTeleport(teleportPlayer, teleportRadius);
                ChaosMod.LOGGER.debug("Queued random teleport (radius: {}) for player: {}", teleportRadius, teleportPlayer);
                break;

            case "change_weather":
                String weatherType = data.has("type") ? data.get("type").getAsString() : "thunder";
                spawnHandler.queueWeatherChange(weatherType);
                ChaosMod.LOGGER.debug("Queued weather change to: {}", weatherType);
                break;

            case "spawn_lightning":
                String lightningPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueLightningStrike(lightningPlayer);
                ChaosMod.LOGGER.debug("Queued lightning strike for player: {}", lightningPlayer);
                break;

            // Helpful Commands
            case "spawn_helper":
                String helperType = data.has("type") ? data.get("type").getAsString() : "iron_golem";
                String helperPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueHelperSpawn(helperType, helperPlayer);
                ChaosMod.LOGGER.debug("Queued {} helper spawn for player: {}", helperType, helperPlayer);
                break;

            case "give_buff":
                String buffType = data.has("type") ? data.get("type").getAsString() : "speed";
                String buffPlayer = data.has("player") ? data.get("player").getAsString() : null;
                int buffDuration = data.has("duration") ? data.get("duration").getAsInt() : 60;
                int buffAmplifier = data.has("amplifier") ? data.get("amplifier").getAsInt() : 0;
                spawnHandler.queueBuffEffect(buffType, buffPlayer, buffDuration, buffAmplifier);
                ChaosMod.LOGGER.debug("Queued {} buff (duration: {}s) for player: {}", buffType, buffDuration, buffPlayer);
                break;

            case "spawn_food":
                String foodPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueFoodSpawn(foodPlayer);
                ChaosMod.LOGGER.debug("Queued food spawn for player: {}", foodPlayer);
                break;

            case "heal_player":
                String healPlayer = data.has("player") ? data.get("player").getAsString() : null;
                spawnHandler.queueHealPlayer(healPlayer);
                ChaosMod.LOGGER.debug("Queued heal for player: {}", healPlayer);
                break;

            // ===== VIEWER EVENT COMMANDS =====
            case "viewer_revive":
                String reviveViewerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : "Anonym";
                String reviveNpcName = data.has("npc_name") && !data.get("npc_name").isJsonNull()
                        ? data.get("npc_name").getAsString() : null;
                if (reviveNpcName != null) {
                    spawnHandler.queueViewerRevive(reviveViewerName, reviveNpcName, commandId);
                    ChaosMod.LOGGER.debug("Queued viewer revive: {} -> {}", reviveViewerName, reviveNpcName);
                } else {
                    ChaosMod.LOGGER.warn("viewer_revive command missing npc_name!");
                    results.fail(commandId, "viewer_revive", reviveViewerName, "missing_npc_name",
                        "Bitte NPC-Namen angeben: !revive <name>");
                }
                break;

            case "viewer_surprise":
                String surpriseViewerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : "Anonym";
                spawnHandler.queueSurpriseEvent(surpriseViewerName, commandId);
                ChaosMod.LOGGER.debug("Queued viewer surprise: {}", surpriseViewerName);
                break;

            case "stream_event":
                if (!ChaosSettingsManager.getInstance().isAutoDropEnabled()
                        || ChaosSettingsManager.getInstance().isPaused()) {
                    ChaosMod.LOGGER.debug("AutoDrop deaktiviert - ignoriere stream_event");
                    break;
                }
                String eventType = data.has("event_type") ? data.get("event_type").getAsString() : "Event";
                spawnHandler.queueSurpriseEvent(eventType);
                ChaosMod.LOGGER.debug("AutoDrop ausgeloest durch Event: {}", eventType);
                break;

            case "viewer_support":
                String supportViewerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : "Anonym";
                spawnHandler.queueSupportGolem(supportViewerName, commandId);
                ChaosMod.LOGGER.debug("Queued viewer support golem: {}", supportViewerName);
                break;

            case "viewer_push":
                String pushViewerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : "Anonym";
                // Leerer Name = eigener NPC (Visualizer-Doku "!push" ohne Argument)
                String pushNpcName = data.has("npc_name") && !data.get("npc_name").isJsonNull()
                        ? data.get("npc_name").getAsString() : pushViewerName;
                if (pushNpcName != null) {
                    spawnHandler.queuePushBoost(pushViewerName, pushNpcName, commandId);
                    ChaosMod.LOGGER.debug("Queued viewer push: {} -> {}", pushViewerName, pushNpcName);
                } else {
                    ChaosMod.LOGGER.warn("viewer_push command missing npc_name!");
                }
                break;

            case "expedition_volunteer":
                String expeditionViewerName = data.has("viewer_name") ? data.get("viewer_name").getAsString() : null;
                if (expeditionViewerName != null) {
                    spawnHandler.queueExpeditionVolunteer(expeditionViewerName, commandId);
                    ChaosMod.LOGGER.debug("Queued expedition volunteer: {}", expeditionViewerName);
                } else {
                    ChaosMod.LOGGER.warn("expedition_volunteer command missing viewer_name!");
                }
                break;

            default:
                ChaosMod.LOGGER.warn("Unknown command: {}", command);
                break;
        }
    }
}
