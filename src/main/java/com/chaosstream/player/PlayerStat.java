package com.chaosstream.player;

/**
 * Enum für alle Spieler-Stats
 *
 * Alle Stats nutzen native Minecraft-Attribute (kein Mixin nötig)
 */
public enum PlayerStat {
    STRENGTH("Stärke", "STR"),             // GENERIC_ATTACK_DAMAGE +0.5/Punkt
    DEFENSE("Verteidigung", "DEF", 20),    // GENERIC_ARMOR +1/Punkt (cap 20)
    VITALITY("Vitalität", "VIT"),          // GENERIC_MAX_HEALTH +2 HP/Punkt
    SPEED("Tempo", "SPD"),                 // GENERIC_MOVEMENT_SPEED +3%/Punkt
    HASTE("Schnelligkeit", "HASTE"),       // GENERIC_ATTACK_SPEED +5%/Punkt
    REGEN("Regeneration", "REGEN"),        // Tick-basiert +0.1 HP/5s/Punkt
    LUCK("Glück", "LUCK"),                 // GENERIC_LUCK +0.5/Punkt
    TOUGHNESS("Zähigkeit", "TOUGH");       // KNOCKBACK_RESISTANCE +5%/Punkt

    private final String displayName;
    private final String shortCode;
    private final int maxCap;  // -1 = kein Cap

    PlayerStat(String displayName, String shortCode) {
        this(displayName, shortCode, -1);
    }

    PlayerStat(String displayName, String shortCode, int maxCap) {
        this.displayName = displayName;
        this.shortCode = shortCode;
        this.maxCap = maxCap;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getShortCode() {
        return shortCode;
    }

    public boolean hasMaxCap() {
        return maxCap > 0;
    }

    public int getMaxCap() {
        return maxCap;
    }

    public int applyCap(int value) {
        if (hasMaxCap() && value > maxCap) {
            return maxCap;
        }
        return value;
    }
}
