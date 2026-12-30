package com.chaosstream;

import com.chaosstream.bridge.CommandDedupe;
import com.chaosstream.command.CommandCall;
import com.chaosstream.command.ViewerCommandRegistry;
import com.chaosstream.viewer.CommandResultManager;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

import java.io.File;
import java.io.FileReader;
import java.nio.file.*;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public class FileWatcher {
    private static final String COMMANDS_DIR = "chaos-commands";
    private static final Gson GSON = new Gson();

    private Thread watcherThread;
    private final AtomicBoolean running = new AtomicBoolean(false);

    // WICHTIG: Track verarbeitete Dateien um doppelte Verarbeitung zu verhindern
    // Dateiname -> Zeitstempel der Verarbeitung (ms); abgelaufene Einträge werden beim Prüfen entfernt
    private final Map<String, Long> recentlyProcessed = new ConcurrentHashMap<>();
    private static final long RECENTLY_PROCESSED_TTL_MS = 5000; // 5 Sekunden

    private final CommandDedupe dedupe = new CommandDedupe(new File("chaos-commands-seen.json"));

    // MB13: angenommene Commands, die noch auf den Server-Thread warten
    private final Queue<Runnable> pending = new ConcurrentLinkedQueue<>();

    public FileWatcher() {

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
                if (watcherThread.isAlive()) {
                    ChaosMod.LOGGER.warn("File watcher hat nach 2 s noch nicht beendet");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (this) {
            // MP9: auf einen noch laufenden dispatch() (Bridge-Thread) warten, bevor gespeichert wird
        }
        // Läuft auf dem Server-Thread: Angenommenes noch vor dem Speichern ausführen
        runPending();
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
        } catch (InterruptedException e) {
            // Server-Stop: Datei liegen lassen, der nächste Start verarbeitet sie
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Error processing command file: {}", file.getName(), e);
            // Verschiebe fehlerhafte Dateien in error/ statt zu löschen
            moveToErrorDir(file);
        }
    }

    /**
     * Gemeinsamer Weg für Commands aus Datei und WebSocket-Bridge (MP6): Duplikat-Schutz hier,
     * Stream-Sicherheit und Ausführung auf dem Server-Thread (MB13). Synchronisiert, damit beide
     * Quellen nie parallel laufen; darf deshalb nie auf den Server-Thread warten.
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

        pending.add(() -> runCommand(command, commandId, json));
        MinecraftServer server = ChaosMod.getServer();
        if (server != null) {
            server.execute(this::runPending); // auf dem Server-Thread selbst: sofort
        } else {
            runPending();
        }
    }

    private void runPending() {
        Runnable task;
        while ((task = pending.poll()) != null) {
            task.run();
        }
    }

    private void runCommand(String command, String commandId, JsonObject json) {
        try {
            // MS1/MS2/MS3: Klemmwerte, Pause-Puffer, Schutzschild, Cooldown
            if (com.chaosstream.safety.StreamSafety.intercept(command, json)) {
                return;
            }
            NightLogSummary.countCommand();
            handleCommand(command, json);
        } catch (Exception e) {
            // Nicht weiterwerfen: eine Ausnahme im Server-Task träfe den Server
            ChaosMod.LOGGER.error("Command {} fehlgeschlagen: {}", command, json, e);
            // MZ1: Zuschauer bekommt Rückmeldung + Erstattung statt Funkstille
            if (commandId != null) {
                String viewer = json.has("viewer_name") && !json.get("viewer_name").isJsonNull()
                        ? json.get("viewer_name").getAsString() : null;
                CommandResultManager.getInstance().fail(commandId, command, viewer,
                    "internal_error", "Befehl konnte nicht ausgefuehrt werden.");
            }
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

    private void handleCommand(String command, JsonObject data) {
        // MO2 Event-Ticker: Zuschauer-Aktionen fürs Overlay
        try {
            String who = tickerName(data, "viewer_name", "user", "username", "triggered_by", "source");
            int tickerAmount = data.has("amount") && data.get("amount").isJsonPrimitive() ? data.get("amount").getAsInt() : 0;
            com.chaosstream.overlay.EventTicker.onCommand(command.toLowerCase(), who, tickerAmount);
        } catch (Exception e) {
            ChaosMod.LOGGER.debug("Event-Ticker: Command {} nicht abbildbar", command, e);
        }
        // MP9: die Commands selbst stehen in com.chaosstream.command
        if (!ViewerCommandRegistry.get().execute(command, CommandCall.of(data))) {
            ChaosMod.LOGGER.warn("Unknown command: {}", command);
        }
    }
}
