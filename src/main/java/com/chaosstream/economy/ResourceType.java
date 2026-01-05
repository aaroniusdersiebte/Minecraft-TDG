package com.chaosstream.economy;

/**
 * Enum für die 12 Ressourcen-Typen im Economy System
 *
 * Kategorien:
 * - Rohstoffe: STONE, IRON, GOLD, RAW_FOOD, MUSHROOM, WOOD (passive Generierung)
 * - Verarbeitet: CEMENT, AMMO, REPAIR_KIT, COOKED_FOOD, ARMOR, DAMAGE_POTION (keine passive Generierung)
 */
public enum ResourceType {
    // Rohstoffe (generiert von Sammlern)
    STONE("Stein", "§7", 10),
    IRON("Eisen", "§f", 5),
    GOLD("Gold", "§6", 3),
    RAW_FOOD("Nahrungsmittel", "§a", 15),
    MUSHROOM("Pilze", "§5", 5),      // NEU: Pilz-Sammler
    WOOD("Holz", "§6", 10),          // NEU: Holz-Sammler

    // Verarbeitete Ressourcen (produziert von Verarbeitern)
    CEMENT("Zement", "§8", 0),
    AMMO("Munition", "§f", 0),
    REPAIR_KIT("Repair Kit", "§6", 0),
    COOKED_FOOD("Essen", "§c", 0),
    ARMOR("Rüstung", "§b", 0),              // NEU: Schmied stellt her
    DAMAGE_POTION("Schadens-Trank", "§4", 0); // NEU: Ersetzt POTIONS

    private final String displayName;
    private final String colorCode;
    private final int dailyOutput;  // 0 = keine passive Generierung

    ResourceType(String displayName, String colorCode, int dailyOutput) {
        this.displayName = displayName;
        this.colorCode = colorCode;
        this.dailyOutput = dailyOutput;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getColorCode() {
        return colorCode;
    }

    public int getDailyOutput() {
        return dailyOutput;
    }

    /**
     * Ist dies eine Rohstoff-Ressource? (passive Generierung)
     */
    public boolean isRawResource() {
        return dailyOutput > 0;
    }

    /**
     * Ist dies eine verarbeitete Ressource?
     */
    public boolean isProcessedResource() {
        return dailyOutput == 0;
    }
}
