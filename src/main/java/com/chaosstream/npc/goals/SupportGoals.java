package com.chaosstream.npc.goals;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import net.minecraft.entity.ai.goal.Goal;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumSet;

/**
 * Support-Goals für Worker-NPCs (Passive Regeneration)
 * Wird in allen Modi verwendet (Work, Combat, Follower)
 */
public class SupportGoals {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-support-goals");

    // Combat-Delay Konstanten
    private static final int COMBAT_DELAY_NO_FOOD = 120;  // 6 Sekunden ohne Essen
    private static final int COMBAT_DELAY_WITH_FOOD = 40; // 2 Sekunden mit Essen

    /**
     * PASSIVE-REGEN-GOAL: Regeneriert HP mit Combat-Delay-System
     *
     * Combat-Delay: Regen startet erst X Sekunden nach letztem Schaden
     * - Ohne Essen: 6 Sekunden (120 Ticks)
     * - Mit Essen: 2 Sekunden (40 Ticks)
     *
     * Regen-Werte:
     * - Basis: 3 HP / 5 Sekunden
     * - + REGEN-Stat: +0.1 HP / 5 Sek pro Punkt
     * - + Follower-Bonus: +6 HP / 5 Sek
     */
    public static class PassiveRegenGoal extends Goal {
        private final CustomWorkerEntity worker;
        private int regenTicks = 0;
        private static final int REGEN_INTERVAL = 100; // 5 Sekunden (100 Ticks)

        public PassiveRegenGoal(CustomWorkerEntity worker) {
            this.worker = worker;
            this.setControls(EnumSet.noneOf(Control.class)); // Kein Movement-Control
        }

        @Override
        public boolean canStart() {
            // Immer aktiv (passive Regeneration)
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return worker.isAlive();
        }

        @Override
        public void tick() {
            // Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            regenTicks++;

            // Alle 5 Sekunden (100 Ticks)
            if (regenTicks >= REGEN_INTERVAL) {
                regenTicks = 0;

                // Hole Worker-NPC für Stats
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());
                if (npcWorker == null) return;

                // === COMBAT-DELAY CHECK ===
                if (worker.getWorld() instanceof ServerWorld serverWorld) {
                    long currentTick = serverWorld.getServer().getTicks();
                    long lastDamageTick = npcWorker.getLastDamageTick();
                    long ticksSinceDamage = currentTick - lastDamageTick;

                    // Bestimme Combat-Delay basierend auf Food-Buff
                    int combatDelay = npcWorker.hasFoodBuff() ? COMBAT_DELAY_WITH_FOOD : COMBAT_DELAY_NO_FOOD;

                    // Keine Regeneration wenn noch im Combat-Delay
                    if (ticksSinceDamage < combatDelay) {
                        return;
                    }
                }

                // === BERECHNE REGEN-AMOUNT ===
                float regenAmount = 3.0f; // Basis-Regen: 3 HP / 5 Sek

                // Hole HP_REGEN-Stat (+0.1 HP/5 Sek pro Punkt)
                int regenStat = npcWorker.getStats().getStat(com.chaosstream.npc.stats.NPCStat.HP_REGEN);
                regenAmount += regenStat * 0.1f;

                // FOLLOWER-BONUS: +6 HP/5sec
                if (npcWorker.isFollowing()) {
                    regenAmount += 6.0f;
                }

                // Keine Regeneration wenn regenAmount <= 0
                if (regenAmount <= 0) return;

                // Nur heilen wenn nicht voll
                float currentHealth = worker.getHealth();
                float maxHealth = worker.getMaxHealth();
                if (currentHealth < maxHealth) {
                    float newHealth = Math.min(currentHealth + regenAmount, maxHealth);
                    this.worker.setHealth(newHealth);

                    // Partikel-Effekt bei Heilung
                    if (worker.getWorld() instanceof ServerWorld serverWorld) {
                        serverWorld.spawnParticles(
                            ParticleTypes.HEART,
                            this.worker.getX(),
                            this.worker.getY() + 1.5,
                            this.worker.getZ(),
                            1, 0.2, 0.2, 0.2, 0.0
                        );
                    }
                }
            }
        }
    }
}
