package com.chaosstream.player;

import com.google.gson.JsonObject;

import java.util.EnumMap;
import java.util.Map;

/**
 * Container für Spieler-Stats (analog zu StatContainer für NPCs)
 */
public class PlayerStatContainer {
    private final Map<PlayerStat, Integer> stats = new EnumMap<>(PlayerStat.class);

    public PlayerStatContainer() {
        for (PlayerStat stat : PlayerStat.values()) {
            stats.put(stat, 0);
        }
    }

    public int getStat(PlayerStat stat) {
        return stats.getOrDefault(stat, 0);
    }

    public void addStat(PlayerStat stat, int amount) {
        int newValue = getStat(stat) + amount;
        newValue = stat.applyCap(newValue);
        stats.put(stat, newValue);
    }

    public void setStat(PlayerStat stat, int value) {
        stats.put(stat, stat.applyCap(value));
    }

    public void clear() {
        for (PlayerStat stat : PlayerStat.values()) {
            stats.put(stat, 0);
        }
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        for (Map.Entry<PlayerStat, Integer> entry : stats.entrySet()) {
            if (entry.getValue() > 0) {
                json.addProperty(entry.getKey().name(), entry.getValue());
            }
        }
        return json;
    }

    public static PlayerStatContainer fromJson(JsonObject json) {
        PlayerStatContainer container = new PlayerStatContainer();
        for (PlayerStat stat : PlayerStat.values()) {
            if (json.has(stat.name())) {
                container.setStat(stat, json.get(stat.name()).getAsInt());
            }
        }
        return container;
    }

    public Map<PlayerStat, Integer> getAllStats() {
        return new EnumMap<>(stats);
    }
}
