package com.chaosstream.combat;

import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * System für Alchemist-Trank-Buffs bei Nachtanbruch
 * DAMAGE_POTION: Alle NPCs erhalten +25% Schaden
 */
public class AlchemistBuffSystem {
    private static final Logger LOGGER = LoggerFactory.getLogger("AlchemistBuffSystem");

    private static boolean damageBonusActive = false;
    private static final double DAMAGE_BONUS_MULTIPLIER = 1.25;  // +25% Schaden

    /**
     * Aktiviert Damage-Potion-Buff bei Nachtanbruch
     */
    public static void activateDamagePotionBuff(MinecraftServer server) {
        ResourceManager rm = ResourceManager.getInstance();
        int availablePotions = rm.getResourceCount(ResourceType.DAMAGE_POTION);

        if (availablePotions <= 0) {
            LOGGER.info("Keine Schadens-Tränke verfügbar - kein Damage-Buff");
            damageBonusActive = false;
            return;
        }

        // Berechne benötigte Tränke (1 pro aktiven NPC)
        int npcsCount = 0;
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                npcsCount++;
            }
        }

        int consumed = Math.min(availablePotions, npcsCount);
        if (consumed > 0) {
            rm.consumeResource(ResourceType.DAMAGE_POTION, consumed);
            ResourceFlowTracker.getInstance().recordConsumption(ResourceType.DAMAGE_POTION, consumed, "DAMAGE_BUFF");
            damageBonusActive = true;

            // Setze Flag für alle Worker (solange Tränke reichten)
            int appliedCount = 0;
            for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
                if (worker.getState() == WorkerNPC.WorkerState.ACTIVE && !worker.hasAlchemistBuff() && appliedCount < consumed) {
                    worker.setAlchemistBuff(true);
                    appliedCount++;
                }
            }

            LOGGER.info("Damage-Potion-Buff aktiviert: +25% Schaden für {} NPCs ({} Tränke verbraucht)",
                npcsCount, consumed);
        } else {
            damageBonusActive = false;
        }
    }

    /**
     * Deaktiviert Damage-Buff bei Tagesanbruch
     */
    public static void deactivateDamagePotionBuff(MinecraftServer server) {
        if (damageBonusActive) {
            damageBonusActive = false;

            // Reset Flag für alle Worker
            for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
                worker.setAlchemistBuff(false);
            }

            LOGGER.info("Damage-Potion-Buff deaktiviert");
        }
    }

    /**
     * Gibt aktuellen Schaden-Multiplikator zurück
     * @return 1.25 wenn Buff aktiv, sonst 1.0
     */
    public static double getDamageMultiplier() {
        return damageBonusActive ? DAMAGE_BONUS_MULTIPLIER : 1.0;
    }

    /**
     * Prüft ob der Damage-Bonus aktiv ist
     */
    public static boolean isDamageBonusActive() {
        return damageBonusActive;
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        damageBonusActive = false;
    }
}
