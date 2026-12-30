package com.chaosstream.baseupgrade;

import net.minecraft.util.Identifier;

/**
 * Mauer-Tier-Progression: Stein -> Eisen -> Obsidian.
 * Start-Tier ist STEIN (entspricht dem bereits getaggten wall_blocks-Set).
 */
public enum WallTier {
    STONE(0, "Stein", new Identifier("minecraft", "stone_bricks")),
    IRON(1, "Eisen", new Identifier("minecraft", "iron_block")),
    OBSIDIAN(2, "Obsidian", new Identifier("minecraft", "obsidian"));

    private final int index;
    private final String displayName;
    private final Identifier blockId;

    WallTier(int index, String displayName, Identifier blockId) {
        this.index = index;
        this.displayName = displayName;
        this.blockId = blockId;
    }

    public int getIndex() {
        return index;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Identifier getBlockId() {
        return blockId;
    }

    /**
     * Gibt den nächsten Tier zurück, oder null wenn bereits OBSIDIAN (Maximum).
     */
    public WallTier next() {
        return switch (this) {
            case STONE -> IRON;
            case IRON -> OBSIDIAN;
            case OBSIDIAN -> null;
        };
    }

    public static WallTier fromIndex(int index) {
        for (WallTier tier : values()) {
            if (tier.index == index) return tier;
        }
        return STONE;
    }
}
