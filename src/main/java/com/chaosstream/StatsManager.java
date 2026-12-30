package com.chaosstream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Manager für Statistiken, Leaderboards und JSON-Export für OBS
 * Sammelt Daten von DefenderManager, ChaosManager, WaveManager
 */
public class StatsManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");

    private final File exportFile;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    // Caching für Performance
    private JsonObject lastExportedData;
    private long lastExportTime = 0;
    private static final long EXPORT_INTERVAL = 1000; // 1 Sekunde

    // Stats
    private int totalWavesCompleted = 0;
    private int totalDefendersSpawned = 0;
    private int totalDefendersFallen = 0;
    private long sessionStartTime;

    private StatsManager() {
        this.exportFile = new File("stream-stats.json");
        this.sessionStartTime = System.currentTimeMillis();
        LOGGER.info("StatsManager initialisiert - Export nach: {}", exportFile.getAbsolutePath());
    }

    public static StatsManager getInstance() {
        return GameContext.get(StatsManager.class, StatsManager::new);
    }

    /**
     * Exportiert aktuelle Stats als JSON für OBS Browser-Source
     * Wird jede Sekunde gecached für Performance
     */
    public void exportStatsToJson(MinecraftServer server) {
        long now = System.currentTimeMillis();

        // Cache Check - nur alle 1 Sekunde neu exportieren
        if (now - lastExportTime < EXPORT_INTERVAL && lastExportedData != null) {
            return;
        }

        try {
            JsonObject root = new JsonObject();

            // ===== Basis-Informationen =====
            root.addProperty("timestamp", now);
            root.addProperty("session_duration", formatDuration(now - sessionStartTime));

            // ===== Chaos-Daten =====
            ChaosManager chaosManager = ChaosMod.getChaosManager();
            JsonObject chaosData = new JsonObject();
            chaosData.addProperty("current", chaosManager.getChaosLevel());
            chaosData.addProperty("total", chaosManager.getTotalChaos());
            chaosData.addProperty("multiplier", String.format("%.1fx", chaosManager.getSpawnMultiplier()));
            root.add("chaos", chaosData);

            // ===== Wave-Daten =====
            JsonObject waveData = new JsonObject();
            WaveManager waveManager = ChaosMod.getWaveManager();
            waveData.addProperty("current_wave", waveManager != null ? waveManager.getCurrentWaveNumber() : 0);
            waveData.addProperty("total_completed", totalWavesCompleted);
            waveData.addProperty("is_active", waveManager != null && waveManager.isWaveActive());
            waveData.addProperty("phase", waveManager != null ? waveManager.getCurrentPhase() : "INACTIVE");
            root.add("wave", waveData);

            // ===== Village Core Daten =====
            VillageManager villageManager = ChaosMod.getVillageManager();
            JsonObject coreData = new JsonObject();
            if (villageManager.hasVillageCore()) {
                coreData.addProperty("health", villageManager.getCoreHP());
                coreData.addProperty("max_health", villageManager.getMaxCoreHP());
                coreData.addProperty("health_percentage",
                    (villageManager.getCoreHP() * 100.0) / villageManager.getMaxCoreHP());
            } else {
                coreData.addProperty("health", 0);
                coreData.addProperty("max_health", 0);
                coreData.addProperty("health_percentage", 0);
            }
            root.add("village_core", coreData);

            // ===== Worker-Statistiken =====
            com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();
            JsonObject workerStats = new JsonObject();
            workerStats.addProperty("alive", npcManager.getAllWorkers().size());
            workerStats.addProperty("total_spawned", totalDefendersSpawned);  // Später umbenennen
            workerStats.addProperty("fallen", totalDefendersFallen);  // Später umbenennen

            // Klassen-Verteilung
            JsonObject classDistribution = new JsonObject();
            Map<com.chaosstream.npc.NPCClass, Integer> classCounts = npcManager.getWorkerCountByClass();
            for (com.chaosstream.npc.NPCClass npcClass : com.chaosstream.npc.NPCClass.values()) {
                int count = classCounts.getOrDefault(npcClass, 0);
                classDistribution.addProperty(npcClass.name().toLowerCase(), count);
            }
            workerStats.add("class_distribution", classDistribution);

            root.add("workers", workerStats);

            // ===== Top 5 Workers (Leaderboard) =====
            JsonArray topWorkers = new JsonArray();
            List<com.chaosstream.npc.WorkerNPC> allWorkers = new ArrayList<>(npcManager.getAllWorkers());

            // Sortiere nach Damage Dealt
            List<com.chaosstream.npc.WorkerNPC> topByDamage = allWorkers.stream()
                .sorted(Comparator.comparingInt(com.chaosstream.npc.WorkerNPC::getDamageDealt).reversed())
                .limit(5)
                .collect(Collectors.toList());

            for (int i = 0; i < topByDamage.size(); i++) {
                com.chaosstream.npc.WorkerNPC worker = topByDamage.get(i);
                JsonObject workerJson = new JsonObject();
                workerJson.addProperty("rank", i + 1);
                workerJson.addProperty("name", worker.getViewerName());
                workerJson.addProperty("class", worker.getNpcClass().getDisplayName());
                workerJson.addProperty("damage", worker.getDamageDealt());
                workerJson.addProperty("kills", worker.getKills());
                // HINWEIS: Waves & Healing werden im neuen System nicht mehr getrackt
                workerJson.addProperty("waves", 0);
                workerJson.addProperty("healing", 0);
                topWorkers.add(workerJson);
            }
            root.add("top_workers", topWorkers);

            // ===== Spieler-Info =====
            JsonArray playersArray = new JsonArray();
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                JsonObject playerJson = new JsonObject();
                playerJson.addProperty("name", player.getName().getString());
                playerJson.addProperty("health", (int) player.getHealth());
                playerJson.addProperty("max_health", (int) player.getMaxHealth());
                playerJson.addProperty("food_level", player.getHungerManager().getFoodLevel());
                playersArray.add(playerJson);
            }
            root.add("players", playersArray);

            // Schreibe in Datei
            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(exportFile)) {
                gson.toJson(root, writer);
            }

            lastExportedData = root;
            lastExportTime = now;

        } catch (IOException e) {
            LOGGER.error("Fehler beim Exportieren der Stats: {}", e.getMessage());
        }
    }

    /**
     * Gibt Top N Workers nach bestimmter Metrik zurück
     */
    public List<com.chaosstream.npc.WorkerNPC> getTopWorkers(int limit, LeaderboardType type) {
        List<com.chaosstream.npc.WorkerNPC> allWorkers = new ArrayList<>(com.chaosstream.npc.NPCManager.getInstance().getAllWorkers());

        Comparator<com.chaosstream.npc.WorkerNPC> comparator;
        switch (type) {
            case DAMAGE:
                comparator = Comparator.comparingInt(com.chaosstream.npc.WorkerNPC::getDamageDealt).reversed();
                break;
            case KILLS:
                comparator = Comparator.comparingInt(com.chaosstream.npc.WorkerNPC::getKills).reversed();
                break;
            case LEVEL:
            case WAVES:
            case HEALING:
                // Diese Metriken werden im neuen Economy-System nicht mehr getrackt
                // Fallback zu DAMAGE
                comparator = Comparator.comparingInt(com.chaosstream.npc.WorkerNPC::getDamageDealt).reversed();
                break;
            default:
                comparator = Comparator.comparingInt(com.chaosstream.npc.WorkerNPC::getDamageDealt).reversed();
        }

        return allWorkers.stream()
            .sorted(comparator)
            .limit(limit)
            .collect(Collectors.toList());
    }

    /**
     * Zeigt Leaderboard im Chat an
     */
    public void showLeaderboard(ServerPlayerEntity player, LeaderboardType type, int limit) {
        List<com.chaosstream.npc.WorkerNPC> topWorkers = getTopWorkers(limit, type);

        if (topWorkers.isEmpty()) {
            player.sendMessage(Text.literal("§cKeine Workers vorhanden!"), false);
            return;
        }

        // Header
        player.sendMessage(Text.literal("§6§l=== TOP " + limit + " WORKERS (" + type.getDisplayName() + ") ==="), false);

        // Liste
        for (int i = 0; i < topWorkers.size(); i++) {
            com.chaosstream.npc.WorkerNPC worker = topWorkers.get(i);
            String rank = getRankEmoji(i + 1);
            String className = worker.getNpcClass().getColorCode() + worker.getNpcClass().getDisplayName();

            String statValue;
            switch (type) {
                case DAMAGE:
                    statValue = "§e" + worker.getDamageDealt() + " Schaden";
                    break;
                case KILLS:
                    statValue = "§e" + worker.getKills() + " Kills";
                    break;
                case LEVEL:
                case WAVES:
                case HEALING:
                    // Diese Metriken werden im neuen Economy-System nicht mehr getrackt
                    statValue = "§e" + worker.getDamageDealt() + " Schaden";
                    break;
                default:
                    statValue = "§e???";
            }

            player.sendMessage(Text.literal(
                rank + " §b" + worker.getViewerName() + " §7(" + className + "§7) §f- " + statValue
            ), false);
        }

        player.sendMessage(Text.literal("§6§l" + "=".repeat(40)), false);
    }

    /**
     * Gibt Emoji für Rang zurück
     */
    private String getRankEmoji(int rank) {
        switch (rank) {
            case 1: return "§6🥇";
            case 2: return "§7🥈";
            case 3: return "§c🥉";
            default: return "§7#" + rank;
        }
    }

    /**
     * Formatiert Millisekunden zu lesbarer Dauer
     */
    private String formatDuration(long millis) {
        long seconds = millis / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;

        if (hours > 0) {
            return String.format("%dh %dm", hours, minutes % 60);
        } else if (minutes > 0) {
            return String.format("%dm %ds", minutes, seconds % 60);
        } else {
            return String.format("%ds", seconds);
        }
    }

    // ===== Event Callbacks (von anderen Managern aufgerufen) =====

    public void onWaveCompleted() {
        totalWavesCompleted++;
    }

    public void onDefenderSpawned() {
        totalDefendersSpawned++;
    }

    public void onDefenderFallen() {
        totalDefendersFallen++;
    }

    // ===== Getters =====

    public int getTotalWavesCompleted() {
        return totalWavesCompleted;
    }

    public int getTotalDefendersSpawned() {
        return totalDefendersSpawned;
    }

    public int getTotalDefendersFallen() {
        return totalDefendersFallen;
    }

    /**
     * Enum für Leaderboard-Typen
     */
    public enum LeaderboardType {
        DAMAGE("Schaden"),
        KILLS("Kills"),
        LEVEL("Level"),
        WAVES("Waves überlebt"),
        HEALING("Heilung");

        private final String displayName;

        LeaderboardType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        public static LeaderboardType fromString(String str) {
            try {
                return valueOf(str.toUpperCase());
            } catch (IllegalArgumentException e) {
                return DAMAGE; // Default
            }
        }
    }
}
