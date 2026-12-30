package com.chaosstream.npc.stats;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Datenklasse für einen ausstehenden Level-Up
 *
 * Wird in XPManager gespeichert bis Viewer Choice trifft oder Timeout
 */
public class PendingLevelUp {
    private final UUID workerUUID;
    private final String viewerName;
    private final int newLevel;
    // Nicht final: rückt ein Level-Up in der Warteschlange nach vorne, startet der Timeout neu
    private long timestamp;
    private long expiresAt;
    private final List<LevelUpOption> options;  // 3 Optionen

    private static final int TIMEOUT_SECONDS = 300;  // 5 Minuten

    /**
     * Konstruktor für neuen Level-Up
     */
    public PendingLevelUp(UUID workerUUID, String viewerName, int newLevel, List<LevelUpOption> options) {
        this.workerUUID = workerUUID;
        this.viewerName = viewerName;
        this.newLevel = newLevel;
        this.timestamp = System.currentTimeMillis();
        this.expiresAt = timestamp + (TIMEOUT_SECONDS * 1000L);
        this.options = options;
    }

    /**
     * Konstruktor für Deserialisierung
     */
    public PendingLevelUp(UUID workerUUID, String viewerName, int newLevel, long timestamp, long expiresAt, List<LevelUpOption> options) {
        this.workerUUID = workerUUID;
        this.viewerName = viewerName;
        this.newLevel = newLevel;
        this.timestamp = timestamp;
        this.expiresAt = expiresAt;
        this.options = options;
    }

    public UUID getWorkerUUID() {
        return workerUUID;
    }

    public String getViewerName() {
        return viewerName;
    }

    public int getNewLevel() {
        return newLevel;
    }

    public List<LevelUpOption> getOptions() {
        return options;
    }

    public long getTimestamp() {
        return timestamp;
    }

    /**
     * Aktiviert das Level-Up als vorderstes der Warteschlange:
     * frischer Timestamp + neuer 5-Minuten-Timeout (Visualizer kündigt es dann neu an)
     */
    public void activate() {
        this.timestamp = System.currentTimeMillis();
        this.expiresAt = timestamp + (TIMEOUT_SECONDS * 1000L);
    }

    /**
     * Prüft ob Level-Up verfallen ist
     */
    public boolean isExpired() {
        return System.currentTimeMillis() > expiresAt;
    }

    /**
     * Gibt verbleibende Sekunden zurück
     */
    public long getRemainingSeconds() {
        long remaining = (expiresAt - System.currentTimeMillis()) / 1000;
        return Math.max(0, remaining);
    }

    /**
     * Gibt Option mit ID zurück (1, 2, oder 3)
     */
    public LevelUpOption getOption(int optionId) {
        for (LevelUpOption option : options) {
            if (option.getOptionId() == optionId) {
                return option;
            }
        }
        return null;
    }

    /**
     * Serialisiert zu JSON für Streamerbot-Export
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("viewer_name", viewerName);
        json.addProperty("worker_uuid", workerUUID.toString());
        json.addProperty("level", newLevel);
        json.addProperty("timestamp", timestamp);
        json.addProperty("expires_at", expiresAt);
        json.addProperty("remaining_seconds", getRemainingSeconds());

        JsonArray optionsArray = new JsonArray();
        for (LevelUpOption option : options) {
            optionsArray.add(option.toJson());
        }
        json.add("options", optionsArray);

        return json;
    }

    /**
     * Deserialisiert von JSON
     */
    public static PendingLevelUp fromJson(JsonObject json) {
        UUID workerUUID = UUID.fromString(json.get("worker_uuid").getAsString());
        String viewerName = json.get("viewer_name").getAsString();
        int level = json.get("level").getAsInt();
        long timestamp = json.get("timestamp").getAsLong();
        long expiresAt = json.get("expires_at").getAsLong();

        List<LevelUpOption> options = new ArrayList<>();
        JsonArray optionsArray = json.getAsJsonArray("options");
        for (int i = 0; i < optionsArray.size(); i++) {
            options.add(LevelUpOption.fromJson(optionsArray.get(i).getAsJsonObject()));
        }

        return new PendingLevelUp(workerUUID, viewerName, level, timestamp, expiresAt, options);
    }
}
