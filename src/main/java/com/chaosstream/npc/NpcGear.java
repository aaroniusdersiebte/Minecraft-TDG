package com.chaosstream.npc;

import net.minecraft.item.Item;
import net.minecraft.item.Items;

/**
 * MG13: Sichtbare Ausrüstungsstufen. Reine Optik: der Client leitet die Ausrüstung aus Level und Klasse ab,
 * es werden keine Items angelegt (sonst würden Rüstungs-/Schadens-Attribute das Balancing ändern).
 *
 * <ul>
 *   <li>Level → Material: Waffe/Werkzeug Holz, Stein, Eisen, Diamant, Netherit; Rüstung ab Level 5.</li>
 *   <li>Spezialisierung → eigenes Item und Kappe in Klassenfarbe.</li>
 * </ul>
 */
public final class NpcGear {
    /** Ab diesem Level glänzen Waffe und Rüstung. */
    public static final int GLINT_LEVEL = 25;

    /** Rüstungsmaterial; {@code textureName} = Vanilla-Textur unter {@code textures/models/armor/}. */
    public enum Armor {
        NONE(null), LEATHER("leather"), CHAINMAIL("chainmail"), IRON("iron"), DIAMOND("diamond");

        private final String textureName;

        Armor(String textureName) {
            this.textureName = textureName;
        }

        public String textureName() {
            return textureName;
        }
    }

    private NpcGear() {
    }

    /** @return Ausrüstungsstufe 0-4 (ab Level 1 / 5 / 10 / 15 / 20) */
    public static int tier(int level) {
        return Math.max(0, Math.min(4, level / 5));
    }

    /** Brustplatte ab Stufe 1. */
    public static Armor chest(int level) {
        return Armor.values()[tier(level)];
    }

    /** Stiefel ab Stufe 2, Material wie die Brustplatte. */
    public static Armor boots(int level) {
        return tier(level) >= 2 ? chest(level) : Armor.NONE;
    }

    /** Beinschutz ab Stufe 3, Material wie die Brustplatte. */
    public static Armor legs(int level) {
        return tier(level) >= 3 ? chest(level) : Armor.NONE;
    }

    /** Spezialisierte NPCs tragen eine Kappe in Klassenfarbe. */
    public static boolean hasSpecCap(NPCClass npcClass) {
        return npcClass.isSpecialization();
    }

    public static boolean hasGlint(int level) {
        return level >= GLINT_LEVEL;
    }

    /** Waffe/Werkzeug in der Materialstufe des Levels; Klassen ohne Werkzeug behalten ihr Item. */
    public static Item handItem(NPCClass npcClass, int level) {
        Item[] tiers = switch (npcClass) {
            case FIGHTER -> new Item[]{Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD,
                    Items.DIAMOND_SWORD, Items.NETHERITE_SWORD};
            case BERSERKER -> new Item[]{Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE,
                    Items.DIAMOND_AXE, Items.NETHERITE_AXE};
            case GATHERER, MINER -> new Item[]{Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE,
                    Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE};
            case FARMER -> new Item[]{Items.WOODEN_HOE, Items.STONE_HOE, Items.IRON_HOE,
                    Items.DIAMOND_HOE, Items.NETHERITE_HOE};
            case CRAFTER -> new Item[]{Items.WOODEN_SHOVEL, Items.STONE_SHOVEL, Items.IRON_SHOVEL,
                    Items.DIAMOND_SHOVEL, Items.NETHERITE_SHOVEL};
            default -> null;
        };
        return tiers == null ? npcClass.getHandItem() : tiers[tier(level)];
    }

    /** @return Klasse zum synchronisierten Anzeigenamen, null wenn (noch) unbekannt */
    public static NPCClass byDisplayName(String displayName) {
        for (NPCClass c : NPCClass.values()) {
            if (c.getDisplayName().equals(displayName)) return c;
        }
        return null;
    }
}
