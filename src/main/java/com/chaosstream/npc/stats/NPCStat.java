package com.chaosstream.npc.stats;

/**
 * Enum für alle Worker-NPC Stats
 *
 * Jeder Stat hat einen Display-Namen und Short-Code für UI
 * Manche Stats haben Caps (max Wert)
 */
public enum NPCStat {
    STRENGTH("Stärke", "STR"),              // Nahkampfschaden / Heilung / Reparatur +10%/Punkt
    DEFENSE("Zähigkeit", "DEF", 75),        // Schadensreduktion % (max 75%)
    DEXTERITY("Geschick", "DEX"),           // Angriffsgeschwindigkeit
    CRITICAL("Präzision", "CRIT", 50),      // Doppelschaden % (max 50%)
    VITALITY("Vitalität", "HP"),            // Maximale HP (+1 HP pro Punkt)
    WORK_SPEED("Arbeitsmoral", "SPEED"),    // Abbau/Crafting-Speed
    EXPERTISE("Expertise", "EFF", 50),      // Double-Drop-Chance % (max 50%)
    MOVEMENT_SPEED("Laufgeschwindigkeit", "MOVE"), // Bewegungsgeschwindigkeit
    HP_REGEN("HP-Regeneration", "REGEN");   // HP-Regeneration (0.1 HP/5 Sek pro Punkt)

    private final String displayName;
    private final String shortCode;
    private final int maxCap;  // -1 = kein Cap

    /**
     * Konstruktor ohne Cap
     */
    NPCStat(String displayName, String shortCode) {
        this(displayName, shortCode, -1);
    }

    /**
     * Konstruktor mit Cap
     */
    NPCStat(String displayName, String shortCode, int maxCap) {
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

    /**
     * Hat dieser Stat einen Max-Cap?
     */
    public boolean hasMaxCap() {
        return maxCap > 0;
    }

    /**
     * Gibt Max-Cap zurück (nur wenn hasMaxCap() true)
     */
    public int getMaxCap() {
        return maxCap;
    }

    /**
     * Wendet Cap an wenn vorhanden
     */
    public int applyCap(int value) {
        if (hasMaxCap() && value > maxCap) {
            return maxCap;
        }
        return value;
    }
}
