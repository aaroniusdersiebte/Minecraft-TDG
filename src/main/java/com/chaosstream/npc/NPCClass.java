package com.chaosstream.npc;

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
    STONE_MINER("Stein-Sammler", "§7", 20.0, 3.0, 1.0, Items.STONE_PICKAXE, 10),
    IRON_MINER("Eisen-Sammler", "§f", 20.0, 3.0, 1.0, Items.IRON_PICKAXE, 5),
    GOLD_MINER("Gold-Sammler", "§6", 20.0, 3.0, 1.0, Items.GOLDEN_PICKAXE, 3),
    FARMER("Bauer", "§a", 20.0, 3.0, 1.0, Items.IRON_HOE, 15),
    MUSHROOM_COLLECTOR("Pilz-Sammler", "§5", 20.0, 3.0, 1.0, Items.RED_MUSHROOM, 5),  // NEU
    WOOD_COLLECTOR("Holz-Sammler", "§6", 20.0, 3.0, 1.0, Items.IRON_AXE, 10),         // NEU

    // Verarbeiter (COOK und BLASTER kämpfen nachts, ALCHEMIST und BLACKSMITH nicht)
    COOK("Koch", "§c", 20.0, 3.0, 1.0, Items.CAMPFIRE, 0),
    BLACKSMITH("Schmied", "§8", 25.0, 4.0, 1.0, Items.ANVIL, 0),
    ALCHEMIST("Alchemist", "§5", 20.0, 0.0, 1.0, Items.BREWING_STAND, 0),
    BLASTER("Bastler", "§c", 20.0, 2.0, 1.0, Items.TNT, 0),  // Zement + Repair Kits

    // Supporter (Kämpfen NICHT nachts)
    HEALER("Heiler", "§d", 30.0, 0.0, 1.0, Items.GOLDEN_APPLE, 0),
    BUILDER("Baumeister", "§e", 25.0, 2.0, 1.0, Items.GOLDEN_PICKAXE, 0);

    private final String displayName;
    private final String colorCode;
    private final double baseHP;
    private final double baseDamage;
    private final double baseSpeed;
    private final Item handItem;
    private final int dailyOutput;  // Ressourcen pro Tag (0 = keine passive Generierung)

    NPCClass(String displayName, String colorCode, double baseHP, double baseDamage,
             double baseSpeed, Item handItem, int dailyOutput) {
        this.displayName = displayName;
        this.colorCode = colorCode;
        this.baseHP = baseHP;
        this.baseDamage = baseDamage;
        this.baseSpeed = baseSpeed;
        this.handItem = handItem;
        this.dailyOutput = dailyOutput;
    }

    // Getters
    public String getDisplayName() {
        return displayName;
    }

    public String getColorCode() {
        return colorCode;
    }

    public double getBaseHP() {
        return baseHP;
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

    public int getDailyOutput() {
        return dailyOutput;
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
