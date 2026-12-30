package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.WallBlueprintManager;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.WorkplaceManager;
import com.chaosstream.npc.HostileCache;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.StatApplicationManager;
import com.chaosstream.npc.stats.XPManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.HostileEntity;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

/**
 * Arbeits-Goals für Worker-NPCs (Tag-Verhalten)
 * Enthält Goals für Sammeln, Verarbeiten, Heilen, Reparieren und Workplace-Binding
 */
public class WorkGoals {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-work-goals");

    /**
     * SAMMLER-GOAL: Gehe zu Workplace und simuliere Sammeln
     * Für: Stone/Iron/Gold Miner, Farmer
     */
    public static class MoveToWorkplaceGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final NPCClass npcClass;
        private BlockPos workplacePos;
        private int workTimer = 0;
        private static final int WORK_DURATION = 100; // 5 Sekunden
        private static final double MOVEMENT_SPEED = 0.5; // Reduziert von 0.6

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL; // Start bei UPDATE_INTERVAL!
        private static final int UPDATE_INTERVAL = 20; // Tag-AI kann langsamer sein (1 Sekunde)

        public MoveToWorkplaceGoal(CustomWorkerEntity worker, NPCClass npcClass) {
            this.worker = worker;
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
            if (worker.getBlockPos().isWithinDistance(workplacePos, 3.0)) {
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
            if (workplacePos != null && !worker.getBlockPos().isWithinDistance(workplacePos, 3.0)) {
                worker.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), MOVEMENT_SPEED);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            if (workplacePos == null) return;

            // Bereits am Workplace? Arbeite!
            if (worker.getBlockPos().isWithinDistance(workplacePos, 3.0)) {
                worker.getNavigation().stop();
                workTimer++;

                // Simuliere Arbeit mit Partikel (alle 20 Ticks = 1 Sekunde)
                if (workTimer % 20 == 0 && worker.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
                        worker.getX(), worker.getY() + 1.0, worker.getZ(),
                        5, 0.3, 0.3, 0.3, 0.05);
                }

                // Arbeit beendet
                if (workTimer >= WORK_DURATION) {
                    workTimer = 0; // Reset für nächsten Zyklus
                }
            } else {
                // PERFORMANCE: Noch nicht am Workplace, nur neu-pathen wenn Navigation idle ist
                if (worker.getNavigation().isIdle()) {
                    worker.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), MOVEMENT_SPEED);
                }
                // Ansonsten läuft Navigation noch - nicht neu-pathen!
            }
        }

        @Override
        public void stop() {
            worker.getNavigation().stop();
            workTimer = 0;
        }

        private boolean isSammlerClass(NPCClass npcClass) {
            return npcClass.isCollector();
        }
    }

    /**
     * VERARBEITER-GOAL: Bleibe bei Workplace und simuliere Verarbeitung
     * Für: Cook, Blacksmith, Alchemist
     */
    public static class WorkAtWorkplaceGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final NPCClass npcClass;
        private BlockPos workplacePos;
        private int idleTimer = 0;
        private static final int IDLE_DURATION = 60; // 3 Sekunden

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        public WorkAtWorkplaceGoal(CustomWorkerEntity worker, NPCClass npcClass) {
            this.worker = worker;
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
                worker.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), 0.5);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            if (workplacePos == null) return;

            // Am Workplace? Bleibe stehen und idle
            if (worker.getBlockPos().isWithinDistance(workplacePos, 2.0)) {
                worker.getNavigation().stop();
                idleTimer++;

                // Simuliere Verarbeitung mit Partikel (alle 30 Ticks)
                if (idleTimer % 30 == 0 && worker.getWorld() instanceof ServerWorld serverWorld) {
                    // Cook: Rauch, Blacksmith: Funken, Alchemist: Enchant
                    var particleType = npcClass == NPCClass.SMITH ? ParticleTypes.LAVA : ParticleTypes.SMOKE;

                    serverWorld.spawnParticles(particleType,
                        worker.getX(), worker.getY() + 1.0, worker.getZ(),
                        3, 0.2, 0.2, 0.2, 0.02);
                }

                if (idleTimer >= IDLE_DURATION) {
                    idleTimer = 0; // Reset
                }
            } else {
                // Noch nicht am Workplace
                if (worker.getNavigation().isIdle()) {
                    worker.getNavigation().startMovingTo(workplacePos.getX(), workplacePos.getY(), workplacePos.getZ(), 0.5);
                }
            }
        }

        @Override
        public void stop() {
            worker.getNavigation().stop();
            idleTimer = 0;
        }

        private boolean isVerarbeiterClass(NPCClass npcClass) {
            return npcClass.getRole() == NPCClass.Role.CRAFTER;
        }
    }

    /**
     * HEALER-GOAL: Heile verletzte Spieler und NPCs in der Nähe
     * Für: Healer
     */
    public static class HealNearbyGoal extends Goal {
        private final CustomWorkerEntity worker;
        private LivingEntity healTarget;
        private int healCooldown = 0;
        private static final int HEAL_INTERVAL = 100; // 5 Sekunden
        private static final double HEAL_RANGE = 10.0;
        private static final float HEAL_AMOUNT = 2.0f; // 1 Herz

        // Positionierung hinter der Front
        private static final double THREAT_SCAN_RANGE = 16.0; // Gegner um das Heil-Ziel
        private static final double BEHIND_OFFSET = 4.0;      // Abstand hinter dem Heil-Ziel (vom Gegner weg)
        private int moveTicks = 0;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        public HealNearbyGoal(CustomWorkerEntity worker) {
            this.worker = worker;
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
                worker.getLookControl().lookAt(healTarget, 30.0f, 30.0f);
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            if (healTarget == null || !healTarget.isAlive()) {
                stop();
                return;
            }

            // Schaue Ziel an
            worker.getLookControl().lookAt(healTarget, 30.0f, 30.0f);

            // In Reichweite? Heile!
            if (worker.squaredDistanceTo(healTarget) <= HEAL_RANGE * HEAL_RANGE) {
                // Hole Worker für Stat-Modifikationen
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());

                float finalHeal = HEAL_AMOUNT;

                // Wende Stat-Modifikationen an
                if (npcWorker != null) {
                    finalHeal = StatApplicationManager.getInstance().modifyHealing(HEAL_AMOUNT, npcWorker.getStats());

                    // Kritische Heilung (Stat-basiert - doppelte Heilung)
                    if (StatApplicationManager.getInstance().rollCritical(npcWorker.getStats(), worker.getRandom())) {
                        finalHeal *= 2.0f;
                        LOGGER.debug("Critical Heal! ({})", finalHeal);
                    }
                }

                NPCClass healerClass = npcWorker != null ? npcWorker.getNpcClass() : null;
                if (healerClass == NPCClass.MEDIC) finalHeal *= 1.5f;
                // MZ14: Rettung in letzter Not (unter 30 % HP) → Dank des Geheilten
                if (healTarget instanceof com.chaosstream.npc.entity.CustomWorkerEntity saved
                        && saved.getHealth() < saved.getMaxHealth() * 0.3f) {
                    com.chaosstream.speech.SpeechManager.getInstance().event(saved,
                        com.chaosstream.speech.SpeechManager.Line.HEALED);
                }
                healTarget.heal(finalHeal);

                // XP-Award für Heilung (erhöht für exponentielle Skalierung)
                if (npcWorker != null) {
                    XPManager.getInstance().awardXP(npcWorker.getUuid(), 10, "healing");
                }

                // Effekte
                if (worker.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.HEART,
                        healTarget.getX(), healTarget.getY() + 1.0, healTarget.getZ(),
                        10, 0.5, 0.5, 0.5, 0.1);

                    serverWorld.playSound(null, healTarget.getBlockPos(),
                        SoundEvents.ENTITY_PLAYER_LEVELUP, net.minecraft.sound.SoundCategory.NEUTRAL,
                        com.chaosstream.util.SoundMix.v(0.3f), 1.5f);
                }

                healCooldown = HEAL_INTERVAL;
                healTarget = null; // Target wurde geheilt
            } else {
                // Bewege dich in Heil-Reichweite - aber hinter die Front (Seite vom nächsten Gegner abgewandt)
                if (moveTicks++ % 10 == 0 || worker.getNavigation().isIdle()) {
                    Vec3d behind = behindFrontPos(healTarget);
                    if (behind == null || !worker.getNavigation().startMovingTo(behind.x, behind.y, behind.z, 0.6)) {
                        worker.getNavigation().startMovingTo(healTarget, 0.6);
                    }
                }
            }
        }

        /**
         * Punkt hinter dem Heil-Ziel, vom nächsten Gegner abgewandt. Ohne Gegner in der Nähe: null (direkt hingehen).
         */
        private Vec3d behindFrontPos(LivingEntity target) {
            HostileEntity threat = HostileCache.nearest(worker.getWorld(), target.getPos(), THREAT_SCAN_RANGE);
            if (threat == null) return null;
            double dx = target.getX() - threat.getX();
            double dz = target.getZ() - threat.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 0.1) {
                // Gegner steht genau auf dem Ziel → Richtung Core als "hinten"
                BlockPos core = TargetScoring.corePosOrNull();
                if (core == null) return null;
                dx = core.getX() + 0.5 - target.getX();
                dz = core.getZ() + 0.5 - target.getZ();
                len = Math.sqrt(dx * dx + dz * dz);
                if (len < 0.1) return null;
            }
            return new Vec3d(target.getX() + dx / len * BEHIND_OFFSET, target.getY(), target.getZ() + dz / len * BEHIND_OFFSET);
        }

        @Override
        public void stop() {
            healTarget = null;
            moveTicks = 0;
            worker.getNavigation().stop();
        }

        private LivingEntity findHealTarget() {
            Box searchBox = worker.getBoundingBox().expand(HEAL_RANGE);
            List<LivingEntity> entities = worker.getWorld().getEntitiesByClass(
                LivingEntity.class, searchBox,
                entity -> (entity instanceof PlayerEntity || entity instanceof CustomWorkerEntity) &&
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
        private final CustomWorkerEntity worker;
        private int repairCooldown = 0;
        private static final int REPAIR_INTERVAL = 200; // 10 Sekunden
        private static final int REPAIR_AMOUNT = 1;
        private static final double CORE_RANGE = 8.0;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        public RepairCoreGoal(CustomWorkerEntity worker) {
            this.worker = worker;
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
                worker.getNavigation().startMovingTo(corePos.getX(), corePos.getY(), corePos.getZ(), 0.5); // Reduziert von 0.6
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) {
                stop();
                return;
            }

            BlockPos corePos = villageManager.getVillageCorePos();

            // In Reichweite? Repariere!
            if (worker.getBlockPos().isWithinDistance(corePos, CORE_RANGE)) {
                worker.getNavigation().stop();

                // Hole Worker für Stat-Modifikationen
                NPCManager npcManager = NPCManager.getInstance();
                WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());

                int finalRepair = REPAIR_AMOUNT;

                // Wende Stat-Modifikationen an
                if (npcWorker != null) {
                    finalRepair = (int) StatApplicationManager.getInstance().modifyRepair(REPAIR_AMOUNT, npcWorker.getStats());

                    // Kritische Reparatur (Stat-basiert - doppelte Reparatur)
                    if (StatApplicationManager.getInstance().rollCritical(npcWorker.getStats(), worker.getRandom())) {
                        finalRepair *= 2;
                        LOGGER.debug("Critical Repair! ({})", finalRepair);
                    }
                }

                // Repariere Core (mit Builder's UUID)
                villageManager.repairCore(finalRepair, worker.getUuid());

                // XP-Award für Reparatur (erhöht für exponentielle Skalierung)
                if (npcWorker != null) {
                    XPManager.getInstance().awardXP(npcWorker.getUuid(), 10, "repair");
                }

                // Effekte
                if (worker.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.END_ROD,
                        corePos.getX() + 0.5, corePos.getY() + 1.0, corePos.getZ() + 0.5,
                        15, 0.5, 0.5, 0.5, 0.05);

                    serverWorld.playSound(null, corePos,
                        SoundEvents.BLOCK_ANVIL_USE, net.minecraft.sound.SoundCategory.BLOCKS,
                        com.chaosstream.util.SoundMix.v(0.5f), 1.2f);
                }

                repairCooldown = REPAIR_INTERVAL;
                LOGGER.debug("Builder repariert Village Core (+{} HP)", REPAIR_AMOUNT);
            } else {
                // Bewege dich zum Core
                if (worker.getNavigation().isIdle()) {
                    worker.getNavigation().startMovingTo(corePos.getX(), corePos.getY(), corePos.getZ(), 0.6);
                }
            }
        }

        @Override
        public void stop() {
            worker.getNavigation().stop();
        }
    }

    /**
     * BUILDER-GOAL: Repariere Mauer-Blöcke anhand der Blueprint (nur tagsüber)
     * Für: Builder
     */
    public static class RepairWallGoal extends Goal {
        private final CustomWorkerEntity worker;
        private BlockPos targetPos;
        private net.minecraft.block.Block targetBlock;
        private int buildCooldown = 0;
        private static final int BUILD_INTERVAL = 200; // 10 Sekunden (Ticks)
        private static final double BUILD_RANGE = 2.5;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 20;

        // Nacht-Modus: Builder darf nachts Wände flicken (Notreparatur während Waves)
        private final boolean allowNightRepairs;

        public RepairWallGoal(CustomWorkerEntity worker) {
            this(worker, false);
        }

        public RepairWallGoal(CustomWorkerEntity worker, boolean allowNightRepairs) {
            this.worker = worker;
            this.allowNightRepairs = allowNightRepairs;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            if (buildCooldown > 0) {
                buildCooldown--;
                return false;
            }

            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0;

            if (!allowNightRepairs && isNight(worker.getWorld())) {
                LOGGER.debug("[RepairWall] Nacht - keine Reparatur");
                return false;
            }

            ResourceManager resourceManager = ResourceManager.getInstance();
            if (resourceManager.getResourceCount(ResourceType.MATERIAL) < wallRepairCost()) {
                return false;
            }

            if (!(worker.getWorld() instanceof ServerWorld serverWorld)) return false;

            WallBlueprintManager blueprintManager = WallBlueprintManager.getInstance();
            WallBlueprintManager.WallBlockTarget target = blueprintManager.findNextMissingBlock(serverWorld);
            if (target == null) {
                LOGGER.debug("[RepairWall] Keine fehlenden Mauer-Blöcke gefunden");
                return false;
            }

            targetPos = target.pos();
            targetBlock = target.block();
            LOGGER.info("[RepairWall] Builder {} - Fehlender Block gefunden: {} an {}",
                worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                targetBlock, targetPos);
            return true;
        }

        private static int wallRepairCost() {
            return com.chaosstream.config.BalanceConfig.get().getInt("costs.wall_repair_material");
        }

        @Override
        public boolean shouldContinue() {
            if (!allowNightRepairs && isNight(worker.getWorld())) return false;
            return targetPos != null && targetBlock != null;
        }

        @Override
        public void start() {
            if (targetPos != null) {
                boolean pathStarted = worker.getNavigation().startMovingTo(
                    targetPos.getX() + 0.5,
                    targetPos.getY(),
                    targetPos.getZ() + 0.5,
                    0.5 // Reduziert von 0.6
                );

                // DEBUG: Prüfe ob Path gefunden wurde
                if (!pathStarted) {
                    LOGGER.warn("[RepairWall] Builder {} - KEIN PATH gefunden zu {} (Block: {})",
                        worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                        targetPos, targetBlock);
                } else {
                    LOGGER.info("[RepairWall] Builder {} - Path gestartet zu {} (Block: {})",
                        worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                        targetPos, targetBlock);
                }
            }
        }

        @Override
        public void tick() {
            if (GoalBase.checkAndHandleDeath(worker)) return;
            if (targetPos == null || targetBlock == null) return;

            if (worker.getBlockPos().isWithinDistance(targetPos, BUILD_RANGE)) {
                worker.getNavigation().stop();

                ResourceManager resourceManager = ResourceManager.getInstance();
                int cost = wallRepairCost();
                if (!resourceManager.consumeResource(ResourceType.MATERIAL, cost)) {
                    LOGGER.debug("[RepairWall] Kein Material verfügbar!");
                    stop();
                    return;
                }

                // Tracking für Resource-Flow Overlay
                ResourceFlowTracker.getInstance().recordConsumption(ResourceType.MATERIAL, cost, "WALL_REPAIR");

                if (worker.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.setBlockState(targetPos, targetBlock.getDefaultState());

                    serverWorld.spawnParticles(ParticleTypes.CLOUD,
                        targetPos.getX() + 0.5, targetPos.getY() + 1.0, targetPos.getZ() + 0.5,
                        10, 0.3, 0.3, 0.3, 0.05);

                    serverWorld.playSound(null, targetPos,
                        SoundEvents.BLOCK_STONE_PLACE, SoundCategory.BLOCKS,
                        com.chaosstream.util.SoundMix.v(0.6f), 1.0f);

                    com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().awardWallRepairXP();
                }

                buildCooldown = BUILD_INTERVAL;
                targetPos = null;
                targetBlock = null;
            } else if (worker.getNavigation().isIdle()) {
                worker.getNavigation().startMovingTo(
                    targetPos.getX() + 0.5,
                    targetPos.getY(),
                    targetPos.getZ() + 0.5,
                    0.6
                );
            }
        }

        @Override
        public void stop() {
            targetPos = null;
            targetBlock = null;
            worker.getNavigation().stop();
        }

        private boolean isNight(net.minecraft.world.World world) {
            long timeOfDay = world.getTimeOfDay() % 24000;
            return timeOfDay >= 13000 && timeOfDay <= 23000;
        }
    }

    /**
     * BUILDER-GOAL (MG11): Fallen in der vom Chat gewählten Richtung setzen (nur tagsüber)
     */
    public static class BuildTrapGoal extends Goal {
        private static final double BUILD_RANGE = 2.5;
        /** Nicht erreichbarer Bauplatz: nach dieser Zeit wird trotzdem gesetzt. */
        private static final int REACH_TIMEOUT = 400;

        private final CustomWorkerEntity worker;
        private com.chaosstream.trap.TrapManager.BuildSite site;
        private long nextCheck;
        private long deadline;

        public BuildTrapGoal(CustomWorkerEntity worker) {
            this.worker = worker;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            if (!(worker.getWorld() instanceof ServerWorld world) || world.getTime() < nextCheck) return false;
            nextCheck = world.getTime() + 40;
            if (isNight(world)) return false;
            site = com.chaosstream.trap.TrapManager.getInstance().nextSite(world, worker.getUuid());
            return site != null;
        }

        @Override
        public boolean shouldContinue() {
            return site != null && !isNight(worker.getWorld());
        }

        @Override
        public void start() {
            deadline = worker.getWorld().getTime() + REACH_TIMEOUT;
            moveToSite();
        }

        @Override
        public void tick() {
            if (GoalBase.checkAndHandleDeath(worker)) return;
            if (site == null || !(worker.getWorld() instanceof ServerWorld world)) return;

            if (worker.getBlockPos().isWithinDistance(site.pos(), BUILD_RANGE) || world.getTime() >= deadline) {
                if (com.chaosstream.trap.TrapManager.getInstance().build(world, site)) {
                    WorkerNPC npc = NPCManager.getInstance().getWorkerByEntityUUID(worker.getUuid());
                    if (npc != null) XPManager.getInstance().awardXP(npc.getUuid(), 5, "trap");
                }
                nextCheck = world.getTime() + com.chaosstream.config.BalanceConfig.get().getInt("traps.build_ticks");
                site = null;
            } else if (worker.getNavigation().isIdle()) {
                moveToSite();
            }
        }

        @Override
        public void stop() {
            site = null;
            worker.getNavigation().stop();
        }

        private void moveToSite() {
            worker.getNavigation().startMovingTo(
                site.pos().getX() + 0.5, site.pos().getY(), site.pos().getZ() + 0.5, 0.6);
        }

        private static boolean isNight(net.minecraft.world.World world) {
            long timeOfDay = world.getTimeOfDay() % 24000;
            return timeOfDay >= 13000 && timeOfDay <= 23000;
        }
    }

    /**
     * STAY-AT-WORKPLACE-GOAL: Hält NPC am Arbeitsplatz (Priorität 0 - höchste!)
     * Läuft zurück wenn >3 Blöcke entfernt
     * Verhindert dass Vanilla-AI NPC wegdriftet
     */
    public static class StayAtWorkplaceGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final BlockPos workplace;
        private static final double MAX_DISTANCE = 3.0;

        public StayAtWorkplaceGoal(CustomWorkerEntity worker, BlockPos workplace) {
            this.worker = worker;
            this.workplace = workplace;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            // Nur wenn zu weit vom Arbeitsplatz entfernt
            return worker.getBlockPos().getSquaredDistance(workplace) > MAX_DISTANCE * MAX_DISTANCE;
        }

        @Override
        public boolean shouldContinue() {
            return canStart();
        }

        @Override
        public void start() {
            // Navigiere zurück zum Arbeitsplatz
            worker.getNavigation().startMovingTo(
                workplace.getX() + 0.5,
                workplace.getY(),
                workplace.getZ() + 0.5,
                0.6 // Reduziert von 1.0
            );
        }

        @Override
        public void tick() {
            // Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            // Prüfe ob noch zu weit weg
            if (worker.getBlockPos().getSquaredDistance(workplace) > MAX_DISTANCE * MAX_DISTANCE) {
                // Noch zu weit - navigiere weiter
                if (worker.getNavigation().isIdle()) {
                    worker.getNavigation().startMovingTo(
                        workplace.getX() + 0.5,
                        workplace.getY(),
                        workplace.getZ() + 0.5,
                        0.6 // Reduziert von 1.0
                    );
                }
            }
        }

        @Override
        public void stop() {
            worker.getNavigation().stop();
        }
    }

    /**
     * WANDER-NEAR-WORKPLACE-GOAL: Lässt NPC in kleinem Radius wandern (Idle-Animation)
     * Priorität 3 (niedrig) - nur wenn kein anderes Goal aktiv
     * Verhindert dass NPC idle rumsteht
     */
    public static class WanderNearWorkplaceGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final BlockPos workplace;
        private static final int WANDER_RADIUS = 2;
        private static final int WANDER_INTERVAL = 200; // 10 Sekunden
        private int tickCounter = 0;

        public WanderNearWorkplaceGoal(CustomWorkerEntity worker, BlockPos workplace) {
            this.worker = worker;
            this.workplace = workplace;
            this.setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            tickCounter++;
            if (tickCounter < WANDER_INTERVAL) return false;
            tickCounter = 0;

            // Nur wandern wenn nah am Arbeitsplatz
            return worker.getBlockPos().getSquaredDistance(workplace)
                <= WANDER_RADIUS * WANDER_RADIUS;
        }

        @Override
        public boolean shouldContinue() {
            return !worker.getNavigation().isIdle();
        }

        @Override
        public void start() {
            // Zufällige Position in WANDER_RADIUS
            net.minecraft.util.math.random.Random random = worker.getRandom();
            BlockPos target = workplace.add(
                random.nextInt(WANDER_RADIUS * 2 + 1) - WANDER_RADIUS,
                0,
                random.nextInt(WANDER_RADIUS * 2 + 1) - WANDER_RADIUS
            );

            worker.getNavigation().startMovingTo(
                target.getX() + 0.5,
                target.getY(),
                target.getZ() + 0.5,
                0.6 // Langsame Geschwindigkeit (casual wandering)
            );
        }

        @Override
        public void tick() {
            // Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;
        }

        @Override
        public void stop() {
            worker.getNavigation().stop();
        }
    }
}
