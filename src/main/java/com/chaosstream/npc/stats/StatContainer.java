package com.chaosstream.npc.stats;

import com.google.gson.JsonObject;

import java.util.EnumMap;
import java.util.Map;

/**
 * Container für Worker-NPC Stats
 *
 * Verwendet EnumMap für optimale Performance
 * Alle Stats starten bei 0
 */
public class StatContainer {
    private final Map<NPCStat, Integer> stats = new EnumMap<>(NPCStat.class);

    /**
     * Konstruktor: Initialisiert alle Stats mit 0
     */
    public StatContainer() {
        for (NPCStat stat : NPCStat.values()) {
            stats.put(stat, 0);
        }
    }

    /**
     * Gibt Wert eines Stats zurück
     */
    public int getStat(NPCStat stat) {
        return stats.getOrDefault(stat, 0);
    }

    /**
     * Fügt Wert zu einem Stat hinzu (respektiert Caps)
     */
    public void addStat(NPCStat stat, int amount) {
        int currentValue = getStat(stat);
        int newValue = currentValue + amount;

        // Wende Cap an wenn vorhanden
        newValue = stat.applyCap(newValue);

        stats.put(stat, newValue);
    }

    /**
     * Setzt Stat auf spezifischen Wert (respektiert Caps)
     */
    public void setStat(NPCStat stat, int value) {
        value = stat.applyCap(value);
        stats.put(stat, value);
    }

    /**
     * Serialisiert zu JSON
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        for (Map.Entry<NPCStat, Integer> entry : stats.entrySet()) {
            // Nur Stats mit Wert > 0 speichern (Platz sparen)
            if (entry.getValue() > 0) {
                json.addProperty(entry.getKey().name(), entry.getValue());
            }
        }
        return json;
    }

    /**
     * Deserialisiert von JSON
     */
    public static StatContainer fromJson(JsonObject json) {
        StatContainer container = new StatContainer();

        for (NPCStat stat : NPCStat.values()) {
            if (json.has(stat.name())) {
                int value = json.get(stat.name()).getAsInt();
                container.setStat(stat, value);
            }
        }

        return container;
    }

    /**
     * Gibt Map mit allen Stats zurück (read-only)
     */
    public Map<NPCStat, Integer> getAllStats() {
        return new EnumMap<>(stats);  // Kopie für Sicherheit
    }
}
