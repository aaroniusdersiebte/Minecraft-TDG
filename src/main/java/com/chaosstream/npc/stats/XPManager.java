package com.chaosstream.npc.stats;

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
    private static XPManager instance;

    private final Map<UUID, PendingLevelUp> pendingLevelUps = new ConcurrentHashMap<>();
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
        if (instance == null) {
            instance = new XPManager();
        }
        return instance;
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
        WorkerNPC worker = npcManager.getAllWorkers().stream()
            .filter(w -> w.getUuid().equals(workerUUID))
            .findFirst()
            .orElse(null);

        if (worker == null) {
            LOGGER.warn("Worker mit UUID {} nicht gefunden für XP-Award ({} XP von {})", workerUUID, amount, source);
            return;
        }

        // Nur ACTIVE Workers bekommen XP
        if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
            return;
        }

        // XP hinzufügen
        worker.addXP(amount);
        LOGGER.debug("Worker {} erhielt {} XP von {} (Total: {}/{})",
            worker.getViewerName(), amount, source, worker.getXP(), worker.getXPForNextLevel());

        // Prüfe auf Level-Up (kann mehrfach triggern wenn genug XP)
        while (worker.getXP() >= worker.getXPForNextLevel()) {
            triggerLevelUp(worker);
        }

        // Speichere NPCs nach XP-Änderung
        npcManager.saveNPCs();
    }

    // ==================== LEVEL-UP-SYSTEM ====================

    /**
     * Triggert Level-Up für Worker
     *
     * Erhöht Level, reduziert XP (Überschuss bleibt),
     * generiert 3 Optionen und erstellt PendingLevelUp
     */
    private void triggerLevelUp(WorkerNPC worker) {
        int oldLevel = worker.getLevel();
        int xpForNextLevel = worker.getXPForNextLevel();

        // Level erhöhen
        worker.setLevel(oldLevel + 1);

        // XP reduzieren (Überschuss bleibt erhalten!)
        worker.setXP(worker.getXP() - xpForNextLevel);

        LOGGER.info("Worker {} ist jetzt Level {} (Überschuss-XP: {})",
            worker.getViewerName(), worker.getLevel(), worker.getXP());

        // Prüfe ob bereits ein Pending Level-Up existiert
        if (pendingLevelUps.containsKey(worker.getUuid())) {
            LOGGER.warn("Worker {} hat bereits ein Pending Level-Up! Überschreibe mit neuem Level-Up.", worker.getViewerName());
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

        pendingLevelUps.put(worker.getUuid(), pendingLevelUp);

        // Sofort exportieren für Streamerbot
        exportPendingLevelUps();

        // Speichere auch pending-levelups.json
        savePendingLevelUps();

        LOGGER.info("Level-Up für {} (Level {}) - warte auf Choice (Timeout: 5 Min)",
            worker.getViewerName(), worker.getLevel());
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
        // Finde PendingLevelUp via ViewerName
        PendingLevelUp pendingLevelUp = pendingLevelUps.values().stream()
            .filter(p -> p.getViewerName().equalsIgnoreCase(viewerName))
            .findFirst()
            .orElse(null);

        if (pendingLevelUp == null) {
            LOGGER.warn("Kein Pending Level-Up für Viewer {} gefunden!", viewerName);
            return false;
        }

        // Prüfe ob verfallen
        if (pendingLevelUp.isExpired()) {
            LOGGER.warn("Level-Up für {} ist verfallen! Entferne...", viewerName);
            pendingLevelUps.remove(pendingLevelUp.getWorkerUUID());
            exportPendingLevelUps();
            savePendingLevelUps();
            return false;
        }

        // Validiere Choice-ID
        if (choiceId < 1 || choiceId > 3) {
            LOGGER.error("Ungültige Choice-ID {} für Viewer {} (muss 1-3 sein)", choiceId, viewerName);
            return false;
        }

        // Hole gewählte Option
        LevelUpOption selectedOption = pendingLevelUp.getOption(choiceId);
        if (selectedOption == null) {
            LOGGER.error("Option {} nicht gefunden für Viewer {}", choiceId, viewerName);
            return false;
        }

        // Finde Worker
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC worker = npcManager.getAllWorkers().stream()
            .filter(w -> w.getUuid().equals(pendingLevelUp.getWorkerUUID()))
            .findFirst()
            .orElse(null);

        if (worker == null) {
            LOGGER.error("Worker {} nicht gefunden!", viewerName);
            pendingLevelUps.remove(pendingLevelUp.getWorkerUUID());
            exportPendingLevelUps();
            savePendingLevelUps();
            return false;
        }

        // Wende Stat-Bonus an
        worker.getStats().addStat(selectedOption.getStat(), selectedOption.getValue());

        LOGGER.info("Worker {} wählte Option {} - {} +{} (Level {})",
            viewerName, choiceId, selectedOption.getStat().getDisplayName(),
            selectedOption.getValue(), worker.getLevel());

        // Entferne Pending Level-Up
        pendingLevelUps.remove(pendingLevelUp.getWorkerUUID());

        // Speichere NPCs (mit neuen Stats)
        npcManager.saveNPCs();

        // Update JSON-Export
        exportPendingLevelUps();
        savePendingLevelUps();

        return true;
    }

    // ==================== TIMEOUT-MANAGEMENT ====================

    /**
     * Entfernt verfallene Level-Ups
     *
     * Sollte jede Sekunde vom Server-Tick aufgerufen werden
     */
    public void cleanupExpiredLevelUps() {
        boolean changed = false;
        long now = System.currentTimeMillis();

        Iterator<Map.Entry<UUID, PendingLevelUp>> it = pendingLevelUps.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PendingLevelUp> entry = it.next();
            PendingLevelUp levelUp = entry.getValue();

            if (levelUp.isExpired()) {
                LOGGER.warn("Level-Up für {} verfallen! (Level {})",
                    levelUp.getViewerName(), levelUp.getNewLevel());
                it.remove();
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

            for (PendingLevelUp levelUp : pendingLevelUps.values()) {
                levelUpsArray.add(levelUp.toJson());
            }

            root.add("pending_levelups", levelUpsArray);

            File file = new File(PENDING_LEVELUPS_FILE);
            try (FileWriter writer = new FileWriter(file)) {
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

        try (FileReader reader = new FileReader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonArray levelUpsArray = root.getAsJsonArray("pending_levelups");

            if (levelUpsArray == null) return;

            int loaded = 0;
            int expired = 0;

            for (int i = 0; i < levelUpsArray.size(); i++) {
                JsonObject levelUpJson = levelUpsArray.get(i).getAsJsonObject();
                PendingLevelUp levelUp = PendingLevelUp.fromJson(levelUpJson);

                // Prüfe ob bereits verfallen
                if (levelUp.isExpired()) {
                    LOGGER.warn("Level-Up für {} beim Laden bereits verfallen - überspringe",
                        levelUp.getViewerName());
                    expired++;
                    continue;
                }

                pendingLevelUps.put(levelUp.getWorkerUUID(), levelUp);
                loaded++;

                LOGGER.info("Pending Level-Up geladen: {} (Level {}, {} Sekunden verbleibend)",
                    levelUp.getViewerName(), levelUp.getNewLevel(), levelUp.getRemainingSeconds());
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
     * Gibt alle pending Level-Ups zurück (für Debugging/Stats)
     */
    public Collection<PendingLevelUp> getPendingLevelUps() {
        return pendingLevelUps.values();
    }

    /**
     * Gibt Pending Level-Up für Viewer zurück (null wenn keiner)
     */
    public PendingLevelUp getPendingLevelUpForViewer(String viewerName) {
        return pendingLevelUps.values().stream()
            .filter(p -> p.getViewerName().equalsIgnoreCase(viewerName))
            .findFirst()
            .orElse(null);
    }
}
