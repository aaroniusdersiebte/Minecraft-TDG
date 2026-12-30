package com.chaosstream.npc.expedition;

import com.chaosstream.economy.ResourceType;

import java.util.List;

/**
 * Thematische Expeditions-Ziele. Werte siehe conductor/tracks/expedition_mode_20260809/spec.md Abschnitt 2.
 */
public enum ExpeditionQuest {
    MINE(
        "Mine", 5 * 60, 0.85, 0.03,
        List.of(new LootRoll(ResourceType.MATERIAL, 10, 20), new LootRoll(ResourceType.METAL, 5, 10)),
        new BonusLoot(ResourceType.METAL, 1, 3, 0.20)
    ),
    RUINS(
        "Ruinen", 10 * 60, 0.65, 0.08,
        List.of(new LootRoll(ResourceType.MATERIAL, 10, 20), new LootRoll(ResourceType.AMMO, 5, 10)),
        new BonusLoot(ResourceType.METAL, 3, 6, 0.15)
    ),
    WILDERNESS(
        "Wildnis", 10 * 60, 0.70, 0.06,
        List.of(new LootRoll(ResourceType.FOOD, 15, 25), new LootRoll(ResourceType.MATERIAL, 5, 10)),
        null
    ),
    DEPTHS(
        "Tiefen", 20 * 60, 0.45, 0.15,
        List.of(new LootRoll(ResourceType.METAL, 10, 16), new LootRoll(ResourceType.FOOD, 5, 10)),
        new BonusLoot(ResourceType.AMMO, 10, 20, 0.20)
    );

    private final String displayName;
    private final int durationSeconds;
    private final double baseSuccessChance;
    private final double baseDeathChance;
    private final List<LootRoll> guaranteedLoot;
    private final BonusLoot bonusLoot;

    ExpeditionQuest(String displayName, int durationSeconds, double baseSuccessChance, double baseDeathChance,
                     List<LootRoll> guaranteedLoot, BonusLoot bonusLoot) {
        this.displayName = displayName;
        this.durationSeconds = durationSeconds;
        this.baseSuccessChance = baseSuccessChance;
        this.baseDeathChance = baseDeathChance;
        this.guaranteedLoot = guaranteedLoot;
        this.bonusLoot = bonusLoot;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getDurationSeconds() {
        return durationSeconds;
    }

    public double getBaseSuccessChance() {
        return baseSuccessChance;
    }

    public double getBaseDeathChance() {
        return baseDeathChance;
    }

    public List<LootRoll> getGuaranteedLoot() {
        return guaranteedLoot;
    }

    /**
     * Optionale Bonus-Ressource, kann null sein (z.B. WILDERNESS).
     */
    public BonusLoot getBonusLoot() {
        return bonusLoot;
    }

    public record LootRoll(ResourceType type, int min, int max) {}

    public record BonusLoot(ResourceType type, int min, int max, double chance) {}
}
