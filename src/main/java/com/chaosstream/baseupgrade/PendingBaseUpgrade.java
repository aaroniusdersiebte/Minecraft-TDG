package com.chaosstream.baseupgrade;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Ausstehender Base-Level-Up. Global (nicht pro Spieler), da die Base geteilter State ist.
 */
public class PendingBaseUpgrade {
    private final int newLevel;
    private final long timestamp;
    private final long expiresAt;
    private final List<BaseUpgradeOption> options;

    private static final int TIMEOUT_SECONDS = 300; // 5 Minuten

    public PendingBaseUpgrade(int newLevel, List<BaseUpgradeOption> options) {
        this.newLevel = newLevel;
        this.timestamp = System.currentTimeMillis();
        this.expiresAt = timestamp + (TIMEOUT_SECONDS * 1000L);
        this.options = options;
    }

    public PendingBaseUpgrade(int newLevel, long timestamp, long expiresAt, List<BaseUpgradeOption> options) {
        this.newLevel = newLevel;
        this.timestamp = timestamp;
        this.expiresAt = expiresAt;
        this.options = options;
    }

    public int getNewLevel() {
        return newLevel;
    }

    public List<BaseUpgradeOption> getOptions() {
        return options;
    }

    public boolean isExpired() {
        return System.currentTimeMillis() > expiresAt;
    }

    public long getRemainingSeconds() {
        long remaining = (expiresAt - System.currentTimeMillis()) / 1000;
        return Math.max(0, remaining);
    }

    public BaseUpgradeOption getOption(int optionId) {
        for (BaseUpgradeOption option : options) {
            if (option.getOptionId() == optionId) return option;
        }
        return null;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("new_level", newLevel);
        json.addProperty("timestamp", timestamp);
        json.addProperty("expires_at", expiresAt);

        JsonArray optionsArray = new JsonArray();
        for (BaseUpgradeOption option : options) {
            optionsArray.add(option.toJson());
        }
        json.add("options", optionsArray);
        return json;
    }

    public static PendingBaseUpgrade fromJson(JsonObject json) {
        int newLevel = json.get("new_level").getAsInt();
        long timestamp = json.get("timestamp").getAsLong();
        long expiresAt = json.get("expires_at").getAsLong();

        List<BaseUpgradeOption> options = new ArrayList<>();
        JsonArray optionsArray = json.getAsJsonArray("options");
        for (int i = 0; i < optionsArray.size(); i++) {
            options.add(BaseUpgradeOption.fromJson(optionsArray.get(i).getAsJsonObject()));
        }

        return new PendingBaseUpgrade(newLevel, timestamp, expiresAt, options);
    }
}
