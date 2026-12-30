package com.chaosstream;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceType;

import java.util.Collections;
import java.util.Map;

/**
 * MG5: Konstanten für Turm-Stufen (1–3).
 * MP8: Multiplikatoren und Upgrade-Kosten aus chaos-balance.json.
 * Reine Daten-Klasse ohne Server-Abhängigkeiten – wird auch vom Client (Village Terminal) gelesen.
 */
public final class TowerLevelConfig {

    /** Niedrigste Stufe (neu gebaute Türme) */
    public static final int MIN_LEVEL = 1;
    /** Höchste Stufe */
    public static final int MAX_LEVEL = 3;

    /** Zusätzliche Resistance-Stufe des Rüstungsturms ab Stufe 3 */
    public static final int ARMORER_BONUS_AMPLIFIER_LEVEL = 3;

    private TowerLevelConfig() {
    }

    /** Begrenzt ein Level auf den gültigen Bereich 1–3 */
    public static int clampLevel(int level) {
        return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
    }

    public static double getRangeMultiplier(int level) {
        return BalanceConfig.get().getDouble("tower_levels.range", clampLevel(level) - 1);
    }

    public static float getDamageMultiplier(int level) {
        return (float) BalanceConfig.get().getDouble("tower_levels.damage", clampLevel(level) - 1);
    }

    public static double getCooldownMultiplier(int level) {
        return BalanceConfig.get().getDouble("tower_levels.cooldown", clampLevel(level) - 1);
    }

    /**
     * Upgrade-Kosten aus der Dorf-Economy, um auf targetLevel zu kommen.
     * Angriffstürme brauchen Bau-/Kampfmaterial, Support-Türme Versorgungsgüter.
     *
     * @param type        Turm-Typ
     * @param targetLevel Ziel-Stufe (2 oder 3)
     * @return Kosten (leer, wenn targetLevel ungültig)
     */
    public static Map<ResourceType, Integer> getUpgradeCost(TowerType type, int targetLevel) {
        if (type == null || targetLevel <= MIN_LEVEL || targetLevel > MAX_LEVEL) {
            return Collections.emptyMap();
        }
        return BalanceConfig.get().getResourceCost("towers." + type.getId() + ".upgrade_cost.level" + targetLevel);
    }

    /** Kurzbeschreibung der Boni einer Stufe für GUI/Chat, z. B. "+20% Reichweite, +30% Schaden, -15% Cooldown" */
    public static String describeBonus(int level) {
        int lvl = clampLevel(level);
        if (lvl == MIN_LEVEL) {
            return "Basiswerte";
        }
        return String.format("+%d%% Reichweite, +%d%% Schaden, -%d%% Cooldown",
                Math.round((getRangeMultiplier(lvl) - 1.0) * 100),
                Math.round((getDamageMultiplier(lvl) - 1.0f) * 100),
                Math.round((1.0 - getCooldownMultiplier(lvl)) * 100));
    }
}
