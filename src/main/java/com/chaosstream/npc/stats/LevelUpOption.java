package com.chaosstream.npc.stats;

import com.google.gson.JsonObject;

import java.util.Random;

/**
 * Datenklasse für eine Level-Up-Option
 *
 * Beim Level-Up erhält der NPC 3 zufällige Optionen zur Auswahl
 */
public class LevelUpOption {

    /**
     * Seltenheitsgrade für Level-Up-Optionen
     */
    public enum Rarity {
        COMMON(1, 1, "§f", "Gewöhnlich"),           // +1 Stat
        RARE(2, 3, "§9", "Selten"),                 // +2-3 Stat (random)
        EPIC(5, 5, "§5", "Episch");                 // +5 Stat

        private final int minValue;
        private final int maxValue;
        private final String colorCode;
        private final String displayName;

        Rarity(int minValue, int maxValue, String colorCode, String displayName) {
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.colorCode = colorCode;
            this.displayName = displayName;
        }

        /**
         * Rollt zufälligen Wert innerhalb Min-Max Range
         */
        public int rollValue(Random random) {
            if (minValue == maxValue) {
                return minValue;
            }
            return minValue + random.nextInt(maxValue - minValue + 1);
        }

        public String getColorCode() {
            return colorCode;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final int optionId;      // 1, 2, oder 3
    private final NPCStat stat;
    private final Rarity rarity;
    private final int value;

    public LevelUpOption(int optionId, NPCStat stat, Rarity rarity, int value) {
        this.optionId = optionId;
        this.stat = stat;
        this.rarity = rarity;
        this.value = value;
    }

    public int getOptionId() {
        return optionId;
    }

    public NPCStat getStat() {
        return stat;
    }

    public Rarity getRarity() {
        return rarity;
    }

    public int getValue() {
        return value;
    }

    /**
     * Gibt farbcodierten Display-String zurück
     * Format: "§5Episch: Stärke +5"
     */
    public String getDisplayString() {
        return rarity.getColorCode() + rarity.getDisplayName() + ": " + stat.getDisplayName() + " +" + value;
    }

    /**
     * Serialisiert zu JSON für Streamerbot
     */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", optionId);
        json.addProperty("stat", stat.name());
        json.addProperty("rarity", rarity.name());
        json.addProperty("value", value);
        json.addProperty("display", getDisplayString());
        return json;
    }

    /**
     * Deserialisiert von JSON
     */
    public static LevelUpOption fromJson(JsonObject json) {
        int id = json.get("id").getAsInt();
        NPCStat stat = NPCStat.valueOf(json.get("stat").getAsString());
        Rarity rarity = Rarity.valueOf(json.get("rarity").getAsString());
        int value = json.get("value").getAsInt();

        return new LevelUpOption(id, stat, rarity, value);
    }
}
