package com.chaosstream.npc;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.economy.WorkplaceManager;
import com.chaosstream.npc.stats.StatApplicationManager;
import com.chaosstream.npc.stats.XPManager;
import com.chaosstream.npc.TargetingUtils;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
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
import java.util.UUID;

/**
 * Custom AI Goals für Worker-NPCs
 * Tag-AI: Arbeiten (Workplace-Navigation, Ressourcen sammeln, Core reparieren)
 * Nacht-AI: Kämpfen (Mobs angreifen, Core verteidigen)
 */
public class NPCGoals {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-npc-goals");

    /**
     * Death-Detection Helper: Prüft ob Villager tot ist und markiert Worker als DEAD
     * @return true wenn tot (Goal sollte stoppen), false wenn lebt
     */
    private static boolean checkAndHandleDeath(VillagerEntity villager) {
        if (!villager.isAlive() || villager.isRemoved()) {
            // Finde Worker-NPC
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());
            if (worker != null) {
                npcManager.markWorkerDead(worker.getUuid());
            }
            return true;  // ⚠️ Villager ist tot → Goal stoppen
        }
        return false;  // ✅ Villager lebt → Goal weiterlaufen
    }

    // ==================== TAG-GOALS (ARBEITEN) ====================

    /**
     * SAMMLER-GOAL: Gehe zu Workplace und simuliere Sammeln
     * Für: Stone/Iron/Gold Miner, Farmer
     */
    public static class MoveToWorkplaceGoal extends Goal {
        private final VillagerEntity villager;
        private final NPCClass npcClass;
        private BlockPos workplacePos;
        private int workTimer = 0;
        private static final int WORK_DURATION = 100; // 5 Sekunden
        private static final double MOVEMENT_SPEED = 0.6;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL; // Start bei UPDATE_INTERVAL!
        private static final int UPDATE_INTERVAL = 20; // Tag-AI kann langsamer sein (1 Sekunde)

        public MoveToWorkplaceGoal(VillagerEntity villager, NPCClass npcClass) {
            this.villager = villager;
            this.npcClass = npcClass;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            // Nur für Sammler-Klassen
            if (!isSammlerClass(npcClass)) return false;

            // Hole Workplace-Position
            WorkplaceManager wpManager = WorkplaceManager.getInstance();
            workplacePos = wpManager.getWorkplace(npcClass);

            // Kein Workplace gesetzt
            if (workplacePos == null) {
                return false;
            }

            // Bereits am Workplace? Dann arbeite!
            if (villager.getBlockPos().isWithinDistance(workplacePos, 3.0)) {
                return true; // Starte "Work"-Phase
            }

            return true; // Muss zum Workplace laufen
        }

        @Override
        public boolean shouldContinue() {
            return workplacePos != null && workTimer < WORK_DURATION;
        }

        @Override
        public void start() {
            workTimer = 0;
            if (workplacePos != null && !villager.getBlockPos().isWithinDistance(workplacePos, 3.0)) {
                villager.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), MOVEMENT_SPEED);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (checkAndHandleDeath(villager)) return;

            if (workplacePos == null) return;

            // Bereits am Workplace? Arbeite!
            if (villager.getBlockPos().isWithinDistance(workplacePos, 3.0)) {
                villager.getNavigation().stop();
                workTimer++;

                // Simuliere Arbeit mit Partikel (alle 20 Ticks = 1 Sekunde)
                if (workTimer % 20 == 0 && villager.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
                        villager.getX(), villager.getY() + 1.0, villager.getZ(),
                        5, 0.3, 0.3, 0.3, 0.05);
                }

                // Arbeit beendet
                if (workTimer >= WORK_DURATION) {
                    workTimer = 0; // Reset für nächsten Zyklus
                }
            } else {
                // PERFORMANCE: Noch nicht am Workplace, nur neu-pathen wenn Navigation idle ist
                if (villager.getNavigation().isIdle()) {
                    villager.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), MOVEMENT_SPEED);
                }
                // Ansonsten läuft Navigation noch - nicht neu-pathen!
            }
        }

        @Override
        public void stop() {
            villager.getNavigation().stop();
            workTimer = 0;
        }

        private boolean isSammlerClass(NPCClass npcClass) {
            return npcClass == NPCClass.STONE_MINER || npcClass == NPCClass.IRON_MINER ||
                   npcClass == NPCClass.GOLD_MINER || npcClass == NPCClass.FARMER;
        }
    }

    /**
     * VERARBEITER-GOAL: Bleibe bei Workplace und simuliere Verarbeitung
     * Für: Cook, Blacksmith, Alchemist
     */
    public static class WorkAtWorkplaceGoal extends Goal {
        private final VillagerEntity villager;
        private final NPCClass npcClass;
        private BlockPos workplacePos;
        private int idleTimer = 0;
        private static final int IDLE_DURATION = 60; // 3 Sekunden

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        public WorkAtWorkplaceGoal(VillagerEntity villager, NPCClass npcClass) {
            this.villager = villager;
            this.npcClass = npcClass;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            // Nur für Verarbeiter-Klassen
            if (!isVerarbeiterClass(npcClass)) return false;

            // Hole Workplace-Position
            WorkplaceManager wpManager = WorkplaceManager.getInstance();
            workplacePos = wpManager.getWorkplace(npcClass);

            return workplacePos != null;
        }

        @Override
        public boolean shouldContinue() {
            return workplacePos != null;
        }

        @Override
        public void start() {
            idleTimer = 0;
            if (workplacePos != null) {
                villager.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), 0.5);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (checkAndHandleDeath(villager)) return;

            if (workplacePos == null) return;

            // Am Workplace? Bleibe stehen und idle
            if (villager.getBlockPos().isWithinDistance(workplacePos, 2.0)) {
                villager.getNavigation().stop();
                idleTimer++;

                // Simuliere Verarbeitung mit Partikel (alle 30 Ticks)
                if (idleTimer % 30 == 0 && villager.getWorld() instanceof ServerWorld serverWorld) {
                    // Cook: Rauch, Blacksmith: Funken, Alchemist: Enchant
                    var particleType = switch (npcClass) {
                        case COOK -> ParticleTypes.SMOKE;
                        case BLACKSMITH -> ParticleTypes.LAVA;
                        case ALCHEMIST -> ParticleTypes.ENCHANT;
                        default -> ParticleTypes.HAPPY_VILLAGER;
                    };

                    serverWorld.spawnParticles(particleType,
                        villager.getX(), villager.getY() + 1.0, villager.getZ(),
                        3, 0.2, 0.2, 0.2, 0.02);
                }

                if (idleTimer >= IDLE_DURATION) {
                    idleTimer = 0; // Reset
                }
            } else {
                // Noch nicht am Workplace
                if (villager.getNavigation().isIdle()) {
                    villager.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), 0.5);
                }
            }
        }

        @Override
        public void stop() {
            villager.getNavigation().stop();
            idleTimer = 0;
        }

        private boolean isVerarbeiterClass(NPCClass npcClass) {
            return npcClass == NPCClass.COOK || npcClass == NPCClass.BLACKSMITH ||
                   npcClass == NPCClass.ALCHEMIST;
        }
    }

    /**
     * HEALER-GOAL: Heile verletzte Spieler und NPCs in der Nähe
     * Für: Healer
     */
    public static class HealNearbyGoal extends Goal {
        private final VillagerEntity villager;
        private LivingEntity healTarget;
        private int healCooldown = 0;
        private static final int HEAL_INTERVAL = 100; // 5 Sekunden
        private static final double HEAL_RANGE = 10.0;
        private static final float HEAL_AMOUNT = 2.0f; // 1 Herz

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        public HealNearbyGoal(VillagerEntity villager) {
            this.villager = villager;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            if (healCooldown > 0) {
                healCooldown--;
                return false;
            }

            // Suche verletzten Spieler oder NPC
            healTarget = findHealTarget();
            return healTarget != null;
        }

        @Override
        public boolean shouldContinue() {
            return healTarget != null && healTarget.isAlive() && healTarget.getHealth() < healTarget.getMaxHealth();
        }

        @Override
        public void start() {
            if (healTarget != null) {
                villager.getLookControl().lookAt(healTarget, 30.0f, 30.0f);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (checkAndHandleDeath(villager)) return;

            if (healTarget == null || !healTarget.isAlive()) {
                stop();
                return;
            }

            // Schaue Ziel an
            villager.getLookControl().lookAt(healTarget, 30.0f, 30.0f);

            // In Reichweite? Heile!
            if (villager.squaredDistanceTo(healTarget) <= HEAL_RANGE * HEAL_RANGE) {
                // Hole Worker für Stat-Modifikationen
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());

                float finalHeal = HEAL_AMOUNT;

                // Wende Stat-Modifikationen an
                if (worker != null) {
                    finalHeal = StatApplicationManager.getInstance().modifyHealing(HEAL_AMOUNT, worker.getStats());

                    // Kritische Heilung (Stat-basiert - doppelte Heilung)
                    if (StatApplicationManager.getInstance().rollCritical(worker.getStats(), villager.getRandom())) {
                        finalHeal *= 2.0f;
                        LOGGER.debug("Critical Heal! ({})", finalHeal);
                    }
                }

                healTarget.heal(finalHeal);

                // XP-Award für Heilung (erhöht für exponentielle Skalierung)
                XPManager.getInstance().awardXP(villager.getUuid(), 10, "healing");

                // Effekte
                if (villager.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.HEART,
                        healTarget.getX(), healTarget.getY() + 1.0, healTarget.getZ(),
                        10, 0.5, 0.5, 0.5, 0.1);

                    serverWorld.playSound(null, healTarget.getBlockPos(),
                        SoundEvents.ENTITY_PLAYER_LEVELUP, net.minecraft.sound.SoundCategory.NEUTRAL,
                        0.3f, 1.5f);
                }

                healCooldown = HEAL_INTERVAL;
                healTarget = null; // Target wurde geheilt
            } else {
                // Bewege dich zum Ziel
                villager.getNavigation().startMovingTo(healTarget, 0.6);
            }
        }

        @Override
        public void stop() {
            healTarget = null;
            villager.getNavigation().stop();
        }

        private LivingEntity findHealTarget() {
            Box searchBox = villager.getBoundingBox().expand(HEAL_RANGE);
            List<LivingEntity> entities = villager.getWorld().getEntitiesByClass(
                LivingEntity.class, searchBox,
                entity -> (entity instanceof PlayerEntity || entity instanceof VillagerEntity) &&
                          entity.isAlive() &&
                          entity.getHealth() < entity.getMaxHealth()
            );

            // Priorisiere Spieler > NPCs
            return entities.stream()
                .sorted(Comparator.comparingInt(e -> e instanceof PlayerEntity ? 0 : 1))
                .findFirst()
                .orElse(null);
        }
    }

    /**
     * BUILDER-GOAL: Repariere Village Core wenn beschädigt
     * Für: Builder
     */
    public static class RepairCoreGoal extends Goal {
        private final VillagerEntity villager;
        private int repairCooldown = 0;
        private static final int REPAIR_INTERVAL = 200; // 10 Sekunden
        private static final int REPAIR_AMOUNT = 1;
        private static final double CORE_RANGE = 8.0;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        public RepairCoreGoal(VillagerEntity villager) {
            this.villager = villager;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            if (repairCooldown > 0) {
                repairCooldown--;
                return false;
            }

            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) return false;

            int currentHP = villageManager.getCoreHP();
            int maxHP = villageManager.getMaxCoreHP();

            return currentHP < maxHP;
        }

        @Override
        public boolean shouldContinue() {
            VillageManager villageManager = ChaosMod.getVillageManager();
            return villageManager.hasVillageCore() &&
                   villageManager.getCoreHP() < villageManager.getMaxCoreHP();
        }

        @Override
        public void start() {
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (villageManager.hasVillageCore()) {
                BlockPos corePos = villageManager.getVillageCorePos();
                villager.getNavigation().startMovingTo(corePos.getX(), corePos.getY(), corePos.getZ(), 0.6);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (checkAndHandleDeath(villager)) return;

            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) {
                stop();
                return;
            }

            BlockPos corePos = villageManager.getVillageCorePos();

            // In Reichweite? Repariere!
            if (villager.getBlockPos().isWithinDistance(corePos, CORE_RANGE)) {
                villager.getNavigation().stop();

                // Hole Worker für Stat-Modifikationen
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());

                int finalRepair = REPAIR_AMOUNT;

                // Wende Stat-Modifikationen an
                if (worker != null) {
                    finalRepair = (int) StatApplicationManager.getInstance().modifyRepair(REPAIR_AMOUNT, worker.getStats());

                    // Kritische Reparatur (Stat-basiert - doppelte Reparatur)
                    if (StatApplicationManager.getInstance().rollCritical(worker.getStats(), villager.getRandom())) {
                        finalRepair *= 2;
                        LOGGER.debug("Critical Repair! ({})", finalRepair);
                    }
                }

                // Repariere Core (mit Builder's UUID)
                villageManager.repairCore(finalRepair, villager.getUuid());

                // XP-Award für Reparatur (erhöht für exponentielle Skalierung)
                XPManager.getInstance().awardXP(villager.getUuid(), 10, "repair");

                // Effekte
                if (villager.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.END_ROD,
                        corePos.getX() + 0.5, corePos.getY() + 1.0, corePos.getZ() + 0.5,
                        15, 0.5, 0.5, 0.5, 0.05);

                    serverWorld.playSound(null, corePos,
                        SoundEvents.BLOCK_ANVIL_USE, net.minecraft.sound.SoundCategory.BLOCKS,
                        0.5f, 1.2f);
                }

                repairCooldown = REPAIR_INTERVAL;
                LOGGER.debug("Builder repariert Village Core (+{} HP)", REPAIR_AMOUNT);
            } else {
                // Bewege dich zum Core
                if (villager.getNavigation().isIdle()) {
                    villager.getNavigation().startMovingTo(corePos.getX(), corePos.getY(), corePos.getZ(), 0.6);
                }
            }
        }

        @Override
        public void stop() {
            villager.getNavigation().stop();
        }
    }

    // ==================== NACHT-GOALS (KÄMPFEN) ====================

    /**
     * KAMPF-GOAL: Greife feindliche Mobs an (alle Klassen in der Nacht)
     */
    public static class AttackHostileMobsGoal extends Goal {
        private final VillagerEntity villager;
        private final NPCClass npcClass;
        private HostileEntity target;
        private int attackCooldown = 0;
        private static final int ATTACK_INTERVAL = 20; // 1 Sekunde
        private static final double ATTACK_RANGE = 3.0; // Melee-Range
        private static final double DETECTION_RANGE = 20.0;

        // PERFORMANCE: Update-Intervall für canStart() Check
        private int updateTicks = UPDATE_INTERVAL; // WICHTIG: Start bei UPDATE_INTERVAL, nicht 0!
        private static final int UPDATE_INTERVAL = 10; // Nur alle 10 Ticks (0.5 Sek) checken

        public AttackHostileMobsGoal(VillagerEntity villager, NPCClass npcClass) {
            this.villager = villager;
            this.npcClass = npcClass;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.TARGET));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken (statt jedes Tick!)
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0; // Reset für nächsten Zyklus

            // Cooldown check (aber nicht dekrementieren hier!)
            if (attackCooldown > 0) {
                return false;
            }

            // Suche nächstes feindliches Mob
            target = findNearestHostileMob();

            // DEBUG: Warum startet Goal nicht?
            if (target == null) {
                LOGGER.debug("[AttackGoal] NPC {} - Kein Mob gefunden in {} Blöcken Range",
                    villager.getCustomName() != null ? villager.getCustomName().getString() : "Unknown",
                    DETECTION_RANGE);
            } else {
                LOGGER.info("[AttackGoal] NPC {} - Mob gefunden: {} (Distance: {:.1f} Blöcke)",
                    villager.getCustomName() != null ? villager.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString(),
                    Math.sqrt(villager.squaredDistanceTo(target)));
            }

            return target != null && target.isAlive();
        }

        @Override
        public boolean shouldContinue() {
            // Bestehende Checks
            if (target == null || !target.isAlive()) {
                return false;
            }

            if (villager.squaredDistanceTo(target) > DETECTION_RANGE * DETECTION_RANGE) {
                return false;
            }

            // NEU: Follower-Check - kehre zurück wenn Owner zu weit weg
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());
            if (worker != null && worker.isFollowing()) {
                net.minecraft.server.network.ServerPlayerEntity owner = getOwnerPlayer(worker);
                if (owner != null) {
                    double ownerDistance = villager.squaredDistanceTo(owner);
                    // Wenn Owner >30 Blöcke weg → breche Kampf ab
                    if (ownerDistance > 30 * 30) {
                        LOGGER.info("[AttackGoal] Owner zu weit weg ({:.1f} Blöcke) - breche Kampf ab",
                            Math.sqrt(ownerDistance));
                        return false;
                    }
                }
            }

            return true;
        }

        /**
         * Hole Owner-Spieler für Follower
         */
        private net.minecraft.server.network.ServerPlayerEntity getOwnerPlayer(WorkerNPC worker) {
            net.minecraft.server.MinecraftServer server = villager.getServer();
            if (server == null) return null;
            return server.getPlayerManager().getPlayer(worker.getFollowerOf());
        }

        @Override
        public void start() {
            if (target != null) {
                villager.getLookControl().lookAt(target, 30.0f, 30.0f);
                LOGGER.info("[AttackGoal] NPC {} - Startet Angriff auf {}",
                    villager.getCustomName() != null ? villager.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString());
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (checkAndHandleDeath(villager)) return;

            if (target == null || !target.isAlive()) {
                stop();
                return;
            }

            // Schaue Ziel an
            villager.getLookControl().lookAt(target, 30.0f, 30.0f);

            double distanceToTarget = villager.squaredDistanceTo(target);

            // In Angriffsreichweite?
            if (distanceToTarget <= ATTACK_RANGE * ATTACK_RANGE) {
                villager.getNavigation().stop();

                // Greife an!
                if (attackCooldown == 0) {
                    // Hole Worker für Stat-Modifikationen
                    NPCManager npcManager = NPCManager.getInstance();
                    WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());

                    float baseDamage = getDamageForClass(npcClass);
                    float finalDamage = baseDamage;

                    // Wende Stat-Modifikationen an
                    if (worker != null) {
                        finalDamage = StatApplicationManager.getInstance().modifyDamage(baseDamage, worker.getStats());

                        // Kritischer Treffer (Stat-basiert)
                        if (StatApplicationManager.getInstance().rollCritical(worker.getStats(), villager.getRandom())) {
                            finalDamage *= 2.0f; // Doppelschaden bei Crit

                            // Crit-Partikel
                            if (villager.getWorld() instanceof ServerWorld serverWorld) {
                                serverWorld.spawnParticles(ParticleTypes.CRIT,
                                    target.getX(), target.getY() + target.getHeight() / 2, target.getZ(),
                                    20, 0.3, 0.3, 0.3, 0.1);
                            }
                        }
                    }

                    target.damage(villager.getDamageSources().mobAttack(villager), finalDamage);

                    LOGGER.debug("[AttackGoal] NPC {} greift {} an! Damage: {} (Base: {})",
                        villager.getCustomName() != null ? villager.getCustomName().getString() : "Unknown",
                        target.getType().getName().getString(),
                        finalDamage, baseDamage);

                    // Tracke Damage (für WorkerNPC Stats)
                    if (worker != null) {
                        worker.addDamage((int) finalDamage);
                        if (!target.isAlive()) {
                            worker.addKill();
                            // XP-Award für Kill (erhöht für exponentielle Skalierung)
                            XPManager.getInstance().awardXP(villager.getUuid(), 20, "kill");
                        }
                    }

                    attackCooldown = ATTACK_INTERVAL;

                    // Sound
                    if (villager.getWorld() instanceof ServerWorld serverWorld) {
                        serverWorld.playSound(null, villager.getBlockPos(),
                            SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, net.minecraft.sound.SoundCategory.HOSTILE,
                            0.7f, 1.0f);
                    }
                }
            } else {
                // PERFORMANCE: Verfolge Ziel - nur neu-pathen wenn nötig
                if (villager.getNavigation().isIdle() || !villager.getNavigation().isFollowingPath()) {
                    villager.getNavigation().startMovingTo(target, 1.0);
                }
            }

            // Cooldown reduzieren
            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            target = null;
            villager.getNavigation().stop();
        }

        private HostileEntity findNearestHostileMob() {
            Box searchBox = villager.getBoundingBox().expand(DETECTION_RANGE);
            List<HostileEntity> mobs = villager.getWorld().getEntitiesByClass(
                HostileEntity.class, searchBox,
                entity -> entity.isAlive() && TargetingUtils.isTargetWithinVerticalRange(villager, entity, 5.0)
            );

            return mobs.stream()
                .min(Comparator.comparingDouble(villager::squaredDistanceTo))
                .orElse(null);
        }

        private float getDamageForClass(NPCClass npcClass) {
            // Sammler: Moderate Damage (Werkzeuge)
            // Verarbeiter: Geringe Damage (keine Kampf-Erfahrung)
            // Supporter: Sehr geringe Damage (Support-Fokus)
            return switch (npcClass) {
                case STONE_MINER, IRON_MINER, GOLD_MINER, FARMER, MUSHROOM_COLLECTOR, WOOD_COLLECTOR -> 4.0f; // Moderate
                case COOK, BLACKSMITH, BLASTER, ALCHEMIST -> 3.0f; // Gering
                case HEALER, BUILDER -> 2.0f; // Sehr gering
            };
        }
    }

    /**
     * CORE-VERTEIDIGUNG-GOAL: Priorisiere Mobs in der Nähe des Village Core
     */
    public static class DefendCoreGoal extends Goal {
        private final VillagerEntity villager;
        private HostileEntity target;
        private static final double CORE_DEFEND_RADIUS = 30.0;
        private static final double ATTACK_RANGE = 3.0;
        private int attackCooldown = 0;
        private static final int ATTACK_INTERVAL = 20;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 10;

        public DefendCoreGoal(VillagerEntity villager) {
            this.villager = villager;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.TARGET));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) return false;

            // Suche Mobs in Core-Nähe
            target = findMobNearCore(villageManager.getVillageCorePos());

            // DEBUG
            if (target != null) {
                LOGGER.info("[DefendCoreGoal] NPC {} - CORE BEDROHT! Mob {} in {:.1f} Blöcken vom Core",
                    villager.getCustomName() != null ? villager.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString(),
                    Math.sqrt(target.getBlockPos().getSquaredDistance(villageManager.getVillageCorePos())));
            }

            return target != null && target.isAlive();
        }

        @Override
        public boolean shouldContinue() {
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) return false;

            BlockPos corePos = villageManager.getVillageCorePos();
            return target != null && target.isAlive() &&
                   target.getBlockPos().isWithinDistance(corePos, CORE_DEFEND_RADIUS);
        }

        @Override
        public void start() {
            if (target != null) {
                villager.getNavigation().startMovingTo(target, 1.2); // Schneller zu Core-Bedrohungen
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (checkAndHandleDeath(villager)) return;

            if (target == null || !target.isAlive()) {
                stop();
                return;
            }

            villager.getLookControl().lookAt(target, 30.0f, 30.0f);

            // In Angriffsreichweite?
            if (villager.squaredDistanceTo(target) <= ATTACK_RANGE * ATTACK_RANGE) {
                villager.getNavigation().stop();

                if (attackCooldown == 0) {
                    target.damage(villager.getDamageSources().mobAttack(villager), 5.0f); // Höherer Damage für Core-Verteidigung

                    // Tracke Stats
                    NPCManager npcManager = NPCManager.getInstance();
                    WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());
                    if (worker != null) {
                        worker.addDamage(5);
                        if (!target.isAlive()) {
                            worker.addKill();
                            // XP-Award für Kill (erhöht für exponentielle Skalierung)
                            XPManager.getInstance().awardXP(villager.getUuid(), 20, "kill");
                        }
                    }

                    attackCooldown = ATTACK_INTERVAL;
                }
            } else {
                // PERFORMANCE: Nur neu-pathen wenn nötig
                if (villager.getNavigation().isIdle() || !villager.getNavigation().isFollowingPath()) {
                    villager.getNavigation().startMovingTo(target, 1.2);
                }
            }

            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            target = null;
            villager.getNavigation().stop();
        }

        private HostileEntity findMobNearCore(BlockPos corePos) {
            Box searchBox = new Box(corePos).expand(CORE_DEFEND_RADIUS);
            List<HostileEntity> mobs = villager.getWorld().getEntitiesByClass(
                HostileEntity.class, searchBox,
                entity -> entity.isAlive()
            );

            // Priorisiere Mobs die näher am Core sind
            return mobs.stream()
                .min(Comparator.comparingDouble(mob -> mob.getBlockPos().getSquaredDistance(corePos)))
                .orElse(null);
        }
    }

    // ==================== WORKPLACE-BINDING GOALS (KRITISCH!) ====================

    /**
     * STAY-AT-WORKPLACE-GOAL: Hält NPC am Arbeitsplatz (Priorität 0 - höchste!)
     * Läuft zurück wenn >3 Blöcke entfernt
     * Verhindert dass Vanilla-AI NPC wegdriftet
     */
    public static class StayAtWorkplaceGoal extends Goal {
        private final VillagerEntity villager;
        private final BlockPos workplace;
        private static final double MAX_DISTANCE = 3.0;

        public StayAtWorkplaceGoal(VillagerEntity villager, BlockPos workplace) {
            this.villager = villager;
            this.workplace = workplace;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            // Nur wenn zu weit vom Arbeitsplatz entfernt
            return villager.getBlockPos().getSquaredDistance(workplace) > MAX_DISTANCE * MAX_DISTANCE;
        }

        @Override
        public boolean shouldContinue() {
            return canStart();
        }

        @Override
        public void start() {
            // Navigiere zurück zum Arbeitsplatz
            villager.getNavigation().startMovingTo(
                workplace.getX() + 0.5,
                workplace.getY(),
                workplace.getZ() + 0.5,
                1.0
            );
        }

        @Override
        public void tick() {
            // Death-Check
            if (checkAndHandleDeath(villager)) return;

            // Prüfe ob noch zu weit weg
            if (villager.getBlockPos().getSquaredDistance(workplace) > MAX_DISTANCE * MAX_DISTANCE) {
                // Noch zu weit - navigiere weiter
                if (villager.getNavigation().isIdle()) {
                    villager.getNavigation().startMovingTo(
                        workplace.getX() + 0.5,
                        workplace.getY(),
                        workplace.getZ() + 0.5,
                        1.0
                    );
                }
            }
        }

        @Override
        public void stop() {
            villager.getNavigation().stop();
        }
    }

    /**
     * WANDER-NEAR-WORKPLACE-GOAL: Lässt NPC in kleinem Radius wandern (Idle-Animation)
     * Priorität 3 (niedrig) - nur wenn kein anderes Goal aktiv
     * Verhindert dass NPC idle rumsteht
     */
    public static class WanderNearWorkplaceGoal extends Goal {
        private final VillagerEntity villager;
        private final BlockPos workplace;
        private static final int WANDER_RADIUS = 2;
        private static final int WANDER_INTERVAL = 200; // 10 Sekunden
        private int tickCounter = 0;

        public WanderNearWorkplaceGoal(VillagerEntity villager, BlockPos workplace) {
            this.villager = villager;
            this.workplace = workplace;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            tickCounter++;
            if (tickCounter < WANDER_INTERVAL) return false;
            tickCounter = 0;

            // Nur wandern wenn nah am Arbeitsplatz
            return villager.getBlockPos().getSquaredDistance(workplace)
                <= WANDER_RADIUS * WANDER_RADIUS;
        }

        @Override
        public boolean shouldContinue() {
            return !villager.getNavigation().isIdle();
        }

        @Override
        public void start() {
            // Zufällige Position in WANDER_RADIUS
            net.minecraft.util.math.random.Random random = villager.getRandom();
            BlockPos target = workplace.add(
                random.nextInt(WANDER_RADIUS * 2 + 1) - WANDER_RADIUS,
                0,
                random.nextInt(WANDER_RADIUS * 2 + 1) - WANDER_RADIUS
            );

            villager.getNavigation().startMovingTo(
                target.getX() + 0.5,
                target.getY(),
                target.getZ() + 0.5,
                0.6 // Langsame Geschwindigkeit (casual wandering)
            );
        }

        @Override
        public void tick() {
            // Death-Check
            if (checkAndHandleDeath(villager)) return;
        }

        @Override
        public void stop() {
            villager.getNavigation().stop();
        }
    }

    // ==================== PASSIVE REGEN GOAL ====================

    /**
     * PASSIVE-REGEN-GOAL: Regeneriert HP basierend auf REGEN-Stat
     * Formel: 0.1 HP pro 5 Sekunden pro REGEN-Punkt
     */
    public static class PassiveRegenGoal extends Goal {
        private final VillagerEntity villager;
        private int regenTicks = 0;
        private static final int REGEN_INTERVAL = 100; // 5 Sekunden (100 Ticks)

        public PassiveRegenGoal(VillagerEntity villager) {
            this.villager = villager;
            this.setControls(EnumSet.noneOf(Control.class)); // Kein Movement-Control
        }

        @Override
        public boolean canStart() {
            // Immer aktiv (passive Regeneration)
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return villager.isAlive();
        }

        @Override
        public void tick() {
            // Death-Check
            if (checkAndHandleDeath(villager)) return;

            regenTicks++;

            // Alle 5 Sekunden (100 Ticks)
            if (regenTicks >= REGEN_INTERVAL) {
                regenTicks = 0;

                // Hole Worker-NPC für REGEN-Stat
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());
                if (worker == null) return;

                // Berechne Regen-Amount
                float regenAmount = 0.1f; // Basis-Regen

                // Hole HP_REGEN-Stat (+0.1 HP/5 Sek pro Punkt)
                int regenStat = worker.getStats().getStat(com.chaosstream.npc.stats.NPCStat.HP_REGEN);
                regenAmount += regenStat * 0.1f;

                // FOLLOWER-BONUS: +2 HP/5sec (User-Vorgabe)
                if (worker.isFollowing()) {
                    regenAmount += 2.0f;
                }

                // Keine Regeneration wenn regenAmount <= 0
                if (regenAmount <= 0) return;

                // Nur heilen wenn nicht voll
                float currentHealth = villager.getHealth();
                float maxHealth = villager.getMaxHealth();
                if (currentHealth < maxHealth) {
                    float newHealth = Math.min(currentHealth + regenAmount, maxHealth);
                    villager.setHealth(newHealth);

                    // Partikel-Effekt (nur alle 10 Sekunden zur Performance)
                    if (regenTicks % (REGEN_INTERVAL * 2) == 0 && villager.getWorld() instanceof ServerWorld serverWorld) {
                        serverWorld.spawnParticles(
                            ParticleTypes.HEART,
                            villager.getX(),
                            villager.getY() + 1.5,
                            villager.getZ(),
                            1, 0.2, 0.2, 0.2, 0.0
                        );
                    }
                }
            }
        }
    }

    // ==================== FOLLOWER-GOALS ====================

    /**
     * FOLLOWER-GOAL: Folge dem Owner-Spieler
     * Priorität 2 (niedrig als AttackHostileMobsGoal)
     */
    public static class FollowPlayerGoal extends Goal {
        private final VillagerEntity villager;
        private net.minecraft.server.network.ServerPlayerEntity owner;

        private static final double FOLLOW_DISTANCE = 4.0;    // Ideal-Distanz zum Spieler
        private static final double MIN_DISTANCE = 2.0;       // Zu nah → stoppe
        private static final double MAX_DISTANCE = 12.0;      // Zu weit → sprint
        private static final double TELEPORT_DISTANCE = 30.0; // Teleport wenn zu weit

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 5; // Alle 5 Ticks (0.25 Sekunden)

        public FollowPlayerGoal(VillagerEntity villager) {
            this.villager = villager;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Throttle
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            // Ist dieser NPC ein Follower?
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC worker = npcManager.getWorkerByEntityUUID(villager.getUuid());
            if (worker == null || !worker.isFollowing()) {
                return false;
            }

            // Hole Owner
            owner = getOwnerPlayer(worker);
            if (owner == null || !owner.isAlive()) {
                return false;
            }

            // Check Distanz
            double distance = villager.squaredDistanceTo(owner);
            return distance > MIN_DISTANCE * MIN_DISTANCE;
        }

        @Override
        public boolean shouldContinue() {
            if (owner == null || !owner.isAlive()) {
                return false;
            }

            double distance = villager.squaredDistanceTo(owner);
            return distance > MIN_DISTANCE * MIN_DISTANCE && distance < MAX_DISTANCE * MAX_DISTANCE * 4;
        }

        @Override
        public void tick() {
            if (checkAndHandleDeath(villager)) return;
            if (owner == null) return;

            double distance = Math.sqrt(villager.squaredDistanceTo(owner));

            // Zu weit? Teleport!
            if (distance > TELEPORT_DISTANCE) {
                teleportToOwner();
                return;
            }

            // Zu nah? Stoppe
            if (distance < MIN_DISTANCE) {
                villager.getNavigation().stop();
                return;
            }

            // Folge Owner
            double speed = distance > MAX_DISTANCE ? 1.2 : 0.8; // Sprint wenn weit weg

            if (villager.getNavigation().isIdle()) {
                villager.getNavigation().startMovingTo(owner, speed);
            }
        }

        private void teleportToOwner() {
            BlockPos targetPos = owner.getBlockPos();
            villager.teleport(
                owner.getServerWorld(),
                targetPos.getX() + 0.5,
                targetPos.getY(),
                targetPos.getZ() + 0.5,
                java.util.Set.of(),
                villager.getYaw(),
                villager.getPitch()
            );

            // Partikel
            if (villager.getWorld() instanceof ServerWorld serverWorld) {
                serverWorld.spawnParticles(
                    ParticleTypes.PORTAL,
                    villager.getX(),
                    villager.getY() + 1.0,
                    villager.getZ(),
                    20, 0.5, 0.5, 0.5, 0.1
                );
            }

            LOGGER.debug("Follower {} teleportiert zu Owner", villager.getCustomName());
        }

        private net.minecraft.server.network.ServerPlayerEntity getOwnerPlayer(WorkerNPC worker) {
            net.minecraft.server.MinecraftServer server = villager.getServer();
            if (server == null) return null;
            return server.getPlayerManager().getPlayer(worker.getFollowerOf());
        }

        @Override
        public void stop() {
            owner = null;
            villager.getNavigation().stop();
        }
    }
}
