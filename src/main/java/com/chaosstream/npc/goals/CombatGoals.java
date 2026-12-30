package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.combat.AlchemistBuffSystem;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.HostileCache;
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
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;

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
    /** MZ14: Spruch bei Kampfbeginn (gedrosselt im SpeechManager) */
    static void speakCombat(net.minecraft.entity.mob.MobEntity mob) {
        if (mob instanceof com.chaosstream.npc.entity.CustomWorkerEntity speaker) {
            com.chaosstream.speech.SpeechManager.getInstance().event(speaker,
                com.chaosstream.speech.SpeechManager.Line.COMBAT);
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-combat-goals");

    // ========== TARGET-VERTEILUNG (Anti-Zerg) ==========
    // Verhindert dass alle NPCs denselben Gegner angreifen
    private static final Map<UUID, Integer> targetAssignments = new ConcurrentHashMap<>();
    static final int MAX_NPCS_PER_TARGET = 3;  // Max 3 NPCs pro Monster

    // HP-Schwellenwert für Flucht
    private static final double FLEE_HP_THRESHOLD = 0.30;  // 30% HP

    // Tür-Scan: Radius 4 statt 10 (9x5x9=405 statt 21x5x21=2205 Blöcke) + Cooldown pro Goal
    private static final int DOOR_SEARCH_RADIUS = 4;
    private static final int DOOR_SCAN_COOLDOWN = 100; // Ticks zwischen Tür-Scans (5s)

    // ========== GEMEINSAME HELPER (AttackHostileMobsGoal + DefendCoreGoal) ==========

    /**
     * Registriert einen NPC als Angreifer eines Monsters (Anti-Zerg)
     */
    static void registerAsAttacker(HostileEntity mob) {
        targetAssignments.merge(mob.getUuid(), 1, Integer::sum);
    }

    /**
     * De-registriert einen NPC als Angreifer
     */
    static void unregisterAsAttacker(HostileEntity mob) {
        targetAssignments.computeIfPresent(mob.getUuid(), (key, count) -> count > 1 ? count - 1 : null);
    }

    /**
     * Gibt Anzahl der NPCs zurück die dieses Monster angreifen
     */
    static int getAssignedCount(UUID mobId) {
        return targetAssignments.getOrDefault(mobId, 0);
    }

    /**
     * Entfernt Zählungen für Gegner, die tot oder nicht mehr geladen sind (Leak-Schutz, falls stop() fehlte).
     *
     * @param server Server (für Entity-Lookup in allen Welten)
     */
    public static void cleanupTargetAssignments(net.minecraft.server.MinecraftServer server) {
        if (targetAssignments.isEmpty()) return;
        targetAssignments.keySet().removeIf(mobId -> {
            for (ServerWorld world : server.getWorlds()) {
                net.minecraft.entity.Entity e = world.getEntity(mobId);
                if (e != null) return !e.isAlive();
            }
            return true;
        });
    }

    /**
     * Wechselt das Ziel eines laufenden Kampfes, wenn ein deutlich besseres existiert (Hysterese),
     * und hängt die Anti-Zerg-Registrierung korrekt um.
     *
     * @param worker     NPC
     * @param current    aktuelles (registriertes) Ziel
     * @param candidates Kandidaten (bereits nach Reichweite gefiltert)
     * @return neues Ziel (bereits registriert) oder null wenn kein Wechsel
     */
    static HostileEntity switchIfBetter(CustomWorkerEntity worker, HostileEntity current, List<HostileEntity> candidates) {
        if (current == null || candidates.isEmpty()) return null;
        BlockPos corePos = TargetScoring.corePosOrNull();
        HostileEntity better = TargetScoring.findBetter(worker, current,
            TargetScoring.filterAvailable(candidates, current), corePos);
        if (better == null) return null;
        unregisterAsAttacker(current);
        registerAsAttacker(better);
        LOGGER.debug("[CombatGoals] {} wechselt Ziel: {} -> {}",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
            current.getType().getName().getString(), better.getType().getName().getString());
        return better;
    }

    /**
     * Abfangpunkt für Nahkämpfer: Punkt auf der Linie Gegner→Core, 2,5 Blöcke vor dem Gegner.
     * So stellt sich der NPC zwischen Gegner und Core statt hinter ihm herzulaufen.
     * Nur wenn der Gegner noch weit vom Core ist, der NPC näher am Core steht und noch > 5 Blöcke entfernt ist.
     *
     * @param worker NPC
     * @param target Gegner
     * @return Abfangpunkt oder null (direkt verfolgen)
     */
    static Vec3d interceptPoint(CustomWorkerEntity worker, HostileEntity target) {
        BlockPos corePos = TargetScoring.corePosOrNull();
        if (corePos == null) return null;
        Vec3d core = Vec3d.ofBottomCenter(corePos);
        Vec3d t = target.getPos();
        double tCoreX = core.x - t.x;
        double tCoreZ = core.z - t.z;
        double tCore = Math.sqrt(tCoreX * tCoreX + tCoreZ * tCoreZ);
        double wCoreX = core.x - worker.getX();
        double wCoreZ = core.z - worker.getZ();
        double wCore = Math.sqrt(wCoreX * wCoreX + wCoreZ * wCoreZ);
        if (tCore < 10.0 || wCore >= tCore || worker.squaredDistanceTo(target) <= 5.0 * 5.0) {
            return null;
        }
        return new Vec3d(t.x + tCoreX / tCore * 2.5, t.y, t.z + tCoreZ / tCore * 2.5);
    }

    /**
     * Startet die Verfolgung (bevorzugt über den Abfangpunkt, sonst direkt).
     *
     * @param worker NPC
     * @param target Gegner
     * @param speed  Geschwindigkeit
     * @return true wenn ein Pfad gestartet wurde
     */
    static boolean startChase(CustomWorkerEntity worker, HostileEntity target, double speed) {
        Vec3d p = interceptPoint(worker, target);
        if (p != null && worker.getNavigation().startMovingTo(p.x, p.y, p.z, speed)) {
            return true;
        }
        return worker.getNavigation().startMovingTo(target, speed);
    }

    static float getDamageForClass(NPCClass npcClass) {
        // Sammler: Moderate Damage (Werkzeuge)
        // Verarbeiter: Geringe Damage (keine Kampf-Erfahrung)
        // Supporter: Sehr geringe Damage (Support-Fokus)
        return npcClass.getMeleeDamage();
    }

    /**
     * Voller Melee-Angriff mit Stat-Pipeline: Klassen-Schaden → STR-Modifier → Crit → Alchemist-Buff.
     * Trackt Damage/Kills und vergibt Kill-XP. Wird von beiden Kampf-Goals genutzt.
     */
    static void performMeleeAttack(CustomWorkerEntity worker, NPCClass npcClass, HostileEntity target) {
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());

        float baseDamage = getDamageForClass(npcClass);
        float finalDamage = baseDamage;

        if (npcWorker != null) {
            finalDamage = StatApplicationManager.getInstance().modifyDamage(baseDamage, npcWorker.getStats());

            // Kritischer Treffer (Stat-basiert)
            if (StatApplicationManager.getInstance().rollCritical(npcWorker.getStats(), worker.getRandom())) {
                finalDamage *= 2.0f;

                if (worker.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.CRIT,
                        target.getX(), target.getY() + target.getHeight() / 2, target.getZ(),
                        20, 0.3, 0.3, 0.3, 0.1);
                }
            }
        }

        // Damage-Potion-Buff (+25% wenn aktiv)
        finalDamage *= (float) AlchemistBuffSystem.getDamageMultiplier();

        target.damage(worker.getDamageSources().mobAttack(worker), finalDamage);

        if (npcWorker != null) {
            npcWorker.addDamage((int) finalDamage);
            if (!target.isAlive()) {
                npcWorker.addKill();
                // Elite-Affix-Mobs geben Bonus-XP (sichtbar am Namensprefix/Glowing beim Kill)
                boolean isAffixed = !target.getCommandTags().isEmpty()
                    && target.getCommandTags().stream().anyMatch(tag -> tag.startsWith("chaos_affix_"));
                int killXP = isAffixed ? 35 : 20;
                XPManager.getInstance().awardXP(npcWorker.getUuid(), killXP, "kill");
            }
        }

        if (worker.getWorld() instanceof ServerWorld serverWorld) {
            serverWorld.playSound(null, worker.getBlockPos(),
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, net.minecraft.sound.SoundCategory.HOSTILE,
                com.chaosstream.util.SoundMix.v(0.7f), 1.0f);
        }
    }

    /**
     * Öffnet Eisentüren im kleinen Radius um den NPC.
     * Türen direkt am Pfad übernimmt AutoOpenIronDoorGoal - dieser Scan ist nur der Notnagel
     * beim Kampf-Start (vorher: 2205-Block-Scan bei jedem Start UND jedem Pfad-Fehlversuch).
     */
    static void openNearbyIronDoors(CustomWorkerEntity worker) {
        BlockPos npcPos = worker.getBlockPos();
        ServerWorld world = (ServerWorld) worker.getWorld();

        for (int x = -DOOR_SEARCH_RADIUS; x <= DOOR_SEARCH_RADIUS; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -DOOR_SEARCH_RADIUS; z <= DOOR_SEARCH_RADIUS; z++) {
                    BlockPos checkPos = npcPos.add(x, y, z);
                    BlockState state = world.getBlockState(checkPos);

                    if (state.isOf(Blocks.IRON_DOOR) && !state.get(DoorBlock.OPEN)) {
                        world.setBlockState(checkPos, state.with(DoorBlock.OPEN, true));
                        LOGGER.debug("[CombatGoals] NPC {} - Öffne Eisentür an {}",
                            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                            checkPos);
                    }
                }
            }
        }
    }

    /**
     * KAMPF-GOAL: Greife feindliche Mobs an (alle Klassen in der Nacht)
     *
     * - HP-Check: Nicht angreifen wenn HP < 30% (FleeToSafetyGoal übernimmt), außer Selbstverteidigung am Core
     * - Zielwahl per Bewertung ({@link TargetScoring}): Distanz, Core-Nähe, Bedrohung, Rest-HP, Anti-Zerg
     * - Laufender Kampf: alle 1 s Prüfung auf deutlich besseres Ziel (Hysterese)
     * - Nahkämpfer fangen Gegner auf der Core-Seite ab, Stuck-Erkennung beim Verfolgen
     */
    public static class AttackHostileMobsGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final NPCClass npcClass;
        private HostileEntity target;
        private int attackCooldown = 0;
        private static final int ATTACK_INTERVAL = 20; // 1 Sekunde
        private static final double ATTACK_RANGE = 3.0; // Melee-Range
        private static final double DETECTION_RANGE = 20.0;
        private static final double LOW_HP_RANGE = 6.0;

        // PERFORMANCE: Update-Intervall für canStart() Check
        private int updateTicks = UPDATE_INTERVAL; // WICHTIG: Start bei UPDATE_INTERVAL, nicht 0!
        private static final int UPDATE_INTERVAL = 10; // Nur alle 10 Ticks (0.5 Sek) checken

        // Ziel-Neubewertung im laufenden Kampf
        private int retargetTicks = 0;
        private static final int RETARGET_INTERVAL = 20; // 1 Sekunde

        // Neu-Pathen wenn Ziel sich deutlich bewegt
        private int repathTicks = 0;
        private Vec3d lastPathTargetPos = null;

        // ANTI-FREEZE: Zähle fehlgeschlagene Pathfinding-Versuche
        private int failedPathAttempts = 0;
        private static final int MAX_FAILED_PATH_ATTEMPTS = 10; // Nach 10 Fehlversuchen → Goal abbrechen

        private final StuckDetector stuckDetector = new StuckDetector();

        // Tür-Scan-Cooldown (verhindert wiederholte Block-Scans)
        private long lastDoorScanTime = Long.MIN_VALUE;

        public AttackHostileMobsGoal(CustomWorkerEntity worker, NPCClass npcClass) {
            this.worker = worker;
            this.npcClass = npcClass;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.TARGET));
        }

        private boolean isLowHP() {
            return worker.getHealth() / worker.getMaxHealth() < FLEE_HP_THRESHOLD;
        }

        @Override
        public boolean canStart() {
            // PERFORMANCE: Nur alle UPDATE_INTERVAL Ticks checken (statt jedes Tick!)
            if (updateTicks < UPDATE_INTERVAL) {
                updateTicks++;
                return false;
            }
            updateTicks = 0; // Reset für nächsten Zyklus

            // Cooldown check
            if (attackCooldown > 0) {
                return false;
            }

            boolean lowHP = isLowHP();
            // Wenn HP niedrig ist, darf nur gekämpft werden wenn wir am Core sind (Selbstverteidigung)
            if (lowHP && !isNearCore(6.0)) {
                target = null;
                return false;
            }

            List<HostileEntity> candidates = findCandidates(lowHP ? LOW_HP_RANGE : DETECTION_RANGE);
            target = candidates.isEmpty() ? null : TargetScoring.selectBest(worker,
                TargetScoring.filterAvailable(candidates, null), TargetScoring.corePosOrNull(), null);

            if (target != null && target.isAlive()) {
                LOGGER.debug("[AttackGoal] {} {} - Target gefunden: {} (Dist: {}, LowHP: {})",
                    lowHP ? "DEFENSE" : "ATTACK",
                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString(),
                    String.format("%.1f", Math.sqrt(worker.squaredDistanceTo(target))),
                    lowHP);
                return true;
            }
            target = null;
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
         * Kandidaten im Radius (aus dem zentralen Gegner-Cache, inkl. Höhen-Filter)
         */
        private List<HostileEntity> findCandidates(double range) {
            return HostileCache.queryRadius(worker.getWorld(), worker.getPos(), range,
                entity -> TargetingUtils.isTargetWithinVerticalRange(worker, entity, 5.0));
        }

        @Override
        public boolean shouldContinue() {
            if (target == null || !target.isAlive()) {
                return false;
            }

            double distanceSq = worker.squaredDistanceTo(target);

            if (isLowHP()) {
                // Wenn HP niedrig, brich ab wenn Target > 6 Blöcke weg ODER wir zu weit vom Core sind
                if (distanceSq > 7.0 * 7.0) return false; // 7 statt 6 als kleiner Puffer
                if (!isNearCore(8.0)) return false; // Nicht zu weit weg locken lassen
            } else {
                if (distanceSq > DETECTION_RANGE * DETECTION_RANGE) {
                    return false;
                }
            }

            // Follower-Check - kehre zurück wenn Owner zu weit weg
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());
            if (npcWorker != null && npcWorker.isFollowing()) {
                net.minecraft.server.network.ServerPlayerEntity owner = getOwnerPlayer(npcWorker);
                if (owner != null) {
                    double ownerDistance = worker.squaredDistanceTo(owner);
                    // Wenn Owner >30 Blöcke weg → breche Kampf ab
                    if (ownerDistance > 30 * 30) {
                        LOGGER.debug("[AttackGoal] Owner zu weit weg ({} Blöcke) - breche Kampf ab",
                            String.format("%.1f", Math.sqrt(ownerDistance)));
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
            failedPathAttempts = 0;
            retargetTicks = 0;
            repathTicks = 0;
            lastPathTargetPos = null;
            stuckDetector.reset();

            if (target != null) {
                // Anti-Zerg: Registrierung erst beim Goal-Start (nicht in canStart - das leakte Counts)
                registerAsAttacker(target);
                speakCombat(worker);

                worker.getLookControl().lookAt(target, 30.0f, 30.0f);

                // Öffne Eisentüren im kleinen Radius (mit Cooldown, statt 2205-Block-Scan)
                maybeOpenDoors();

                LOGGER.debug("[AttackGoal] NPC {} - Startet Angriff auf {}",
                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString());
            }
        }

        /**
         * Tür-Scan mit Cooldown - max. 1x alle DOOR_SCAN_COOLDOWN Ticks
         */
        private void maybeOpenDoors() {
            long now = worker.getWorld().getTime();
            if (now - lastDoorScanTime < DOOR_SCAN_COOLDOWN) return;
            lastDoorScanTime = now;
            openNearbyIronDoors(worker);
        }

        /**
         * Alle RETARGET_INTERVAL Ticks: deutlich besseres Ziel? → wechseln (Anti-Zerg umhängen)
         */
        private void maybeRetarget() {
            if (++retargetTicks < RETARGET_INTERVAL) return;
            retargetTicks = 0;
            HostileEntity better = switchIfBetter(worker, target,
                findCandidates(isLowHP() ? LOW_HP_RANGE : DETECTION_RANGE));
            if (better != null) {
                target = better;
                failedPathAttempts = 0;
                lastPathTargetPos = null;
                stuckDetector.reset();
                worker.getNavigation().stop();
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

            maybeRetarget();

            // Schaue Ziel an
            worker.getLookControl().lookAt(target, 30.0f, 30.0f);

            double distanceToTarget = worker.squaredDistanceTo(target);

            // In Angriffsreichweite?
            if (distanceToTarget <= ATTACK_RANGE * ATTACK_RANGE) {
                worker.getNavigation().stop();
                stuckDetector.reset();

                // Greife an! (gemeinsame Stat-Pipeline: Klassen-Schaden → STR → Crit → Buff)
                if (attackCooldown == 0) {
                    performMeleeAttack(worker, npcClass, target);
                    attackCooldown = ATTACK_INTERVAL;
                }
            } else {
                // Verfolge Ziel - neu pathen wenn Navigation fertig ODER Ziel sich deutlich bewegt hat
                repathTicks++;
                boolean targetMoved = repathTicks >= 10 && lastPathTargetPos != null
                    && target.getPos().squaredDistanceTo(lastPathTargetPos) > 4.0;
                if (worker.getNavigation().isIdle() || !worker.getNavigation().isFollowingPath() || targetMoved) {
                    repathTicks = 0;
                    lastPathTargetPos = target.getPos();
                    boolean pathStarted = startChase(worker, target, 1.0);

                    if (!pathStarted) {
                        failedPathAttempts++;
                        LOGGER.debug("[AttackGoal] NPC {} - KEIN PATH gefunden zu {} (Versuch {}/{})",
                            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                            target.getType().getName().getString(),
                            failedPathAttempts, MAX_FAILED_PATH_ATTEMPTS);

                        // ANTI-FREEZE: Nach X Fehlversuchen → Goal abbrechen und neues Target suchen
                        if (failedPathAttempts >= MAX_FAILED_PATH_ATTEMPTS) {
                            LOGGER.warn("[AttackGoal] NPC {} - ANTI-FREEZE: Zu viele Pathfinding-Fehler, breche Goal ab!",
                                worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
                            stop();
                            return;
                        }

                        // Türen öffnen kann helfen - aber nur mit Cooldown (kein Scan pro Fehlversuch mehr)
                        maybeOpenDoors();
                    } else {
                        failedPathAttempts = 0;
                    }
                }

                // Stuck-Erkennung: läuft, kommt aber nicht voran
                switch (stuckDetector.tick(worker)) {
                    case REPATH -> {
                        maybeOpenDoors();
                        worker.getNavigation().stop();
                        startChase(worker, target, 1.0);
                        lastPathTargetPos = target.getPos();
                    }
                    case UNSTUCK -> {
                        StuckDetector.unstuck(worker, target.getPos());
                        lastPathTargetPos = null;
                    }
                    default -> { }
                }
            }

            // Cooldown reduzieren
            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            // De-registriere als Angreifer (target danach null → kein doppeltes Unregister bei zweitem stop())
            if (target != null) {
                unregisterAsAttacker(target);
            }

            target = null;
            worker.getNavigation().stop();
            // KRITISCH: Setze updateTicks auf UPDATE_INTERVAL damit canStart() SOFORT wieder prüft!
            updateTicks = UPDATE_INTERVAL;
            // FIX: Reset attackCooldown um Deadlock zu verhindern (canStart() blockiert sonst ewig)
            attackCooldown = 0;
            failedPathAttempts = 0;
            retargetTicks = 0;
            repathTicks = 0;
            lastPathTargetPos = null;
            stuckDetector.reset();
        }
    }

    /**
     * CORE-VERTEIDIGUNG-GOAL: Greife Mobs in der Nähe des Village Core an (bewertete Zielwahl)
     */
    public static class DefendCoreGoal extends Goal {
        private final CustomWorkerEntity worker;
        private final NPCClass npcClass;
        private HostileEntity target;
        private static final double CORE_DEFEND_RADIUS = 30.0;
        private static final double ATTACK_RANGE = 3.0;
        private int attackCooldown = 0;
        private static final int ATTACK_INTERVAL = 20;

        // PERFORMANCE: Update-Intervall
        private int updateTicks = UPDATE_INTERVAL;
        private static final int UPDATE_INTERVAL = 10;

        // Ziel-Neubewertung im laufenden Kampf
        private int retargetTicks = 0;
        private static final int RETARGET_INTERVAL = 20;

        // Neu-Pathen wenn Ziel sich deutlich bewegt
        private int repathTicks = 0;
        private Vec3d lastPathTargetPos = null;

        // ANTI-FREEZE: Zähle fehlgeschlagene Pathfinding-Versuche
        private int failedPathAttempts = 0;
        private static final int MAX_FAILED_PATH_ATTEMPTS = 10;

        private final StuckDetector stuckDetector = new StuckDetector();

        // Tür-Scan-Cooldown
        private long lastDoorScanTime = Long.MIN_VALUE;

        public DefendCoreGoal(CustomWorkerEntity worker, NPCClass npcClass) {
            this.worker = worker;
            this.npcClass = npcClass;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.TARGET));
        }

        private boolean isLowHP() {
            return worker.getHealth() / worker.getMaxHealth() < FLEE_HP_THRESHOLD;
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

            boolean lowHP = isLowHP();
            // Wenn HP niedrig, darf nur gekämpft werden wenn wir bereits nah am Core sind (Selbstverteidigung)
            if (lowHP && !isNearCore(6.0)) {
                target = null;
                return false;
            }

            BlockPos corePos = villageManager.getVillageCorePos();
            List<HostileEntity> candidates = findCandidates(corePos, lowHP);
            target = candidates.isEmpty() ? null : TargetScoring.selectBest(worker,
                TargetScoring.filterAvailable(candidates, null), corePos, null);

            if (target != null && target.isAlive()) {
                LOGGER.debug("[DefendCoreGoal] {} {} - CORE BEDROHT! Mob {} in {} Blöcken vom Core",
                    lowHP ? "DEFENSE" : "NORMAL",
                    worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                    target.getType().getName().getString(),
                    String.format("%.1f", Math.sqrt(target.getBlockPos().getSquaredDistance(corePos))));
                return true;
            }
            target = null;
            return false;
        }

        private boolean isNearCore(double range) {
            VillageManager vm = ChaosMod.getVillageManager();
            if (!vm.hasVillageCore()) return false;
            return worker.squaredDistanceTo(vm.getVillageCorePos().getX() + 0.5,
                                          vm.getVillageCorePos().getY(),
                                          vm.getVillageCorePos().getZ() + 0.5) <= range * range;
        }

        /**
         * Kandidaten in Core-Nähe (gleiche Filter wie shouldContinue, damit ein Zielwechsel nicht sofort abbricht)
         */
        private List<HostileEntity> findCandidates(BlockPos corePos, boolean lowHP) {
            Box searchBox = new Box(corePos).expand(CORE_DEFEND_RADIUS);
            return HostileCache.query(worker.getWorld(), searchBox, entity ->
                TargetingUtils.isVerticalDistanceValid(corePos.getY(), entity.getY(), 5.0)
                    && entity.getBlockPos().isWithinDistance(corePos, CORE_DEFEND_RADIUS)
                    && (!lowHP || worker.squaredDistanceTo(entity) <= 6.0 * 6.0));
        }

        @Override
        public boolean shouldContinue() {
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (!villageManager.hasVillageCore()) return false;

            if (isLowHP()) {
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
            retargetTicks = 0;
            repathTicks = 0;
            lastPathTargetPos = null;
            stuckDetector.reset();
            if (target != null) {
                // Anti-Zerg: Registrierung erst beim Goal-Start
                registerAsAttacker(target);
                speakCombat(worker);

                // Öffne Türen im kleinen Radius (mit Cooldown)
                maybeOpenDoors();
                startChase(worker, target, 1.2); // Schneller zu Core-Bedrohungen
                lastPathTargetPos = target.getPos();
            }
        }

        /**
         * Tür-Scan mit Cooldown - max. 1x alle DOOR_SCAN_COOLDOWN Ticks
         */
        private void maybeOpenDoors() {
            long now = worker.getWorld().getTime();
            if (now - lastDoorScanTime < DOOR_SCAN_COOLDOWN) return;
            lastDoorScanTime = now;
            openNearbyIronDoors(worker);
        }

        /**
         * Alle RETARGET_INTERVAL Ticks: deutlich besseres Ziel am Core? → wechseln
         */
        private void maybeRetarget() {
            if (++retargetTicks < RETARGET_INTERVAL) return;
            retargetTicks = 0;
            BlockPos corePos = TargetScoring.corePosOrNull();
            if (corePos == null) return;
            HostileEntity better = switchIfBetter(worker, target, findCandidates(corePos, isLowHP()));
            if (better != null) {
                target = better;
                failedPathAttempts = 0;
                lastPathTargetPos = null;
                stuckDetector.reset();
                worker.getNavigation().stop();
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

            maybeRetarget();

            worker.getLookControl().lookAt(target, 30.0f, 30.0f);

            // In Angriffsreichweite?
            if (worker.squaredDistanceTo(target) <= ATTACK_RANGE * ATTACK_RANGE) {
                worker.getNavigation().stop();
                stuckDetector.reset();
                failedPathAttempts = 0; // Reset wenn in Reichweite

                if (attackCooldown == 0) {
                    // Gemeinsame Stat-Pipeline (Klassen-Schaden → STR → Crit → Buff)
                    performMeleeAttack(worker, npcClass, target);
                    attackCooldown = ATTACK_INTERVAL;
                }
            } else {
                repathTicks++;
                boolean targetMoved = repathTicks >= 10 && lastPathTargetPos != null
                    && target.getPos().squaredDistanceTo(lastPathTargetPos) > 4.0;
                if (worker.getNavigation().isIdle() || !worker.getNavigation().isFollowingPath() || targetMoved) {
                    repathTicks = 0;
                    lastPathTargetPos = target.getPos();
                    boolean pathStarted = startChase(worker, target, 1.2);

                    if (!pathStarted) {
                        failedPathAttempts++;
                        LOGGER.debug("[DefendCore] NPC {} - KEIN PATH gefunden (Versuch {}/{})",
                            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown",
                            failedPathAttempts, MAX_FAILED_PATH_ATTEMPTS);

                        if (failedPathAttempts >= MAX_FAILED_PATH_ATTEMPTS) {
                            LOGGER.warn("[DefendCore] NPC {} - ANTI-FREEZE: Breche Goal ab!",
                                worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
                            stop();
                            return;
                        }
                        maybeOpenDoors();
                    } else {
                        failedPathAttempts = 0;
                    }
                }

                switch (stuckDetector.tick(worker)) {
                    case REPATH -> {
                        maybeOpenDoors();
                        worker.getNavigation().stop();
                        startChase(worker, target, 1.2);
                        lastPathTargetPos = target.getPos();
                    }
                    case UNSTUCK -> {
                        StuckDetector.unstuck(worker, target.getPos());
                        lastPathTargetPos = null;
                    }
                    default -> { }
                }
            }

            if (attackCooldown > 0) {
                attackCooldown--;
            }
        }

        @Override
        public void stop() {
            // Anti-Zerg: De-registriere als Angreifer
            if (target != null) {
                unregisterAsAttacker(target);
            }

            target = null;
            worker.getNavigation().stop();
            // KRITISCH: Setze updateTicks auf UPDATE_INTERVAL damit canStart() SOFORT wieder prüft!
            updateTicks = UPDATE_INTERVAL;
            // FIX: Reset attackCooldown um Deadlock zu verhindern (canStart() blockiert sonst ewig)
            attackCooldown = 0;
            failedPathAttempts = 0;
            retargetTicks = 0;
            repathTicks = 0;
            lastPathTargetPos = null;
            stuckDetector.reset();
        }
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        targetAssignments.clear();
    }
}
