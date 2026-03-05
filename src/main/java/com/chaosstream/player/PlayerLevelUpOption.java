package com.chaosstream.player;

import java.util.Random;

/**
 * Level-Up-Option für Spieler (analog zu LevelUpOption für NPCs)
 */
public class PlayerLevelUpOption {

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

        public String getColorCode() { return colorCode; }
        public String getDisplayName() { return displayName; }
    }

    private final int optionId;
    private final PlayerStat stat;
    private final Rarity rarity;
    private final int value;

    public PlayerLevelUpOption(int optionId, PlayerStat stat, Rarity rarity, int value) {
        this.optionId = optionId;
        this.stat = stat;
        this.rarity = rarity;
        this.value = value;
    }

    public int getOptionId() { return optionId; }
    public PlayerStat getStat() { return stat; }
    public Rarity getRarity() { return rarity; }
    public int getValue() { return value; }

    public String getDisplayString() {
        return rarity.getColorCode() + rarity.getDisplayName() + ": " + stat.getDisplayName() + " +" + value;
    }
}
