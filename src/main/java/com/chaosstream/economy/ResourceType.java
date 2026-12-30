package com.chaosstream.economy;

/**
 * MG10: 4 Ressourcen. Material, Metall und Nahrung sammeln die Sammler,
 * Munition stellen Handwerker aus Material her.
 */
public enum ResourceType {
    MATERIAL("Material", "§7", true),
    METAL("Metall", "§f", true),
    FOOD("Nahrung", "§a", true),
    AMMO("Munition", "§e", false);

    private final String displayName;
    private final String colorCode;
    private final boolean raw;

    ResourceType(String displayName, String colorCode, boolean raw) {
        this.displayName = displayName;
        this.colorCode = colorCode;
        this.raw = raw;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getColorCode() {
        return colorCode;
    }

    /** Wird gesammelt (im Gegensatz zur hergestellten Munition). */
    public boolean isRawResource() {
        return raw;
    }

    /**
     * Ressource aus Spielstand oder Konfig, inklusive der 12 alten Namen (deren Bestände
     * werden beim Laden zusammengerechnet).
     *
     * @return Ressource oder null bei unbekanntem Namen
     */
    public static ResourceType fromString(String name) {
        if (name == null) return null;
        return switch (name.toUpperCase(java.util.Locale.ROOT)) {
            case "MATERIAL", "STONE", "WOOD", "CEMENT", "REPAIR_KIT" -> MATERIAL;
            case "METAL", "IRON", "GOLD", "ARMOR" -> METAL;
            case "FOOD", "RAW_FOOD", "COOKED_FOOD", "MUSHROOM", "DAMAGE_POTION" -> FOOD;
            case "AMMO" -> AMMO;
            default -> null;
        };
    }
}
