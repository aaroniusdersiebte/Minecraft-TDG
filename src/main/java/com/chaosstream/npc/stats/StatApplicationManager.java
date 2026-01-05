package com.chaosstream.npc.stats;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.util.math.random.Random;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Singleton Manager für Stat-Anwendung auf NPCs
 *
 * Verantwortlich für:
 * - Attribute-Modifiers (HP, Movement Speed)
 * - Kampf-Modifikationen (Damage, Defense, Critical)
 * - Support-Modifikationen (Healing, Repair)
 * - Passive Effekte (Double-Resource)
 */
public class StatApplicationManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-stats");
    private static StatApplicationManager instance;

    private StatApplicationManager() {
    }

    public static StatApplicationManager getInstance() {
        if (instance == null) {
            instance = new StatApplicationManager();
        }
        return instance;
    }

    // ==================== ATTRIBUTE-MODIFIERS ====================

    /**
     * Wendet Attribute-Modifiers auf Worker an (HP, Movement Speed, Armor, Attack Speed)
     *
     * Wird beim Spawn/Reaktivierung aufgerufen
     */
    public void applyAttributeModifiers(CustomWorkerEntity worker, StatContainer stats) {
        if (worker == null || stats == null) return;

        // HP (Vitality): +1 HP pro Punkt
        int vitalityBonus = stats.getStat(NPCStat.VITALITY);
        if (vitalityBonus > 0) {
            EntityAttributeInstance maxHealth = worker.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            if (maxHealth != null) {
                double baseHealth = maxHealth.getBaseValue();
                maxHealth.setBaseValue(baseHealth + vitalityBonus);
                worker.setHealth(worker.getMaxHealth());  // Heile zu voller HP
                LOGGER.debug("Applied HP bonus: +{} HP (Total: {})", vitalityBonus, worker.getMaxHealth());
            }
        }

        // Movement Speed: +1% pro Punkt
        int moveBonus = stats.getStat(NPCStat.MOVEMENT_SPEED);
        if (moveBonus > 0) {
            EntityAttributeInstance moveSpeed = worker.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
            if (moveSpeed != null) {
                double baseSpeed = moveSpeed.getBaseValue();
                moveSpeed.setBaseValue(baseSpeed * (1.0 + moveBonus * 0.01));
                LOGGER.debug("Applied Movement Speed bonus: +{}% (Multiplier: {})", moveBonus, 1.0 + moveBonus * 0.01);
            }
        }

        // Defense (Armor): +1 Armor pro Punkt (max 75 bei Cap)
        int defenseBonus = stats.getStat(NPCStat.DEFENSE);
        if (defenseBonus > 0) {
            EntityAttributeInstance armor = worker.getAttributeInstance(EntityAttributes.GENERIC_ARMOR);
            if (armor != null) {
                // 1 Armor-Point = ~4% Damage-Reduction
                // 20 Armor = ~50% Reduction, 75 Armor = ~75% Reduction
                armor.setBaseValue(defenseBonus);
                LOGGER.debug("Applied Armor bonus: {} Armor (~{}% Reduction)", defenseBonus, (int)(defenseBonus * 4));
            }
        }

        // Dexterity (Attack Speed): +5% Attack Speed pro Punkt
        int dexBonus = stats.getStat(NPCStat.DEXTERITY);
        if (dexBonus > 0) {
            EntityAttributeInstance attackSpeed = worker.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED);
            if (attackSpeed != null) {
                double baseAttackSpeed = 4.0; // Minecraft-Standard
                attackSpeed.setBaseValue(baseAttackSpeed * (1.0 + dexBonus * 0.05));
                LOGGER.debug("Applied Attack Speed bonus: +{}% (Multiplier: {})", dexBonus * 5, 1.0 + dexBonus * 0.05);
            }
        }
    }

    // ==================== KAMPF-MODIFIKATIONEN ====================

    /**
     * Modifiziert Schaden basierend auf Stärke-Stat
     *
     * Formel: baseDamage * (1 + STR * 0.1)
     */
    public float modifyDamage(float baseDamage, StatContainer stats) {
        int strength = stats.getStat(NPCStat.STRENGTH);
        if (strength <= 0) return baseDamage;

        float multiplier = 1.0f + (strength * 0.1f);
        float modifiedDamage = baseDamage * multiplier;

        LOGGER.debug("Damage modified: {} → {} (STR: {}, Multiplier: {})",
            baseDamage, modifiedDamage, strength, multiplier);

        return modifiedDamage;
    }

    /**
     * Modifiziert eingehenden Schaden basierend auf Defense-Stat
     *
     * HINWEIS: Defense wird jetzt via GENERIC_ARMOR Attribute angewendet (siehe applyAttributeModifiers)
     * Diese Methode ist deprecated und wird nicht mehr verwendet.
     *
     * @deprecated Defense wird automatisch via Armor-Attribute berechnet
     */
    @Deprecated
    public float modifyDefense(float incomingDamage, StatContainer stats) {
        // Defense wird jetzt automatisch via EntityAttributes.GENERIC_ARMOR angewendet
        return incomingDamage;
    }

    /**
     * Rollt für Critical Hit
     *
     * Formel: Chance = min(CRIT * 1%, 50%)
     *
     * @return true wenn Crit, false sonst
     */
    public boolean rollCritical(StatContainer stats, Random random) {
        int critical = stats.getStat(NPCStat.CRITICAL);
        if (critical <= 0) return false;

        // Max 50% Crit-Chance
        float critChance = Math.min(critical * 0.01f, 0.50f);
        boolean isCrit = random.nextFloat() < critChance;

        if (isCrit) {
            LOGGER.debug("Critical Hit! (CRIT: {}, Chance: {}%)", critical, critChance * 100);
        }

        return isCrit;
    }

    // ==================== SUPPORT-MODIFIKATIONEN ====================

    /**
     * Modifiziert Heilung basierend auf Stärke-Stat
     *
     * Formel: baseHealing * (1 + STR * 0.1)
     * Stärke wirkt für Heiler als Heilungs-Bonus
     */
    public float modifyHealing(float baseHealing, StatContainer stats) {
        int strength = stats.getStat(NPCStat.STRENGTH);
        if (strength <= 0) return baseHealing;

        float multiplier = 1.0f + (strength * 0.1f);
        float modifiedHealing = baseHealing * multiplier;

        LOGGER.debug("Healing modified: {} → {} (STR: {}, Multiplier: {})",
            baseHealing, modifiedHealing, strength, multiplier);

        return modifiedHealing;
    }

    /**
     * Modifiziert Reparatur basierend auf Stärke-Stat
     *
     * Formel: baseRepair * (1 + STR * 0.1)
     * Stärke wirkt für Builder als Reparatur-Bonus
     */
    public float modifyRepair(int baseRepair, StatContainer stats) {
        int strength = stats.getStat(NPCStat.STRENGTH);
        if (strength <= 0) return baseRepair;

        float multiplier = 1.0f + (strength * 0.1f);
        float modifiedRepair = baseRepair * multiplier;

        LOGGER.debug("Repair modified: {} → {} (STR: {}, Multiplier: {})",
            baseRepair, modifiedRepair, strength, multiplier);

        return modifiedRepair;
    }

    // ==================== PASSIVE EFFEKTE ====================

    /**
     * Rollt für Double-Resource-Drop
     *
     * Formel: Chance = min(EFF * 1%, 50%)
     *
     * @return true wenn Double-Drop, false sonst
     */
    public boolean rollDoubleResource(StatContainer stats, Random random) {
        int expertise = stats.getStat(NPCStat.EXPERTISE);
        if (expertise <= 0) return false;

        // Max 50% Double-Drop-Chance
        float dropChance = Math.min(expertise * 0.01f, 0.50f);
        boolean isDouble = random.nextFloat() < dropChance;

        if (isDouble) {
            LOGGER.debug("Double Resource Drop! (EFF: {}, Chance: {}%)", expertise, dropChance * 100);
        }

        return isDouble;
    }

    /**
     * Berechnet HP-Regeneration pro Tick
     *
     * Formel: REGEN * 0.1 HP / 5 Sekunden (100 Ticks)
     *
     * @return HP die regeneriert werden sollen
     */
    public float calculateRegenAmount(StatContainer stats) {
        int regen = stats.getStat(NPCStat.HP_REGEN);
        if (regen <= 0) return 0.0f;

        // 0.1 HP pro Punkt alle 5 Sekunden
        return regen * 0.1f;
    }

    // ==================== UTILITY ====================

    /**
     * Gibt Stat-Zusammenfassung als String zurück (für Debugging)
     */
    public String getStatsDebugString(StatContainer stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("Stats{");

        for (NPCStat stat : NPCStat.values()) {
            int value = stats.getStat(stat);
            if (value > 0) {
                sb.append(stat.getShortCode()).append(":").append(value).append(" ");
            }
        }

        sb.append("}");
        return sb.toString();
    }
}
