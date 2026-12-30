package com.chaosstream.combat;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * System für Alchemist-Trank-Buffs bei Nachtanbruch
 * Alchemist (MG10): Alle NPCs erhalten +25% Schaden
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
        damageBonusActive = false;

        // MG10: Den Buff gibt es nur mit mindestens einem aktiven Alchemisten
        java.util.List<WorkerNPC> targets = new java.util.ArrayList<>();
        boolean alchemist = false;
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;
            if (worker.getNpcClass() == NPCClass.ALCHEMIST && !worker.isOnExpedition()) alchemist = true;
            if (!worker.hasAlchemistBuff()) targets.add(worker);
        }
        if (!alchemist) return;

        int cost = BalanceConfig.get().getInt("costs.damage_buff");
        int spendable = Math.max(0, rm.getResourceCount(ResourceType.FOOD)
            - BalanceConfig.get().getInt("costs.buff_food_reserve"));
        int buffed = cost <= 0 ? targets.size() : Math.min(targets.size(), spendable / cost);
        if (buffed <= 0) {
            LOGGER.info("Zu wenig Nahrung für Schadens-Tränke - kein Damage-Buff");
            return;
        }

        rm.consumeResource(ResourceType.FOOD, buffed * cost);
        ResourceFlowTracker.getInstance().recordConsumption(ResourceType.FOOD, buffed * cost, "DAMAGE_BUFF");
        damageBonusActive = true;
        targets.subList(0, buffed).forEach(worker -> worker.setAlchemistBuff(true));
        LOGGER.info("Damage-Potion-Buff aktiviert: +25% Schaden für {} NPCs", buffed);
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
