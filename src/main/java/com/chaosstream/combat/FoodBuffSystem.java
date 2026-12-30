package com.chaosstream.combat;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * System für Essen-Buffs nachts
 *
 * Wirkung: Verkürzt Combat-Delay von 6 Sekunden auf 2 Sekunden
 * NPCs können so zwischen Kämpfen schneller regenerieren
 *
 * Verteilung: 1 Essen pro aktivem NPC bei Nachtanbruch
 */
public class FoodBuffSystem {
    private static final Logger LOGGER = LoggerFactory.getLogger("FoodBuffSystem");

    /**
     * Aktiviert Essen-Buffs bei Sonnenuntergang
     * Jeder NPC mit Essen bekommt verkürzten Combat-Delay (6s → 2s)
     */
    public static void activateNightBuffs(MinecraftServer server) {
        ResourceManager rm = ResourceManager.getInstance();
        // Reserve für Wiederbelebungen bleibt unangetastet
        int cost = BalanceConfig.get().getInt("costs.food_buff");
        int availableFood = Math.max(0, rm.getResourceCount(ResourceType.FOOD)
            - BalanceConfig.get().getInt("costs.buff_food_reserve"));

        if (availableFood < Math.max(1, cost)) {
            LOGGER.info("Kein Essen verfügbar - keine Food-Buffs");
            return;
        }

        int buffedCount = 0;
        NPCManager npcManager = NPCManager.getInstance();
        ServerWorld overworld = server.getOverworld();

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;
            if (availableFood < cost) break;

            // Überspringe NPCs die bereits einen Buff haben
            if (worker.hasFoodBuff()) continue;

            CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity == null || !entity.isAlive()) continue;

            // Aktiviere Food-Buff
            worker.setFoodBuff(true);

            // Grüne Partikel-Effekt (HAPPY_VILLAGER = grüne Sterne)
            if (overworld != null) {
                overworld.spawnParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    entity.getX(),
                    entity.getY() + 1.5,
                    entity.getZ(),
                    10,  // Anzahl Partikel
                    0.3, 0.3, 0.3,  // Spread
                    0.0  // Speed
                );
            }

            availableFood -= cost;
            buffedCount++;
        }

        // Verbrauche Essen
        if (buffedCount > 0) {
            rm.consumeResource(ResourceType.FOOD, buffedCount * cost);
            ResourceFlowTracker.getInstance().recordConsumption(ResourceType.FOOD, buffedCount * cost, "FOOD_BUFF");
        }

        LOGGER.info("Food-Buffs aktiviert: {} NPCs (Combat-Delay 6s → 2s)", buffedCount);
    }

    /**
     * Deaktiviert Essen-Buffs bei Sonnenaufgang
     */
    public static void deactivateNightBuffs(MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();
        int deactivatedCount = 0;

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.hasFoodBuff()) {
                worker.setFoodBuff(false);
                deactivatedCount++;
            }
        }

        if (deactivatedCount > 0) {
            LOGGER.info("Food-Buffs deaktiviert für {} NPCs", deactivatedCount);
        }
    }
}
