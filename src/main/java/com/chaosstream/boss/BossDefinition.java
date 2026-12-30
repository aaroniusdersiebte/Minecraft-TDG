package com.chaosstream.boss;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.boss.BossBar;

/**
 * Statische Präsentations- und Spawn-Daten pro BossType (Basis-Mob, Name, Farbe, Lakaien-Typ).
 * Kampfmechanik (Phasen, Timer, Spezialangriffe) liegt in BossFightManager/boss.goals,
 * nicht hier - diese Klasse ist reine Daten.
 */
public record BossDefinition(
    BossType type,
    EntityType<?> baseType,
    String coloredName,
    String icon,
    BossBar.Color barColor,
    EntityType<?> minionType,
    String coloredMinionName
) {
    public static BossDefinition of(BossType type) {
        return switch (type) {
            case FIRE -> new BossDefinition(type, EntityType.WITHER_SKELETON,
                "§c§l🔥 INFERNO-TYRANN 🔥", "🔥", BossBar.Color.RED,
                EntityType.ZOMBIFIED_PIGLIN, "§6Feuer-Lakai");
            case ICE -> new BossDefinition(type, EntityType.STRAY,
                "§b§l❄ FROST-MONARCH ❄", "❄", BossBar.Color.BLUE,
                EntityType.STRAY, "§bEis-Lakai");
            case POISON -> new BossDefinition(type, EntityType.WITCH,
                "§2§l☠ PEST-ÄLTESTER ☠", "☠", BossBar.Color.GREEN,
                EntityType.HUSK, "§2Pest-Lakai");
            case LIGHTNING -> new BossDefinition(type, EntityType.VINDICATOR,
                "§e§l⚡ STURM-RUFER ⚡", "⚡", BossBar.Color.YELLOW,
                EntityType.VEX, "§eSturm-Lakai");
        };
    }
}
