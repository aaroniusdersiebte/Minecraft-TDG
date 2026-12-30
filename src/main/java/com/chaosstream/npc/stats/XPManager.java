package com.chaosstream.npc.stats;

import com.chaosstream.GameContext;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Singleton Manager für XP-Tracking und Level-Up-System
 *
 * Verantwortlich für:
 * - XP-Vergabe aus verschiedenen Quellen
 * - Level-Up-Trigger und Option-Generierung
 * - Timeout-Management für ausstehende Level-Ups
 * - JSON-Export für Streamerbot-Integration
 * - Persistenz von pending Level-Ups
 */
public class XPManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-xp");

    /**
     * Warteschlange offener Level-Ups pro Worker (ältestes vorne).
     * Nur das vorderste wird exportiert/angekündigt und hat einen laufenden Timeout;
     * weitere Stufen warten dahinter, statt das offene Level-Up zu überschreiben (MB1).
     */
    private final Map<UUID, Deque<PendingLevelUp>> pendingLevelUps = new ConcurrentHashMap<>();
    private final Random random = new Random();

    private static final String PENDING_LEVELUPS_FILE = "pending-levelups.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // Seltenheits-Wahrscheinlichkeiten
    private static final double COMMON_CHANCE = 0.60;   // 60%
    private static final double RARE_CHANCE = 0.30;     // 30%
    private static final double EPIC_CHANCE = 0.10;     // 10%

    private XPManager() {
        loadPendingLevelUps();
    }

    public static XPManager getInstance() {
        return GameContext.get(XPManager.class, XPManager::new);
    }

    // ==================== XP-VERGABE ====================

    /**
     * Vergibt XP an einen Worker
     *
     * @param workerUUID UUID des Workers
     * @param amount XP-Menge
     * @param source Quelle (z.B. "kill", "healing", "resources")
     */
    public void awardXP(UUID workerUUID, int amount, String source) {
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC worker = npcManager.getWorkerByUUID(workerUUID);

        if (worker == null) {
            LOGGER.warn("Worker mit UUID {} nicht gefunden für XP-Award ({} XP von {})", workerUUID, amount, source);
            return;
        }

        // Nur ACTIVE Workers bekommen XP
        if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
            return;
        }

        // Verfallene Level-Ups aufräumen (lazy - cleanupExpiredLevelUps hat keinen Tick-Hook)
        cleanupExpiredLevelUps();

        // XP hinzufügen
        worker.addXP(amount);
        LOGGER.debug("Worker {} erhielt {} XP von {} (Total: {}/{})",
            worker.getViewerName(), amount, source, worker.getXP(), worker.getXPForNextLevel());

        // Prüfe auf Level-Up (kann mehrfach triggern wenn genug XP)
        int levelBefore = worker.getLevel();
        while (worker.getXP() >= worker.getXPForNextLevel()) {
            triggerLevelUp(worker);
        }

        // Kamera-Moment nur für das End-Level, nicht pro Zwischenstufe
        if (worker.getLevel() > levelBefore) {
            com.chaosstream.speech.SpeechManager.getInstance().event(
                npcManager.getEntityByWorkerUUID(workerUUID), com.chaosstream.speech.SpeechManager.Line.LEVELUP);
            com.chaosstream.util.CameraMoment.levelUp(
                npcManager.getEntityByWorkerUUID(workerUUID), worker.getViewerName(), worker.getLevel());
        }

        // Nur als dirty markieren - Voll-Save bei jedem XP-Gewinn war ein Performance-Hotspot
        npcManager.markDirty();
    }

    // ==================== LEVEL-UP-SYSTEM ====================

    /**
     * Triggert Level-Up für Worker
     *
     * Erhöht Level, reduziert XP (Überschuss bleibt),
     * generiert 3 Optionen und erstellt PendingLevelUp
     */
    private synchronized void triggerLevelUp(WorkerNPC worker) {
        int oldLevel = worker.getLevel();
        int xpForNextLevel = worker.getXPForNextLevel();

        // Level erhöhen
        worker.setLevel(oldLevel + 1);

        // XP reduzieren (Überschuss bleibt erhalten!)
        worker.setXP(worker.getXP() - xpForNextLevel);

        LOGGER.info("Worker {} ist jetzt Level {} (Überschuss-XP: {})",
            worker.getViewerName(), worker.getLevel(), worker.getXP());

        // MG10: Spezialisierung wird frei
        if (worker.getLevel() == com.chaosstream.npc.NPCClass.SPEC_LEVEL && !worker.getNpcClass().isSpecialization()) {
            var specs = worker.getNpcClass().specializations();
            com.chaosstream.overlay.EventTicker.add("spec", "⭐", worker.getViewerName() + " kann sich spezialisieren: !spec 1 "
                + specs.get(0).getDisplayName() + " / !spec 2 " + specs.get(1).getDisplayName());
        }

        // Generiere 3 zufällige Optionen
        List<LevelUpOption> options = generateOptions();

        // Erstelle PendingLevelUp (mit 5-Minuten-Timeout)
        PendingLevelUp pendingLevelUp = new PendingLevelUp(
            worker.getUuid(),
            worker.getViewerName(),
            worker.getLevel(),
            options
        );

        // Hinten anstellen - ein offenes Level-Up wird NICHT überschrieben (Timestamp bleibt stabil,
        // Visualizer kündigt nicht erneut an). Timeout läuft erst, wenn es nach vorne rückt.
        Deque<PendingLevelUp> queue = pendingLevelUps.computeIfAbsent(worker.getUuid(), k -> new ConcurrentLinkedDeque<>());
        queue.addLast(pendingLevelUp);

        // Sofort exportieren für Streamerbot
        exportPendingLevelUps();

        // Speichere auch pending-levelups.json
        savePendingLevelUps();

        LOGGER.info("Level-Up für {} (Level {}) - warte auf Choice (Timeout: 5 Min, {} offen)",
            worker.getViewerName(), worker.getLevel(), queue.size());
    }

    /**
     * Entfernt das vorderste Level-Up eines Workers und aktiviert das nächste
     * (frischer Timestamp + neuer Timeout). Leere Warteschlangen werden entfernt.
     *
     * @param workerUUID UUID des Workers
     */
    private void pollFront(UUID workerUUID) {
        Deque<PendingLevelUp> queue = pendingLevelUps.get(workerUUID);
        if (queue == null) return;

        queue.pollFirst();
        PendingLevelUp next = queue.peekFirst();
        if (next == null) {
            pendingLevelUps.remove(workerUUID);
        } else {
            next.activate();
            LOGGER.info("Nächstes Level-Up für {} rückt nach (Level {}, noch {} offen)",
                next.getViewerName(), next.getNewLevel(), queue.size());
        }
    }

    /**
     * Sucht die Warteschlange eines Viewers (über den Namen des vordersten Level-Ups)
     *
     * @param viewerName Twitch-Username
     * @return Warteschlange oder null
     */
    private Deque<PendingLevelUp> findQueueForViewer(String viewerName) {
        for (Deque<PendingLevelUp> queue : pendingLevelUps.values()) {
            PendingLevelUp front = queue.peekFirst();
            if (front != null && front.getViewerName().equalsIgnoreCase(viewerName)) {
                return queue;
            }
        }
        return null;
    }

    /**
     * Generiert 3 zufällige Level-Up-Optionen
     *
     * Seltenheits-Verteilung: 60% Common, 30% Rare, 10% Epic
     */
    private List<LevelUpOption> generateOptions() {
        List<LevelUpOption> options = new ArrayList<>();
        NPCStat[] allStats = NPCStat.values();

        for (int i = 1; i <= 3; i++) {
            // Seltenheits-Roll
            double rarityRoll = random.nextDouble();
            LevelUpOption.Rarity rarity;

            if (rarityRoll < COMMON_CHANCE) {
                rarity = LevelUpOption.Rarity.COMMON;  // 60%
            } else if (rarityRoll < COMMON_CHANCE + RARE_CHANCE) {
                rarity = LevelUpOption.Rarity.RARE;    // 30%
            } else {
                rarity = LevelUpOption.Rarity.EPIC;    // 10%
            }

            // Zufälliger Stat
            NPCStat stat = allStats[random.nextInt(allStats.length)];

            // Wert basierend auf Seltenheit
            int value = rarity.rollValue(random);

            options.add(new LevelUpOption(i, stat, rarity, value));

            LOGGER.debug("Option {}: {} {} +{}", i, rarity.name(), stat.getDisplayName(), value);
        }

        return options;
    }

    // ==================== CHOICE-VERARBEITUNG ====================

    /**
     * Verarbeitet Level-Up-Choice eines Viewers
     *
     * @param viewerName Twitch-Username
     * @param choiceId Option-ID (1, 2, oder 3)
     * @return true wenn erfolgreich, false bei Fehler
     */
    public boolean processLevelUpChoice(String viewerName, int choiceId) {
        return processLevelUpChoiceDetailed(viewerName, choiceId).success();
    }

    /**
     * Ergebnis einer Level-Up-Wahl mit Fehlergrund für die Chat-Rückmeldung (MZ1).
     * @param success true wenn übernommen
     * @param reason Fehler-Code (null bei Erfolg)
     * @param message Chat-Text ohne "@User"
     */
    public record ChoiceResult(boolean success, String reason, String message) {
        static ChoiceResult fail(String reason, String message) {
            return new ChoiceResult(false, reason, message);
        }
    }

    /**
     * Wie {@link #processLevelUpChoice}, liefert aber Grund + Chat-Text (MZ1).
     *
     * @param viewerName Twitch-Username
     * @param choiceId Option-ID (1, 2, oder 3)
     * @return Ergebnis mit Erfolg/Fehlergrund
     */
    public synchronized ChoiceResult processLevelUpChoiceDetailed(String viewerName, int choiceId) {
        // Finde vorderstes PendingLevelUp via ViewerName (Wahl wirkt immer aufs vorderste)
        Deque<PendingLevelUp> queue = findQueueForViewer(viewerName);
        PendingLevelUp pendingLevelUp = queue != null ? queue.peekFirst() : null;

        if (pendingLevelUp == null) {
            LOGGER.warn("Kein Pending Level-Up für Viewer {} gefunden!", viewerName);
            return ChoiceResult.fail("no_pending_levelup", "Du hast gerade kein offenes Level-Up.");
        }

        // Prüfe ob verfallen - Wahl gilt NICHT fürs nachrückende (dessen Optionen wurden noch nicht angesagt)
        if (pendingLevelUp.isExpired()) {
            LOGGER.warn("Level-Up für {} ist verfallen! Entferne...", viewerName);
            pollFront(pendingLevelUp.getWorkerUUID());
            boolean hasNext = pendingLevelUps.containsKey(pendingLevelUp.getWorkerUUID());
            exportPendingLevelUps();
            savePendingLevelUps();
            return ChoiceResult.fail("levelup_expired", "Dein Level-Up ist abgelaufen (5 Minuten)."
                + (hasNext ? " Dein naechstes Upgrade wird gleich angesagt." : ""));
        }

        // Validiere Choice-ID
        if (choiceId < 1 || choiceId > 3) {
            LOGGER.error("Ungültige Choice-ID {} für Viewer {} (muss 1-3 sein)", choiceId, viewerName);
            return ChoiceResult.fail("invalid_choice", "Bitte !upgrade 1, 2 oder 3.");
        }

        // Hole gewählte Option
        LevelUpOption selectedOption = pendingLevelUp.getOption(choiceId);
        if (selectedOption == null) {
            LOGGER.error("Option {} nicht gefunden für Viewer {}", choiceId, viewerName);
            return ChoiceResult.fail("invalid_choice", "Option " + choiceId + " gibt es nicht.");
        }

        // Finde Worker
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC worker = npcManager.getWorkerByUUID(pendingLevelUp.getWorkerUUID());

        if (worker == null) {
            LOGGER.error("Worker {} nicht gefunden!", viewerName);
            // Worker existiert nicht mehr -> ganze Warteschlange verwerfen
            pendingLevelUps.remove(pendingLevelUp.getWorkerUUID());
            exportPendingLevelUps();
            savePendingLevelUps();
            return ChoiceResult.fail("no_npc", "Dein NPC wurde nicht gefunden.");
        }

        // Wende Stat-Bonus an
        worker.getStats().addStat(selectedOption.getStat(), selectedOption.getValue());

        LOGGER.info("Worker {} wählte Option {} - {} +{} (Level {})",
            viewerName, choiceId, selectedOption.getStat().getDisplayName(),
            selectedOption.getValue(), worker.getLevel());

        // Entferne vorderstes Level-Up, nächstes rückt mit frischem Timeout nach
        pollFront(pendingLevelUp.getWorkerUUID());
        Deque<PendingLevelUp> remainingQueue = pendingLevelUps.get(pendingLevelUp.getWorkerUUID());
        int remaining = remainingQueue != null ? remainingQueue.size() : 0;

        // Speichere NPCs (mit neuen Stats)
        npcManager.saveNPCs();

        // Update JSON-Export
        exportPendingLevelUps();
        savePendingLevelUps();

        return new ChoiceResult(true, null, "Upgrade " + selectedOption.getStat().name() + " +"
            + selectedOption.getValue() + " uebernommen (Level " + worker.getLevel() + ")."
            + (remaining > 0 ? " Noch " + remaining + " offen." : ""));
    }

    /** MG8: Offene Level-Ups verwerfen (neue Saison). */
    public synchronized void clearPendingLevelUps() {
        pendingLevelUps.clear();
        exportPendingLevelUps();
        savePendingLevelUps();
    }

    // ==================== TIMEOUT-MANAGEMENT ====================

    /**
     * Entfernt verfallene Level-Ups (nur das vorderste pro Worker hat einen laufenden Timeout).
     * Verfällt es, rückt das nächste nach und bekommt einen frischen Timeout.
     *
     * Wird lazy aus awardXP aufgerufen; kann zusätzlich vom Server-Tick aufgerufen werden.
     */
    public synchronized void cleanupExpiredLevelUps() {
        if (pendingLevelUps.isEmpty()) return;
        boolean changed = false;

        for (UUID workerUUID : new ArrayList<>(pendingLevelUps.keySet())) {
            Deque<PendingLevelUp> queue = pendingLevelUps.get(workerUUID);
            PendingLevelUp front = queue != null ? queue.peekFirst() : null;
            if (front != null && front.isExpired()) {
                LOGGER.warn("Level-Up für {} verfallen! (Level {})",
                    front.getViewerName(), front.getNewLevel());
                pollFront(workerUUID);
                changed = true;
            }
        }

        if (changed) {
            exportPendingLevelUps();
            savePendingLevelUps();
        }
    }

    // ==================== JSON-EXPORT (STREAMERBOT) ====================

    /**
     * Exportiert pending-levelups.json für Streamerbot
     *
     * Format: Array von Level-Up-Events mit Viewer, Level, Optionen, Timeout
     */
    public void exportPendingLevelUps() {
        try {
            JsonObject root = new JsonObject();
            JsonArray levelUpsArray = new JsonArray();

            // Pro Worker nur das vorderste exportieren (stabiler Timestamp fürs Visualizer-Dedupe),
            // plus queued_count und die wartenden Level-Ups (Persistenz über Server-Restarts)
            for (Deque<PendingLevelUp> queue : pendingLevelUps.values()) {
                List<PendingLevelUp> entries = new ArrayList<>(queue);
                if (entries.isEmpty()) continue;

                JsonObject frontJson = entries.get(0).toJson();
                frontJson.addProperty("queued_count", entries.size());
                com.chaosstream.npc.ViewerNpcExporter.addSpecOptions(frontJson,
                    com.chaosstream.npc.NPCManager.getInstance().getWorkerByUUID(entries.get(0).getWorkerUUID()));

                JsonArray queuedArray = new JsonArray();
                for (int i = 1; i < entries.size(); i++) {
                    queuedArray.add(entries.get(i).toJson());
                }
                frontJson.add("queued_levelups", queuedArray);

                levelUpsArray.add(frontJson);
            }

            root.add("pending_levelups", levelUpsArray);

            File file = new File(PENDING_LEVELUPS_FILE);
            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(file)) {
                GSON.toJson(root, writer);
            }

            LOGGER.debug("Exported {} pending level-ups", pendingLevelUps.size());
        } catch (IOException e) {
            LOGGER.error("Fehler beim Exportieren von pending-levelups.json", e);
        }
    }

    // ==================== PERSISTENZ ====================

    /**
     * Speichert pending Level-Ups (für Server-Restarts)
     */
    private void savePendingLevelUps() {
        // Nutzt gleiche Datei wie Export (pending-levelups.json)
        // Export-Methode schreibt bereits alles nötige
        // Kein separater Save nötig
    }

    /**
     * Lädt pending Level-Ups (beim Server-Start)
     */
    private void loadPendingLevelUps() {
        File file = new File(PENDING_LEVELUPS_FILE);
        if (!file.exists()) {
            LOGGER.info("Keine pending-levelups.json gefunden - starte ohne ausstehende Level-Ups");
            return;
        }

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonArray levelUpsArray = root.getAsJsonArray("pending_levelups");

            if (levelUpsArray == null) return;

            int loaded = 0;
            int expired = 0;

            // Abwärtskompatibel: altes Format = ein Eintrag pro Worker ohne queued_levelups
            for (int i = 0; i < levelUpsArray.size(); i++) {
                JsonObject levelUpJson = levelUpsArray.get(i).getAsJsonObject();
                PendingLevelUp front = PendingLevelUp.fromJson(levelUpJson);
                Deque<PendingLevelUp> queue = pendingLevelUps.computeIfAbsent(
                    front.getWorkerUUID(), k -> new ConcurrentLinkedDeque<>());
                queue.addLast(front);

                if (levelUpJson.has("queued_levelups") && levelUpJson.get("queued_levelups").isJsonArray()) {
                    JsonArray queuedArray = levelUpJson.getAsJsonArray("queued_levelups");
                    for (int j = 0; j < queuedArray.size(); j++) {
                        queue.addLast(PendingLevelUp.fromJson(queuedArray.get(j).getAsJsonObject()));
                    }
                }
            }

            // Verfallene vorderste entfernen, nächstes rückt mit frischem Timeout nach
            for (UUID workerUUID : new ArrayList<>(pendingLevelUps.keySet())) {
                Deque<PendingLevelUp> queue = pendingLevelUps.get(workerUUID);
                while (queue != null && !queue.isEmpty() && queue.peekFirst().isExpired()) {
                    LOGGER.warn("Level-Up für {} beim Laden bereits verfallen - überspringe",
                        queue.peekFirst().getViewerName());
                    expired++;
                    pollFront(workerUUID);
                    queue = pendingLevelUps.get(workerUUID);
                }
                if (queue != null && !queue.isEmpty()) {
                    PendingLevelUp front = queue.peekFirst();
                    loaded += queue.size();
                    LOGGER.info("Pending Level-Up geladen: {} (Level {}, {} Sekunden verbleibend, {} offen)",
                        front.getViewerName(), front.getNewLevel(), front.getRemainingSeconds(), queue.size());
                }
            }

            LOGGER.info("Pending Level-Ups geladen: {} aktiv, {} verfallen", loaded, expired);

            // Re-exportiere ohne verfallene Level-Ups
            if (expired > 0) {
                exportPendingLevelUps();
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden von pending-levelups.json", e);
        }
    }

    /**
     * Gibt die vordersten (aktiven) pending Level-Ups aller Worker zurück (für Debugging/Stats)
     */
    public Collection<PendingLevelUp> getPendingLevelUps() {
        List<PendingLevelUp> fronts = new ArrayList<>();
        for (Deque<PendingLevelUp> queue : pendingLevelUps.values()) {
            PendingLevelUp front = queue.peekFirst();
            if (front != null) fronts.add(front);
        }
        return fronts;
    }

    /**
     * Gibt das vorderste Pending Level-Up für Viewer zurück (null wenn keiner)
     */
    public PendingLevelUp getPendingLevelUpForViewer(String viewerName) {
        Deque<PendingLevelUp> queue = findQueueForViewer(viewerName);
        return queue != null ? queue.peekFirst() : null;
    }

    /**
     * Anzahl offener Level-Ups eines Viewers (inkl. des vordersten)
     *
     * @param viewerName Twitch-Username
     * @return Anzahl (0 wenn keine)
     */
    public int getQueuedCountForViewer(String viewerName) {
        Deque<PendingLevelUp> queue = findQueueForViewer(viewerName);
        return queue != null ? queue.size() : 0;
    }
}
