package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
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

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kampf-Goals für Worker-NPCs (Nacht-Verhalten)
 * Enthält Goals für Angriff auf Mobs und Core-Verteidigung
 */
public class CombatGoals {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-combat-goals");

    // ========== TARGET-VERTEILUNG (Anti-Zerg) ==========
    // Verhindert dass alle NPCs denselben Gegner angreifen
    private static final Map<UUID, Integer> targetAssignments = new ConcurrentHashMap<>();
    private static final int MAX_NPCS_PER_TARGET = 3;  // Max 3 NPCs pro Monster

    // HP-Schwellenwert für Flucht
    private static final double FLEE_HP_THRESHOLD = 0.30;  // 30% HP

    /**
     * KAMPF-GOAL: Greife feindliche Mobs an (alle Klassen in der Nacht)
     *
     * NEU:
     * - HP-Check: Nicht angreifen wenn HP < 30% (FleeToSafetyGoal übernimmt)
     * - Target-Verteilung: Max 3 NPCs pro Monster (Anti-Zerg)
     * - Core-Priorisierung: Monster nah am Core werden bevorzugt
     */
    public static class AttackHostileMobsGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final NPCClass npcClass;
        private HostileEntity target;
        private int attackCooldown = 0;
        private static final int ATTACK_INTERVAL = 20; // 1 Sekunde
        private static final double ATTACK_RANGE = 3.0; // Melee-Range
        private static final double DETECTION_RANGE = 20.0;

        // Core-Schutz Distanzen
        private static final double CORE_DEFENSE_RANGE = 25.0;  // Reagiere auf Monster nah am Core
        private static final double PERSONAL_DEFENSE_RANGE = 6.0; // Selbstverteidigung

        // PERFORMANCE: Update-Intervall für canStart() Check
        private int updateTicks = UPDATE_INTERVAL; // WICHTIG: Start bei UPDATE_INTERVAL, nicht 0!
        private static final int UPDATE_INTERVAL = 10; // Nur alle 10 Ticks (0.5 Sek) checken

        // ANTI-FREEZE: Zähle fehlgeschlagene Pathfinding-Versuche
        private int failedPathAttempts = 0;
        private static final int MAX_FAILED_PATH_ATTEMPTS = 10; // Nach 10 Fehlversuchen → Goal abbrechen
        private static final int DOOR_SEARCH_RADIUS = 10; // Türen in 10 Block Radius öffnen

        public AttackHostileMobsGoal(CustomWorkerEntity worker, NPCClass npcClass) {
            this.worker = worker;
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

            // HP-CHECK
            float hpPercent = worker.getHealth() / worker.getMaxHealth();
            boolean isLowHP = hpPercent < FLEE_HP_THRESHOLD;
            
            // NEU: Wenn HP niedrig ist, darf nur gekämpft werden wenn wir am Core sind (Selbstverteidigung)
            if (isLowHP) {
                if (!isNearCore(6.0)) {
                    return false; // Zu weit weg vom Core für Low-HP Kampf
                }
                // Am Core: Suche nur Targets in 6 Blöcken Range
                target = findPriorityTargetInRange(6.0);
            } else {
                // Normale HP: Suche Targets in voller DETECTION_RANGE
                target = findPriorityTarget();
            }

            // Cooldown check
            if (attackCooldown > 0) {
                return false;
            }

            // DEBUG: Warum startet Goal nicht?
            if (target != null && target.isAlive()) {
                // Registriere diesen NPC als Angreifer
                registerAsAttacker(target);

                LOGGER.info("[AttackGoal] {} {} - Target gefunden: {} (Dist: {:.1f}, LowHP: {})",
                    isLowHP ? "DEFENSE" : "ATTACK",
                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString(),
                    Math.sqrt(worker.squaredDistanceTo(target)),
                    isLowHP);
                return true;
            }

            return false;
        }

        /**
         * Prüft ob der NPC nah am Village Core ist
         */
        private boolean isNearCore(double range) {
            VillageManager vm = ChaosMod.getVillageManager();
            if (!vm.hasVillageCore()) return false;
            return worker.squaredDistanceTo(vm.getVillageCorePos().getX() + 0.5, 
                                          vm.getVillageCorePos().getY(), 
                                          vm.getVillageCorePos().getZ() + 0.5) <= range * range;
        }

        /**
         * Findet Target in eingeschränkter Range (für Defensive)
         */
        private HostileEntity findPriorityTargetInRange(double range) {
            Box searchBox = worker.getBoundingBox().expand(range);
            List<HostileEntity> mobs = worker.getWorld().getEntitiesByClass(
                HostileEntity.class, searchBox,
                entity -> entity.isAlive() && worker.squaredDistanceTo(entity) <= range * range && TargetingUtils.isTargetWithinVerticalRange(worker, entity, 5.0)
            );
            
            if (mobs.isEmpty()) return null;
            
            VillageManager vm = ChaosMod.getVillageManager();
            BlockPos corePos = vm.hasVillageCore() ? vm.getVillageCorePos() : null;
            
            return mobs.stream()
                .min(Comparator.comparingDouble(mob -> calculatePriorityScore(mob, corePos)))
                .orElse(null);
        }

        @Override
        public boolean shouldContinue() {
            // Bestehende Checks
            if (target == null || !target.isAlive()) {
                return false;
            }

            // HP-Check für continue
            float hpPercent = worker.getHealth() / worker.getMaxHealth();
            boolean isLowHP = hpPercent < FLEE_HP_THRESHOLD;
            
            double distanceSq = worker.squaredDistanceTo(target);
            
            if (isLowHP) {
                // Wenn HP niedrig, brich ab wenn Target > 6 Blöcke weg ODER wir zu weit vom Core sind
                if (distanceSq > 7.0 * 7.0) return false; // 7 statt 6 als kleiner Puffer
                if (!isNearCore(8.0)) return false; // Nicht zu weit weg locken lassen
            } else {
                if (distanceSq > DETECTION_RANGE * DETECTION_RANGE) {
                    return false;
                }
            }

            // NEU: Follower-Check - kehre zurück wenn Owner zu weit weg
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());
            if (npcWorker != null && npcWorker.isFollowing()) {
                net.minecraft.server.network.ServerPlayerEntity owner = getOwnerPlayer(npcWorker);
                if (owner != null) {
                    double ownerDistance = worker.squaredDistanceTo(owner);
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
        private net.minecraft.server.network.ServerPlayerEntity getOwnerPlayer(WorkerNPC npcWorker) {
            net.minecraft.server.MinecraftServer server = worker.getServer();
            if (server == null) return null;
            return server.getPlayerManager().getPlayer(npcWorker.getFollowerOf());
        }

        @Override
        public void start() {
            // Reset Anti-Freeze Counter
            failedPathAttempts = 0;

            if (target != null) {
                worker.getLookControl().lookAt(target, 30.0f, 30.0f);

                // NEU: Öffne ALLE Eisentüren im Radius BEVOR Pathfinding startet!
                openNearbyIronDoors();

                LOGGER.info("[AttackGoal] NPC {} - Startet Angriff auf {}",
                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString());
            }
        }

        /**
         * NEU: Öffnet alle Eisentüren im Radius zwischen NPC und Target
         * Wird VOR dem Pathfinding aufgerufen!
         */
        private void openNearbyIronDoors() {
            BlockPos npcPos = worker.getBlockPos();
            ServerWorld world = (ServerWorld) worker.getWorld();

            // Suche alle Blöcke im Radius
            for (int x = -DOOR_SEARCH_RADIUS; x <= DOOR_SEARCH_RADIUS; x++) {
                for (int y = -2; y <= 2; y++) { // Türen sind meist auf Bodenhöhe ±2
                    for (int z = -DOOR_SEARCH_RADIUS; z <= DOOR_SEARCH_RADIUS; z++) {
                        BlockPos checkPos = npcPos.add(x, y, z);
                        BlockState state = world.getBlockState(checkPos);

                        if (state.isOf(Blocks.IRON_DOOR)) {
                            boolean isOpen = state.get(DoorBlock.OPEN);
                            if (!isOpen) {
                                world.setBlockState(checkPos, state.with(DoorBlock.OPEN, true));
                                LOGGER.info("[AttackGoal] NPC {} - Öffne Eisentür PROAKTIV an {}",
                                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                                    checkPos);
                            }
                        }
                    }
                }
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            if (target == null || !target.isAlive()) {
                stop();
                return;
            }

            // Schaue Ziel an
            worker.getLookControl().lookAt(target, 30.0f, 30.0f);

            double distanceToTarget = worker.squaredDistanceTo(target);

            // In Angriffsreichweite?
            if (distanceToTarget <= ATTACK_RANGE * ATTACK_RANGE) {
                worker.getNavigation().stop();

                // Greife an!
                if (attackCooldown == 0) {
                    // Hole Worker für Stat-Modifikationen
                    NPCManager npcManager = NPCManager.getInstance();
                    WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());

                    float baseDamage = getDamageForClass(npcClass);
                    float finalDamage = baseDamage;

                    // Wende Stat-Modifikationen an
                    if (npcWorker != null) {
                        finalDamage = StatApplicationManager.getInstance().modifyDamage(baseDamage, npcWorker.getStats());

                        // Kritischer Treffer (Stat-basiert)
                        if (StatApplicationManager.getInstance().rollCritical(npcWorker.getStats(), worker.getRandom())) {
                            finalDamage *= 2.0f; // Doppelschaden bei Crit

                            // Crit-Partikel
                            if (worker.getWorld() instanceof ServerWorld serverWorld) {
                                serverWorld.spawnParticles(ParticleTypes.CRIT,
                                    target.getX(), target.getY() + target.getHeight() / 2, target.getZ(),
                                    20, 0.3, 0.3, 0.3, 0.1);
                            }
                        }
                    }

                    // NEU: Wende Damage-Potion-Buff an (+25% wenn aktiv)
                    finalDamage *= (float) AlchemistBuffSystem.getDamageMultiplier();

                    target.damage(worker.getDamageSources().mobAttack(worker), finalDamage);

                    LOGGER.debug("[AttackGoal] NPC {} greift {} an! Damage: {} (Base: {}, Buff: {}x)",
                        worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                        target.getType().getName().getString(),
                        finalDamage, baseDamage, AlchemistBuffSystem.getDamageMultiplier());

                    // Tracke Damage (für WorkerNPC Stats)
                    if (npcWorker != null) {
                        npcWorker.addDamage((int) finalDamage);
                        if (!target.isAlive()) {
                            npcWorker.addKill();
                            // XP-Award für Kill (erhöht für exponentielle Skalierung)
                            XPManager.getInstance().awardXP(npcWorker.getUuid(), 20, "kill");
                        }
                    }

                    attackCooldown = ATTACK_INTERVAL;

                    // Sound
                    if (worker.getWorld() instanceof ServerWorld serverWorld) {
                        serverWorld.playSound(null, worker.getBlockPos(),
                            SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, net.minecraft.sound.SoundCategory.HOSTILE,
                            0.7f, 1.0f);
                    }
                }
            } else {
                // PERFORMANCE: Verfolge Ziel - nur neu-pathen wenn nötig
                if (worker.getNavigation().isIdle() || !worker.getNavigation().isFollowingPath()) {
                    boolean pathStarted = worker.getNavigation().startMovingTo(target, 1.0);

                    // DEBUG: Prüfe ob Path gefunden wurde
                    if (!pathStarted) {
                        failedPathAttempts++;
                        LOGGER.warn("[AttackGoal] NPC {} - KEIN PATH gefunden zu {} (Distanz: {:.1f}, Versuch {}/{})",
                            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                            target.getType().getName().getString(),
                            Math.sqrt(distanceToTarget),
                            failedPathAttempts, MAX_FAILED_PATH_ATTEMPTS);

                        // ANTI-FREEZE: Nach X Fehlversuchen → Goal abbrechen und neues Target suchen
                        if (failedPathAttempts >= MAX_FAILED_PATH_ATTEMPTS) {
                            LOGGER.warn("[AttackGoal] NPC {} - ANTI-FREEZE: Zu viele Pathfinding-Fehler, breche Goal ab!",
                                worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
                            stop();
                            return;
                        }

                        // Versuche Türen zu öffnen (vielleicht hilft es beim nächsten Versuch)
                        openNearbyIronDoors();
                    } else {
                        // Pfad gefunden - Reset Counter
                        failedPathAttempts = 0;
                        LOGGER.debug("[AttackGoal] NPC {} - Path gestartet zu {}",
                            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                            target.getType().getName().getString());
                    }
                }
            }

            // Cooldown reduzieren
            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            // NEU: De-registriere als Angreifer
            if (target != null) {
                unregisterAsAttacker(target);
            }

            target = null;
            worker.getNavigation().stop();
            // KRITISCH: Setze updateTicks auf UPDATE_INTERVAL damit canStart() SOFORT wieder prüft!
            updateTicks = UPDATE_INTERVAL;
            // FIX: Reset attackCooldown um Deadlock zu verhindern (canStart() blockiert sonst ewig)
            attackCooldown = 0;
            // FIX: Reset failedPathAttempts für nächsten Kampf
            failedPathAttempts = 0;
        }

        /**
         * NEU: Findet priorisiertes Target basierend auf:
         * 1. Core-Nähe (Monster die Core bedrohen haben Priorität)
         * 2. Wenige Angreifer (Anti-Zerg: max 3 NPCs pro Monster)
         * 3. Persönliche Verteidigung (Monster direkt beim NPC)
         */
        private HostileEntity findPriorityTarget() {
            Box searchBox = worker.getBoundingBox().expand(DETECTION_RANGE);
            List<HostileEntity> mobs = worker.getWorld().getEntitiesByClass(
                HostileEntity.class, searchBox,
                entity -> entity.isAlive() && TargetingUtils.isTargetWithinVerticalRange(worker, entity, 5.0)
            );

            if (mobs.isEmpty()) {
                return null;
            }

            // Hole Core-Position für Priorisierung
            VillageManager villageManager = ChaosMod.getVillageManager();
            BlockPos corePos = villageManager.hasVillageCore() ? villageManager.getVillageCorePos() : null;

            // Filter: Max 3 Angreifer pro Monster (außer es gibt keine anderen Optionen)
            List<HostileEntity> availableMobs = mobs.stream()
                .filter(mob -> getAssignedCount(mob.getUuid()) < MAX_NPCS_PER_TARGET)
                .toList();

            // Fallback: Wenn alle Mobs "voll" sind, nimm trotzdem einen
            if (availableMobs.isEmpty()) {
                availableMobs = mobs;
            }

            // Sortiere nach Priorität:
            // 1. Monster direkt beim NPC (Selbstverteidigung) - höchste Prio
            // 2. Monster nah am Core
            // 3. Monster mit weniger Angreifern
            return availableMobs.stream()
                .min(Comparator.comparingDouble(mob -> calculatePriorityScore(mob, corePos)))
                .orElse(null);
        }

        /**
         * Berechnet Prioritäts-Score für ein Monster (niedriger = höhere Priorität)
         */
        private double calculatePriorityScore(HostileEntity mob, BlockPos corePos) {
            double score = 0;

            // 1. Distanz zum NPC (Selbstverteidigung hat höchste Prio)
            double distToWorker = worker.squaredDistanceTo(mob);
            if (distToWorker <= PERSONAL_DEFENSE_RANGE * PERSONAL_DEFENSE_RANGE) {
                score -= 1000; // Sehr hohe Priorität für nahe Mobs
            }

            // 2. Distanz zum Core (näher = höhere Priorität)
            if (corePos != null) {
                double distToCore = mob.getBlockPos().getSquaredDistance(corePos);
                if (distToCore <= CORE_DEFENSE_RANGE * CORE_DEFENSE_RANGE) {
                    // Je näher am Core, desto niedriger der Score
                    score += distToCore * 0.1;
                } else {
                    score += 500; // Weit vom Core = niedrige Priorität
                }
            } else {
                // Kein Core: Nur Distanz zum Worker zählt
                score += distToWorker * 0.1;
            }

            // 3. Anzahl bereits zugewiesener Angreifer (weniger = höhere Prio)
            int attackers = getAssignedCount(mob.getUuid());
            score += attackers * 100;

            return score;
        }

        /**
         * Registriert diesen NPC als Angreifer eines Monsters
         */
        private void registerAsAttacker(HostileEntity mob) {
            UUID mobId = mob.getUuid();
            targetAssignments.merge(mobId, 1, Integer::sum);
        }

        /**
         * De-registriert diesen NPC als Angreifer
         */
        private void unregisterAsAttacker(HostileEntity mob) {
            UUID mobId = mob.getUuid();
            targetAssignments.computeIfPresent(mobId, (key, count) -> count > 1 ? count - 1 : null);
        }

        /**
         * Gibt Anzahl der NPCs zurück die dieses Monster angreifen
         */
        private static int getAssignedCount(UUID mobId) {
            return targetAssignments.getOrDefault(mobId, 0);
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
        private final CustomWorkerEntity worker;
        private HostileEntity target;
        private static final double CORE_DEFEND_RADIUS = 30.0;
        private static final double ATTACK_RANGE = 3.0;
        private int attackCooldown = 0;
        private static final int ATTACK_INTERVAL = 20;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 10;

        // ANTI-FREEZE: Zähle fehlgeschlagene Pathfinding-Versuche
        private int failedPathAttempts = 0;
        private static final int MAX_FAILED_PATH_ATTEMPTS = 10;
        private static final int DOOR_SEARCH_RADIUS = 10;

        public DefendCoreGoal(CustomWorkerEntity worker) {
            this.worker = worker;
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

            // HP-Check
            float hpPercent = worker.getHealth() / worker.getMaxHealth();
            boolean isLowHP = hpPercent < FLEE_HP_THRESHOLD;

            // Suche Mobs in Core-Nähe
            target = findMobNearCore(villageManager.getVillageCorePos());

            // Wenn HP niedrig, darf nur gekämpft werden wenn wir bereits nah am Core sind (Selbstverteidigung)
            if (isLowHP) {
                if (!isNearCore(6.0)) return false;
                // Target muss auch nah sein
                if (target != null && worker.squaredDistanceTo(target) > 6.0 * 6.0) {
                    target = null;
                }
            }

            // DEBUG
            if (target != null) {
                LOGGER.info("[DefendCoreGoal] {} {} - CORE BEDROHT! Mob {} in {:.1f} Blöcken vom Core",
                    isLowHP ? "DEFENSE" : "NORMAL",
                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString(),
                    Math.sqrt(target.getBlockPos().getSquaredDistance(villageManager.getVillageCorePos())));
            }

            return target != null && target.isAlive();
        }

        private boolean isNearCore(double range) {
            VillageManager vm = ChaosMod.getVillageManager();
            if (!vm.hasVillageCore()) return false;
            return worker.squaredDistanceTo(vm.getVillageCorePos().getX() + 0.5, 
                                          vm.getVillageCorePos().getY(), 
                                          vm.getVillageCorePos().getZ() + 0.5) <= range * range;
        }

        @Override
        public boolean shouldContinue() {
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) return false;

            // HP-Check
            float hpPercent = worker.getHealth() / worker.getMaxHealth();
            boolean isLowHP = hpPercent < FLEE_HP_THRESHOLD;

            if (isLowHP) {
                if (!isNearCore(8.0)) return false;
                if (target != null && worker.squaredDistanceTo(target) > 7.0 * 7.0) return false;
            }

            BlockPos corePos = villageManager.getVillageCorePos();
            return target != null && target.isAlive() &&
                   target.getBlockPos().isWithinDistance(corePos, CORE_DEFEND_RADIUS);
        }

        @Override
        public void start() {
            failedPathAttempts = 0;
            if (target != null) {
                // NEU: Öffne Türen BEVOR Pathfinding startet!
                openNearbyIronDoors();
                worker.getNavigation().startMovingTo(target, 1.2); // Schneller zu Core-Bedrohungen
            }
        }

        /**
         * Öffnet alle Eisentüren im Radius
         */
        private void openNearbyIronDoors() {
            BlockPos npcPos = worker.getBlockPos();
            ServerWorld world = (ServerWorld) worker.getWorld();

            for (int x = -DOOR_SEARCH_RADIUS; x <= DOOR_SEARCH_RADIUS; x++) {
                for (int y = -2; y <= 2; y++) {
                    for (int z = -DOOR_SEARCH_RADIUS; z <= DOOR_SEARCH_RADIUS; z++) {
                        BlockPos checkPos = npcPos.add(x, y, z);
                        BlockState state = world.getBlockState(checkPos);

                        if (state.isOf(Blocks.IRON_DOOR) && !state.get(DoorBlock.OPEN)) {
                            world.setBlockState(checkPos, state.with(DoorBlock.OPEN, true));
                            LOGGER.info("[DefendCore] NPC {} - Öffne Eisentür PROAKTIV an {}",
                                worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                                checkPos);
                        }
                    }
                }
            }
        }

        @Override
        public void tick() {
            // ⚠️ Death-Check
            if (GoalBase.checkAndHandleDeath(worker)) return;

            if (target == null || !target.isAlive()) {
                stop();
                return;
            }

            worker.getLookControl().lookAt(target, 30.0f, 30.0f);

            // In Angriffsreichweite?
            if (worker.squaredDistanceTo(target) <= ATTACK_RANGE * ATTACK_RANGE) {
                worker.getNavigation().stop();
                failedPathAttempts = 0; // Reset wenn in Reichweite

                if (attackCooldown == 0) {
                    // NEU: Wende Damage-Potion-Buff an (+25% wenn aktiv)
                    float baseDamage = 5.0f;
                    float finalDamage = baseDamage * (float) AlchemistBuffSystem.getDamageMultiplier();
                    target.damage(worker.getDamageSources().mobAttack(worker), finalDamage);

                    // Tracke Stats
                    NPCManager npcManager = NPCManager.getInstance();
                    WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());
                    if (npcWorker != null) {
                        npcWorker.addDamage((int) finalDamage);
                        if (!target.isAlive()) {
                            npcWorker.addKill();
                            // XP-Award für Kill (erhöht für exponentielle Skalierung)
                            XPManager.getInstance().awardXP(npcWorker.getUuid(), 20, "kill");
                        }
                    }

                    attackCooldown = ATTACK_INTERVAL;
                }
            } else {
                // PERFORMANCE: Nur neu-pathen wenn nötig
                if (worker.getNavigation().isIdle() || !worker.getNavigation().isFollowingPath()) {
                    boolean pathStarted = worker.getNavigation().startMovingTo(target, 1.2);

                    if (!pathStarted) {
                        failedPathAttempts++;
                        LOGGER.warn("[DefendCore] NPC {} - KEIN PATH gefunden (Versuch {}/{})",
                            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                            failedPathAttempts, MAX_FAILED_PATH_ATTEMPTS);

                        if (failedPathAttempts >= MAX_FAILED_PATH_ATTEMPTS) {
                            LOGGER.warn("[DefendCore] NPC {} - ANTI-FREEZE: Breche Goal ab!",
                                worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
                            stop();
                            return;
                        }
                        openNearbyIronDoors();
                    } else {
                        failedPathAttempts = 0;
                    }
                }
            }

            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            target = null;
            worker.getNavigation().stop();
            // KRITISCH: Setze updateTicks auf UPDATE_INTERVAL damit canStart() SOFORT wieder prüft!
            updateTicks = UPDATE_INTERVAL;
            // FIX: Reset attackCooldown um Deadlock zu verhindern (canStart() blockiert sonst ewig)
            attackCooldown = 0;
            failedPathAttempts = 0;
        }

        private HostileEntity findMobNearCore(BlockPos corePos) {
            Box searchBox = new Box(corePos).expand(CORE_DEFEND_RADIUS);
            List<HostileEntity> mobs = worker.getWorld().getEntitiesByClass(
                HostileEntity.class, searchBox,
                entity -> entity.isAlive() && TargetingUtils.isVerticalDistanceValid(corePos.getY(), entity.getY(), 5.0)
            );

            // Priorisiere Mobs die näher am Core sind
            return mobs.stream()
                .min(Comparator.comparingDouble(mob -> mob.getBlockPos().getSquaredDistance(corePos)))
                .orElse(null);
        }
    }
}
