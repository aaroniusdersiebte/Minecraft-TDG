package com.chaosstream.npc;

import com.chaosstream.config.BalanceConfig;
import net.minecraft.item.Item;
import net.minecraft.item.Items;

/**
 * Enum für die 12 NPC-Klassen im Economy Tower Defense System
 *
 * Kategorien:
 * - Sammler: Generieren Rohstoffe (STONE_MINER, IRON_MINER, GOLD_MINER, FARMER, MUSHROOM_COLLECTOR, WOOD_COLLECTOR)
 * - Verarbeiter: Verarbeiten Rohstoffe (COOK, BLACKSMITH, ALCHEMIST, BLASTER/Bastler)
 * - Supporter: Spezial-Aufgaben (HEALER, BUILDER)
 */
public enum NPCClass {
    // Sammler (Kämpfen nachts)
    STONE_MINER("Stein-Sammler", "§7", 3.0, 1.0, Items.STONE_PICKAXE),
    IRON_MINER("Eisen-Sammler", "§f", 3.0, 1.0, Items.IRON_PICKAXE),
    GOLD_MINER("Gold-Sammler", "§6", 3.0, 1.0, Items.GOLDEN_PICKAXE),
    FARMER("Bauer", "§a", 3.0, 1.0, Items.IRON_HOE),
    MUSHROOM_COLLECTOR("Pilz-Sammler", "§5", 3.0, 1.0, Items.RED_MUSHROOM),  // NEU
    WOOD_COLLECTOR("Holz-Sammler", "§6", 3.0, 1.0, Items.IRON_AXE),         // NEU

    // Verarbeiter (COOK und BLASTER kämpfen nachts, ALCHEMIST und BLACKSMITH nicht)
    COOK("Koch", "§c", 3.0, 1.0, Items.CAMPFIRE),
    BLACKSMITH("Schmied", "§8", 4.0, 1.0, Items.ANVIL),
    ALCHEMIST("Alchemist", "§5", 0.0, 1.0, Items.BREWING_STAND),
    BLASTER("Bastler", "§c", 2.0, 1.0, Items.TNT),  // Zement + Repair Kits

    // Supporter (Kämpfen NICHT nachts)
    HEALER("Heiler", "§d", 0.0, 1.0, Items.GOLDEN_APPLE),
    BUILDER("Baumeister", "§e", 2.0, 1.0, Items.GOLDEN_PICKAXE);

    private final String displayName;
    private final String colorCode;
    private final double baseDamage;
    private final double baseSpeed;
    private final Item handItem;

    // MP8: base_hp und daily_output kommen aus chaos-balance.json ("classes")
    NPCClass(String displayName, String colorCode, double baseDamage,
             double baseSpeed, Item handItem) {
        this.displayName = displayName;
        this.colorCode = colorCode;
        this.baseDamage = baseDamage;
        this.baseSpeed = baseSpeed;
        this.handItem = handItem;
    }

    // Getters
    public String getDisplayName() {
        return displayName;
    }

    public String getColorCode() {
        return colorCode;
    }

    public double getBaseHP() {
        return BalanceConfig.get().getDouble("classes." + toCommandString() + ".base_hp");
    }

    public double getBaseDamage() {
        return baseDamage;
    }

    public double getBaseSpeed() {
        return baseSpeed;
    }

    public Item getHandItem() {
        return handItem;
    }

    /** @return Ressourcen pro Tag (0 = keine passive Generierung) */
    public int getDailyOutput() {
        return BalanceConfig.get().getInt("classes." + toCommandString() + ".daily_output");
    }

    /**
     * Ist dieser NPC ein Sammler? (Generiert Rohstoffe)
     */
    public boolean isCollector() {
        return this == STONE_MINER || this == IRON_MINER || this == GOLD_MINER
            || this == FARMER || this == MUSHROOM_COLLECTOR || this == WOOD_COLLECTOR;
    }

    /**
     * Ist dieser NPC ein Verarbeiter? (Verarbeitet Rohstoffe)
     */
    public boolean isProcessor() {
        return this == COOK || this == BLACKSMITH || this == ALCHEMIST || this == BLASTER;
    }

    /**
     * Ist dieser NPC ein Supporter? (Spezial-Aufgaben)
     */
    public boolean isSupporter() {
        return this == HEALER || this == BUILDER;
    }

    /**
     * Kämpft dieser NPC nachts?
     * - Sammler: Ja (inkl. MUSHROOM_COLLECTOR, WOOD_COLLECTOR)
     * - Verarbeiter: COOK und BLASTER kämpfen, ALCHEMIST und BLACKSMITH nicht
     * - Supporter: Nein
     *
     * HINWEIS: Blacksmith kämpft NICHT mehr nachts - hat Tower-Reload-Priorität!
     */
    public boolean fightsAtNight() {
        if (isCollector()) return true;
        if (isProcessor()) {
            return this == COOK || this == BLASTER;  // BLASTER kämpft nachts
        }
        return false;
    }

    /**
     * Soll dieser NPC Türme nachladen? (Nur Blacksmith)
     * Dieser NPC hat nachts die höchste Priorität für Tower-Reload statt Kampf
     */
    public boolean reloadsTowersAtNight() {
        return this == BLACKSMITH;
    }

    /**
     * Konvertiert String zu NPCClass (case-insensitive)
     * Unterstützt: "stone_miner", "iron_miner", etc.
     */
    public static NPCClass fromString(String str) {
        if (str == null) return null;

        // Alias support
        if (str.equalsIgnoreCase("bastler")) {
            return BLASTER;
        }

        try {
            return valueOf(str.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Gibt lowercase String zurück (für JSON-Commands)
     * z.B. STONE_MINER → "stone_miner"
     */
    public String toCommandString() {
        return this.name().toLowerCase();
    }
}
