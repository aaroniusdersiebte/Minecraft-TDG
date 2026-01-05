package com.chaosstream.combat;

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
        int availableFood = rm.getResourceCount(ResourceType.COOKED_FOOD);

        if (availableFood <= 0) {
            LOGGER.info("Kein Essen verfügbar - keine Food-Buffs");
            return;
        }

        int buffedCount = 0;
        NPCManager npcManager = NPCManager.getInstance();
        ServerWorld overworld = server.getOverworld();

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;
            if (availableFood <= 0) break;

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

            availableFood--;
            buffedCount++;
        }

        // Verbrauche Essen
        if (buffedCount > 0) {
            rm.consumeResource(ResourceType.COOKED_FOOD, buffedCount);
            ResourceFlowTracker.getInstance().recordConsumption(ResourceType.COOKED_FOOD, buffedCount, "FOOD_BUFF");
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
