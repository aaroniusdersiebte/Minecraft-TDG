package com.chaosstream.npc.goals;

import com.chaosstream.combat.AlchemistBuffSystem;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.TargetingUtils;
import com.chaosstream.npc.stats.StatApplicationManager;
import com.chaosstream.npc.stats.XPManager;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.HostileEntity;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

/**
 * Follower-Goals für Worker-NPCs (Follow-Modus)
 * Enthält Goals für Combat und Follow-Verhalten
 * Berücksichtigt jetzt die Follower-Modi (DEFENSIV/AGGRESSIV)
 */
public class FollowerGoals {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-follower-goals");

    /**
     * FOLLOWER-COMBAT-GOAL: Intelligentes Kampfverhalten für Follower
     * - Greift Mobs in gewissem Radius an
     * - Kehrt zum Owner zurück wenn zu weit entfernt
     * - Passt Reichweite basierend auf AGGRESSIVE/DEFENSIVE Modus an
     */
    public static class FollowerCombatGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final NPCClass npcClass;
        private HostileEntity target;
        private net.minecraft.server.network.ServerPlayerEntity owner;

        private int attackCooldown = 0;
        private BlockPos combatStartPos = null; // Position wo Kampf begann

        // Dynamische Distanzen basierend auf Modus
        private double combatRange;
        private double maxOwnerDistance;
        private double chaseDistance;

        // Statische Konstanten
        private static final double ATTACK_RANGE = 3.0;           // Melee-Angriffsreichweite
        private static final int ATTACK_INTERVAL = 20;            // 1 Sekunde
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 10; // 0.5 Sekunden

        // FIX: Grace-Period nach Goal-Erstellung (verhindert sofortiges Abbrechen nach Modus-Wechsel)
        private int gracePeriodTicks = 40; // 2 Sekunden Grace-Period
        private static final int GRACE_PERIOD_DURATION = 40;

        public FollowerCombatGoal(CustomWorkerEntity worker, NPCClass npcClass) {
            this.worker = worker;
            this.npcClass = npcClass;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.TARGET));
        }

        private void updateDistancesFromMode() {
            NPCManager.FollowerMode mode = NPCManager.getInstance().getFollowerMode();
            if (mode == NPCManager.FollowerMode.AGGRESSIVE) {
                combatRange = 30.0;
                maxOwnerDistance = 40.0;
                chaseDistance = 35.0;
            } else { // DEFENSIVE
                combatRange = 8.0; // Deutlich kleiner
                maxOwnerDistance = 15.0;
                chaseDistance = 10.0;
            }
        }

        @Override
        public boolean canStart() {
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            // Lade Distanzen basierend auf dem aktuellen Modus
            updateDistancesFromMode();

            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());

            // DEBUG: Prüfe warum canStart fehlschlägt
            if (npcWorker == null) {
                LOGGER.warn("[FollowerCombat] canStart FALSE - npcWorker ist NULL für Entity {}", this.worker.getUuid());
                return false;
            }
            if (!npcWorker.isFollowing()) {
                LOGGER.warn("[FollowerCombat] canStart FALSE - {} ist KEIN Follower (isFollowing=false)", npcWorker.getViewerName());
                return false;
            }

            owner = getOwnerPlayer(npcWorker);
            if (owner == null) {
                LOGGER.warn("[FollowerCombat] canStart FALSE - {} hat keinen Owner (followerOf={})",
                    npcWorker.getViewerName(), npcWorker.getFollowerOf());
                return false;
            }
            if (!owner.isAlive()) {
                LOGGER.warn("[FollowerCombat] canStart FALSE - Owner {} ist tot", owner.getName().getString());
                return false;
            }

            double ownerDistance = Math.sqrt(this.worker.squaredDistanceTo(owner));
            if (ownerDistance > maxOwnerDistance) {
                LOGGER.info("[FollowerCombat] canStart FALSE - {} Owner zu weit ({:.1f} > {:.1f})",
                    npcWorker.getViewerName(), ownerDistance, maxOwnerDistance);
                return false;
            }

            target = findNearestHostileMob();

            if (target != null) {
                combatStartPos = this.worker.getBlockPos();
                return true;
            }

            return false;
        }

        @Override
        public boolean shouldContinue() {
            // Grace-Period - während der ersten Ticks nach Goal-Erstellung weniger strikt sein
            boolean inGracePeriod = gracePeriodTicks > 0;
            if (inGracePeriod) {
                gracePeriodTicks--;
            }

            if (target == null || !target.isAlive()) {
                return false;
            }

            if (owner == null || !owner.isAlive()) {
                return false;
            }

            // Distanzen könnten sich geändert haben (Hotkey)
            updateDistancesFromMode();

            double ownerDistance = Math.sqrt(this.worker.squaredDistanceTo(owner));
            // Während Grace-Period großzügigere Distanz-Limits
            double effectiveMaxOwnerDistance = inGracePeriod ? Math.max(maxOwnerDistance, 40.0) : maxOwnerDistance;
            if (ownerDistance > effectiveMaxOwnerDistance) {
                return false;
            }

            // combatStartPos Check nur außerhalb der Grace-Period
            if (!inGracePeriod && combatStartPos != null) {
                double distanceFromStart = Math.sqrt(this.worker.getBlockPos().getSquaredDistance(combatStartPos));
                if (distanceFromStart > chaseDistance) {
                    return false;
                }
            }

            double targetDistance = Math.sqrt(this.worker.squaredDistanceTo(target));
            // Während Grace-Period großzügigere Target-Distanz
            double effectiveCombatRange = inGracePeriod ? Math.max(combatRange, 30.0) : combatRange;
            if (targetDistance > effectiveCombatRange) {
                return false;
            }

            return true;
        }
        @Override
        public void start() {
            // Reset Grace-Period bei Kampfstart
            gracePeriodTicks = GRACE_PERIOD_DURATION;

            if (target != null) {
                worker.getLookControl().lookAt(target, 30.0f, 30.0f);

                // Setze Combat-Flag
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());
                if (npcWorker != null) {
                    npcWorker.setInCombat(true);
                }
            }
        }

        @Override
        public void tick() {
            // Death-Check
            if (GoalBase.checkAndHandleDeath(this.worker)) return;

            if (target == null || !target.isAlive()) {
                stop();
                return;
            }

            // Schaue Ziel an
            worker.getLookControl().lookAt(target, 30.0f, 30.0f);

            double distanceToTarget = this.worker.squaredDistanceTo(target);
            LOGGER.debug("[FollowerCombat] tick() - Distance to target (squared): {}, ATTACK_RANGE^2: {}",
                distanceToTarget, ATTACK_RANGE * ATTACK_RANGE);

            // In Angriffsreichweite?
            if (distanceToTarget <= ATTACK_RANGE * ATTACK_RANGE) {
                worker.getNavigation().stop();

                // Greife an!
                if (attackCooldown == 0) {
                    // Hole Worker für Stat-Modifikationen
                    NPCManager npcManager = NPCManager.getInstance();
                    WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());

                    float baseDamage = getDamageForClass(npcClass);
                    float finalDamage = baseDamage;

                    // Wende Stat-Modifikationen an
                    if (npcWorker != null) {
                        finalDamage = StatApplicationManager.getInstance().modifyDamage(baseDamage, npcWorker.getStats());

                        // Kritischer Treffer
                        if (StatApplicationManager.getInstance().rollCritical(npcWorker.getStats(), this.worker.getRandom())) {
                            finalDamage *= 2.0f;

                            // Crit-Partikel
                            if (this.worker.getWorld() instanceof ServerWorld serverWorld) {
                                serverWorld.spawnParticles(ParticleTypes.CRIT,
                                    target.getX(), target.getY() + target.getHeight() / 2, target.getZ(),
                                    20, 0.3, 0.3, 0.3, 0.1);
                            }
                        }
                    }

                    // NEU: Wende Damage-Potion-Buff an (+25% wenn aktiv)
                    finalDamage *= (float) AlchemistBuffSystem.getDamageMultiplier();

                    target.damage(this.worker.getDamageSources().mobAttack(this.worker), finalDamage);

                    // Tracke Stats
                    if (npcWorker != null) {
                        npcWorker.addDamage((int) finalDamage);
                        if (!target.isAlive()) {
                            npcWorker.addKill();
                            XPManager.getInstance().awardXP(npcWorker.getUuid(), 20, "kill");
                        }
                    }

                    attackCooldown = ATTACK_INTERVAL;

                    // Sound
                    if (this.worker.getWorld() instanceof ServerWorld serverWorld) {
                        serverWorld.playSound(null, this.worker.getBlockPos(),
                            SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, net.minecraft.sound.SoundCategory.HOSTILE,
                            0.7f, 1.0f);
                    }
                }
            } else {
                // Verfolge Ziel - nur neu-pathen wenn nötig
                if (this.worker.getNavigation().isIdle() || !this.worker.getNavigation().isFollowingPath()) {
                    LOGGER.debug("[FollowerCombat] Navigiere zu Target (Distance: {})",
                        String.format("%.2f", Math.sqrt(distanceToTarget)));
                    worker.getNavigation().startMovingTo(target, 1.0);
                } else {
                    LOGGER.debug("[FollowerCombat] Navigation läuft bereits (Distance: {})",
                        String.format("%.2f", Math.sqrt(distanceToTarget)));
                }
            }

            // Cooldown reduzieren
            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            // Setze Combat-Flag zurück
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());
            if (npcWorker != null) {
                npcWorker.setInCombat(false);
            }

            target = null;
            combatStartPos = null;
            worker.getNavigation().stop();
            // Setze Cooldown zurück für schnelleren nächsten Kampf
            attackCooldown = 0;
            // KRITISCH: Setze updateTicks auf UPDATE_INTERVAL damit canStart() SOFORT wieder prüft!
            updateTicks = UPDATE_INTERVAL;
        }


        private HostileEntity findNearestHostileMob() {
            // Nutze die dynamische combatRange
            Box searchBox = this.worker.getBoundingBox().expand(this.combatRange);
            List<HostileEntity> mobs = this.worker.getWorld().getEntitiesByClass(
                HostileEntity.class, searchBox,
                // FIX: canSee() Check entfernt - verursacht Freeze wenn Target hinter Wand/im Core verschwindet
                entity -> entity.isAlive() && TargetingUtils.isTargetWithinVerticalRange(worker, entity, 5.0)
            );

            return mobs.stream()
                .min(Comparator.comparingDouble(this.worker::squaredDistanceTo))
                .orElse(null);
        }

        private net.minecraft.server.network.ServerPlayerEntity getOwnerPlayer(WorkerNPC npcWorker) {
            net.minecraft.server.MinecraftServer server = this.worker.getServer();
            if (server == null) return null;
            return server.getPlayerManager().getPlayer(npcWorker.getFollowerOf());
        }

        private float getDamageForClass(NPCClass npcClass) {
            return switch (npcClass) {
                case STONE_MINER, IRON_MINER, GOLD_MINER, FARMER, MUSHROOM_COLLECTOR, WOOD_COLLECTOR -> 4.0f;
                case COOK, BLACKSMITH, BLASTER, ALCHEMIST -> 3.0f;
                case HEALER, BUILDER -> 2.0f;
            };
        }
    }

    /**
     * FOLLOWER-GOAL: Folge dem Owner-Spieler
     * Passt die Folge-Distanz basierend auf dem AGGRESSIVE/DEFENSIVE Modus an
     */
    public static class FollowPlayerGoal extends Goal {
        private final CustomWorkerEntity worker;
        private net.minecraft.server.network.ServerPlayerEntity owner;

        // Dynamische Distanzen
        private double followDistance;
        private double maxDistance;
        private double teleportDistance;

        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 5;

        public FollowPlayerGoal(CustomWorkerEntity worker) {
            this.worker = worker;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        private void updateDistancesFromMode() {
            NPCManager.FollowerMode mode = NPCManager.getInstance().getFollowerMode();
            if (mode == NPCManager.FollowerMode.AGGRESSIVE) {
                followDistance = 10.0;
                maxDistance = 30.0;
                teleportDistance = 50.0;
            } else { // DEFENSIVE
                followDistance = 6.0;
                maxDistance = 10.0;
                teleportDistance = 25.0;
            }
        }

        @Override
        public boolean canStart() {
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            updateDistancesFromMode();

            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());

            if (npcWorker == null || !npcWorker.isFollowing() || npcWorker.isInCombat()) {
                return false;
            }

            owner = getOwnerPlayer(npcWorker);
            if (owner == null || !owner.isAlive()) {
                return false;
            }

            double distance = Math.sqrt(this.worker.squaredDistanceTo(owner));
            // Starte, wenn die Distanz größer als die maximale Follow-Distanz ist
            return distance > followDistance;
        }

        @Override
        public boolean shouldContinue() {
            if (owner == null || !owner.isAlive()) return false;

            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());
            if (npcWorker == null || !npcWorker.isFollowing() || npcWorker.isInCombat()) {
                return false;
            }

            updateDistancesFromMode();

            double distance = Math.sqrt(this.worker.squaredDistanceTo(owner));
            // Stoppe, wenn wir nah genug dran sind (innerhalb der followDistance)
            return distance > followDistance;
        }
        @Override
        public void tick() {
            if (GoalBase.checkAndHandleDeath(this.worker)) return;

            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(this.worker.getUuid());
            if (npcWorker != null && npcWorker.isInCombat()) {
                return;
            }

            if (owner == null) return;

            updateDistancesFromMode();
            double distance = Math.sqrt(this.worker.squaredDistanceTo(owner));

            if (distance > teleportDistance) {
                teleportToOwner();
                return;
            }

            double speed = distance > maxDistance ? 0.7 : 0.5; // Reduziert von 1.2/0.8
            this.worker.getNavigation().startMovingTo(owner, speed);
        }

        private void teleportToOwner() {
            BlockPos targetPos = owner.getBlockPos();
            worker.teleport(
                owner.getServerWorld(),
                targetPos.getX() + 0.5,
                targetPos.getY(),
                targetPos.getZ() + 0.5,
                java.util.Set.of(),
                worker.getYaw(),
                worker.getPitch()
            );

            if (this.worker.getWorld() instanceof ServerWorld serverWorld) {
                serverWorld.spawnParticles(
                    ParticleTypes.PORTAL,
                    worker.getX(),
                    worker.getY() + 1.0,
                    worker.getZ(),
                    20, 0.5, 0.5, 0.5, 0.1
                );
            }
        }

        private net.minecraft.server.network.ServerPlayerEntity getOwnerPlayer(WorkerNPC npcWorker) {
            net.minecraft.server.MinecraftServer server = this.worker.getServer();
            if (server == null) return null;
            return server.getPlayerManager().getPlayer(npcWorker.getFollowerOf());
        }

        @Override
        public void stop() {
            owner = null;
            worker.getNavigation().stop();
        }
    }
}
