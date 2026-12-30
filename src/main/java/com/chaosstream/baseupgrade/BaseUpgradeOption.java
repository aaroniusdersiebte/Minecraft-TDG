package com.chaosstream.baseupgrade;

import com.google.gson.JsonObject;

import java.util.Random;

/**
 * Eine Base-Upgrade-Option (analog zu LevelUpOption/PlayerLevelUpOption).
 */
public class BaseUpgradeOption {

    /**
     * Seltenheitsgrade - gleiche Roll-Logik wie LevelUpOption.Rarity.
     */
    public enum Rarity {
        COMMON(1, 1, "§f", "Gewöhnlich"),
        RARE(2, 3, "§9", "Selten"),
        EPIC(5, 5, "§5", "Episch");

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

        public int rollValue(Random random) {
            if (minValue == maxValue) return minValue;
            return minValue + random.nextInt(maxValue - minValue + 1);
        }

        public String getColorCode() {
            return colorCode;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final int optionId;
    private final BaseUpgradeType type;
    private final GeneralBuffType generalBuffType; // nur gesetzt wenn type == GENERAL_BUFF
    private final Rarity rarity;
    private final int magnitude;

    public BaseUpgradeOption(int optionId, BaseUpgradeType type, GeneralBuffType generalBuffType, Rarity rarity, int magnitude) {
        this.optionId = optionId;
        this.type = type;
        this.generalBuffType = generalBuffType;
        this.rarity = rarity;
        this.magnitude = magnitude;
    }

    public int getOptionId() {
        return optionId;
    }

    public BaseUpgradeType getType() {
        return type;
    }

    public GeneralBuffType getGeneralBuffType() {
        return generalBuffType;
    }

    public Rarity getRarity() {
        return rarity;
    }

    public int getMagnitude() {
        return magnitude;
    }

    /**
     * Farbcodierter Anzeige-String, z.B. "§5Episch: Mauer-HP +50"
     */
    public String getDisplayString() {
        String label = switch (type) {
            case WALL_TIER -> "Mauer-Tier verbessern";
            case TOWER_SLOT -> "Turm-Slots +" + towerSlotGain();
            case WALL_HP_BONUS -> "Mauer-HP +" + (magnitude * 10);
            case GENERAL_BUFF -> generalBuffType.getDisplayName() + " +" + (magnitude * 3) + "%";
        };
        return rarity.getColorCode() + rarity.getDisplayName() + ": " + label;
    }

    private int towerSlotGain() {
        return rarity == Rarity.EPIC ? 2 : 1;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", optionId);
        json.addProperty("type", type.name());
        json.addProperty("general_buff_type", generalBuffType != null ? generalBuffType.name() : "");
        json.addProperty("rarity", rarity.name());
        json.addProperty("magnitude", magnitude);
        json.addProperty("display", getDisplayString());
        return json;
    }

    public static BaseUpgradeOption fromJson(JsonObject json) {
        int id = json.get("id").getAsInt();
        BaseUpgradeType type = BaseUpgradeType.valueOf(json.get("type").getAsString());
        String gbt = json.has("general_buff_type") ? json.get("general_buff_type").getAsString() : "";
        GeneralBuffType generalBuffType = gbt.isEmpty() ? null : GeneralBuffType.valueOf(gbt);
        Rarity rarity = Rarity.valueOf(json.get("rarity").getAsString());
        int magnitude = json.get("magnitude").getAsInt();
        return new BaseUpgradeOption(id, type, generalBuffType, rarity, magnitude);
    }
}
