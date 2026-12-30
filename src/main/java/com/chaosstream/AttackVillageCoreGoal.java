package com.chaosstream;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.enemy.WaveTactics;
import com.chaosstream.npc.entity.CustomWorkerEntity;

import java.util.EnumSet;
import java.util.List;

/**
 * Custom AI Goal that makes mobs navigate toward a village core block.
 *
 * Verhalten:
 * - Mit Core: Läuft zum Core, greift unterwegs Bedrohungen an (gewichtetes Targeting).
 * - Ohne Core (Fallback): Jagt die nächste Bedrohung (Worker/Spieler) in Reichweite.
 * - Belagerung: Kommt der Mob auf dem Weg zum Core nicht voran, greift er den
 *   blockierenden Wall-Block an (Crack-Partikel, bricht nach mehreren Schlägen).
 *
 * Threat-Gewichtung: Eigener Angreifer > Healer/Builder-NPCs > andere Worker > Spieler/Villager.
 */
public class AttackVillageCoreGoal extends Goal {
    private static final TagKey<Block> WALL_BLOCKS =
        TagKey.of(RegistryKeys.BLOCK, new Identifier("chaosstream", "wall_blocks"));

    private final MobEntity mob;
    private final BlockPos corePos;  // null = Fallback-Modus (kein Core gesetzt)
    private LivingEntity currentTarget;
    private int updatePathTimer;
    private int attackCooldown;
    private int fallbackScanCooldown;

    // Wellen-Regie (WaveTactics): Epoche erkennt Umleitung/Teleport, danach Bedrohungen kurz ignorieren
    private int lastTacticsEpoch = Integer.MIN_VALUE;
    private int threatIgnoreTicks;
    private static final int THREAT_IGNORE_AFTER_REROUTE = 200; // 10 s

    // Belagerungs-Fallback (Stuck-Detection + Wandangriff)
    private Vec3d lastPathPos;
    private int stuckCounter;
    private BlockPos targetWallBlock;
    private int wallHits;

    // Wachturm-Targeting: sobald der Weg zum Core frei ist, kann ein näherer Wachturm
    // zum bevorzugten Bewegungsziel werden (siehe resolveMoveTarget)
    private Watchtower targetWatchtower;
    private static final double WATCHTOWER_SIEGE_RANGE_SQ = 150.0 * 150.0;

    private static final double CORE_REACH_DISTANCE = 3.0;
    private static final double ENTITY_DETECTION_RANGE = 12.0;
    private static final double ATTACK_REACH = 2.5;
    private static final int PATH_UPDATE_INTERVAL = 20; // Update path every 20 ticks (1 second)
    private static final int ATTACK_COOLDOWN_TICKS = 20; // 1 second between attacks
    private static final int STUCK_THRESHOLD = 3;        // Pfad-Updates ohne Fortschritt bis Wandangriff
    private static final int WALL_BREAK_HITS = 5;        // Schläge bis Wall-Block bricht
    private static final int BRUTE_WALL_BREAK_HITS = 2;  // Belagerungs-Brute bricht Wände deutlich schneller

    public AttackVillageCoreGoal(MobEntity mob, BlockPos corePos) {
        this.mob = mob;
        this.corePos = corePos;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (corePos != null) {
            double distanceToCore = mob.getPos().distanceTo(corePos.toCenterPos());

            // Don't start if already at core
            if (distanceToCore <= CORE_REACH_DISTANCE) return false;

            // Start if within reasonable range (200 blocks)
            return distanceToCore < 200.0;
        }

        // Fallback ohne Core: Starte nur wenn Bedrohung in Reichweite (throttled Scan)
        if (--fallbackScanCooldown > 0) return false;
        fallbackScanCooldown = PATH_UPDATE_INTERVAL;
        this.currentTarget = findNearestThreat();
        return this.currentTarget != null;
    }

    @Override
    public boolean shouldContinue() {
        if (!mob.isAlive()) return false;
        if (corePos != null) return true;

        // Fallback-Modus: Weiter solange Ziel lebt und in erweiterter Reichweite ist
        return currentTarget != null && currentTarget.isAlive()
            && mob.squaredDistanceTo(currentTarget) < (ENTITY_DETECTION_RANGE * 2) * (ENTITY_DETECTION_RANGE * 2);
    }

    @Override
    public void start() {
        this.updatePathTimer = 0;
        this.lastPathPos = mob.getPos();
        this.stuckCounter = 0;
        this.targetWallBlock = null;
        this.wallHits = 0;
        this.targetWatchtower = null;
        if (corePos != null) {
            this.currentTarget = null;
        }
    }

    @Override
    public void stop() {
        this.currentTarget = null;
        this.targetWallBlock = null;
        this.targetWatchtower = null;
        this.wallHits = 0;
        this.stuckCounter = 0;
        this.lastPathPos = null;
        this.attackCooldown = 0;
        this.updatePathTimer = 0;
        this.fallbackScanCooldown = 0;
        this.threatIgnoreTicks = 0;
        this.lastTacticsEpoch = Integer.MIN_VALUE;
        this.mob.setTarget(null);
    }

    @Override
    public void tick() {
        // Update path periodically
        this.updatePathTimer--;
        this.attackCooldown--;
        if (this.threatIgnoreTicks > 0) this.threatIgnoreTicks--;

        if (this.updatePathTimer <= 0) {
            this.updatePathTimer = PATH_UPDATE_INTERVAL;
            syncTacticsEpoch();

            // Check for nearby threats (Worker, Spieler, Villager - gewichtet).
            // Nach Umleitung/Teleport nur noch auf direkte Angreifer reagieren (sonst Endlosschleife
            // vor einem unerreichbaren Ziel hinter der Mauer)
            LivingEntity nearestThreat = threatIgnoreTicks > 0 ? currentAttackerThreat() : findNearestThreat();

            // Jäger-Rolle: größere Reichweite (Worker/Spieler), sonst Core (siehe WaveTactics)
            if (nearestThreat == null && corePos != null) {
                nearestThreat = WaveTactics.findHuntTarget(mob);
            }

            if (nearestThreat != null && nearestThreat.isAlive()) {
                // Attack threat if in range
                this.currentTarget = nearestThreat;
                this.mob.setTarget(nearestThreat);
                this.mob.getNavigation().startMovingTo(nearestThreat, 1.0);
                resetStuckDetection();
            } else if (corePos != null) {
                // No threats nearby - move toward core
                this.currentTarget = null;
                this.mob.setTarget(null);

                if (this.targetWallBlock == null) {
                    moveTowardObjective();
                } else {
                    // Belagerungs-Modus: Zum blockierenden Wall-Block laufen
                    this.mob.getNavigation().startMovingTo(
                        targetWallBlock.getX() + 0.5, targetWallBlock.getY(), targetWallBlock.getZ() + 0.5, 1.0);
                }
            } else {
                // Fallback-Modus ohne Ziel → Goal via shouldContinue beenden
                this.currentTarget = null;
            }
        }

        // Look at current target (core or threat)
        if (this.currentTarget != null && this.currentTarget.isAlive()) {
            this.mob.getLookControl().lookAt(this.currentTarget, 30.0F, 30.0F);

            // Attack if close enough
            double distanceToTarget = this.mob.squaredDistanceTo(this.currentTarget);
            if (distanceToTarget <= ATTACK_REACH * ATTACK_REACH && attackCooldown <= 0) {
                performAttack(this.currentTarget);
                attackCooldown = ATTACK_COOLDOWN_TICKS;
            }
        } else if (this.targetWallBlock != null) {
            tickWallAttack();
        } else if (corePos != null) {
            BlockPos lookTarget = targetWatchtower != null ? targetWatchtower.getPosition() : corePos;
            this.mob.getLookControl().lookAt(Vec3d.ofCenter(lookTarget));
        }
    }

    /**
     * Prüft, ob WaveTactics den Mob umgeleitet/teleportiert hat, und verwirft dann den alten
     * Goal-Zustand (Wandziel, Bedrohung, Stuck-Zähler).
     */
    private void syncTacticsEpoch() {
        int epoch = WaveTactics.getEpoch(mob);
        if (epoch == lastTacticsEpoch) return;
        boolean changed = lastTacticsEpoch != Integer.MIN_VALUE;
        lastTacticsEpoch = epoch;
        if (!changed) return;
        resetStuckDetection();
        this.currentTarget = null;
        this.mob.setTarget(null);
        this.threatIgnoreTicks = THREAT_IGNORE_AFTER_REROUTE;
    }

    /** Nur wer den Mob gerade angreift (in Reichweite), gilt während der Ignorier-Phase als Bedrohung. */
    private LivingEntity currentAttackerThreat() {
        LivingEntity attacker = mob.getAttacker();
        if (attacker != null && attacker.isAlive() && isValidThreat(attacker)
            && mob.squaredDistanceTo(attacker) < ENTITY_DETECTION_RANGE * ENTITY_DETECTION_RANGE) {
            return attacker;
        }
        return null;
    }

    /**
     * Bewegung ohne Bedrohung: taktisches Ziel aus WaveTactics (Sammeln, Formation, Flanke,
     * Umleitung, Mauer-Schwachstelle), sonst altes Verhalten (Core/Wachturm per resolveMoveTarget).
     */
    private void moveTowardObjective() {
        WaveTactics.Destination dest = WaveTactics.resolveDestination(mob, corePos);
        if (dest != null) {
            targetWatchtower = null;
            Vec3d pos = dest.pos();
            WaveTactics.noteDestination(mob, pos);
            if (dest.hold()) {
                // Sammelpunkt/Formationsplatz erreicht: stehen bleiben, Richtung Core schauen
                this.mob.getNavigation().stop();
                resetStuckDetection();
                return;
            }
            this.mob.getNavigation().startMovingTo(pos.x, pos.y, pos.z, dest.speed());
            if (dest.allowSiege()) {
                updateStuckDetection(BlockPos.ofFloored(pos));
            } else {
                resetStuckDetection();
            }
            return;
        }

        BlockPos moveTarget = resolveMoveTarget();
        WaveTactics.noteDestination(mob, Vec3d.ofCenter(moveTarget));
        this.mob.getNavigation().startMovingTo(moveTarget.getX(), moveTarget.getY(), moveTarget.getZ(),
            WaveTactics.coreSpeed(mob));
        updateStuckDetection(moveTarget);
    }

    /**
     * Entscheidet das Bewegungsziel: bleibt der Core solange der Weg dahin durch einen
     * Wall-Block blockiert ist (dann greift die bestehende Belagerungs-Logik unverändert).
     * Ist der Weg frei, kann ein näherer, ebenfalls frei erreichbarer Wachturm bevorzugt werden.
     */
    private BlockPos resolveMoveTarget() {
        if (corePos == null) return null;

        if (findBlockingWallBlock(corePos) != null) {
            targetWatchtower = null;
            return corePos;
        }

        WatchtowerManager watchtowerManager = ChaosMod.getWatchtowerManager();
        Watchtower nearestWatchtower = (watchtowerManager != null)
            ? watchtowerManager.findNearest(mob.getPos(), WATCHTOWER_SIEGE_RANGE_SQ)
            : null;

        if (nearestWatchtower == null || findBlockingWallBlock(nearestWatchtower.getPosition()) != null) {
            targetWatchtower = null;
            return corePos;
        }

        boolean closerThanCore = mob.squaredDistanceTo(Vec3d.ofCenter(nearestWatchtower.getPosition()))
            < mob.getPos().squaredDistanceTo(corePos.toCenterPos());

        targetWatchtower = closerThanCore ? nearestWatchtower : null;
        return closerThanCore ? nearestWatchtower.getPosition() : corePos;
    }

    // ==================== BELAGERUNGS-FALLBACK ====================

    private void resetStuckDetection() {
        this.stuckCounter = 0;
        this.lastPathPos = mob.getPos();
        this.targetWallBlock = null;
        this.wallHits = 0;
    }

    /**
     * Prüft ob der Mob auf dem Weg zum Core Fortschritt macht.
     * Nach STUCK_THRESHOLD Pfad-Updates ohne Bewegung: Suche blockierenden Wall-Block.
     */
    private void updateStuckDetection(BlockPos dest) {
        Vec3d currentPos = mob.getPos();
        if (lastPathPos != null && currentPos.squaredDistanceTo(lastPathPos) < 1.0) {
            stuckCounter++;
        } else {
            stuckCounter = 0;
        }
        lastPathPos = currentPos;

        if (stuckCounter >= STUCK_THRESHOLD) {
            targetWallBlock = findBlockingWallBlock(dest);
            wallHits = 0;
            stuckCounter = 0;
        }
    }

    /**
     * Greift den blockierenden Wall-Block an (nur wenn nah genug).
     * Bricht den Block nach WALL_BREAK_HITS Schlägen.
     */
    private void tickWallAttack() {
        // Block noch valide?
        if (!isWallBlock(targetWallBlock)) {
            targetWallBlock = null;
            wallHits = 0;
            return;
        }

        this.mob.getLookControl().lookAt(Vec3d.ofCenter(targetWallBlock));

        double distSq = mob.squaredDistanceTo(Vec3d.ofCenter(targetWallBlock));
        if (distSq <= ATTACK_REACH * ATTACK_REACH && attackCooldown <= 0) {
            attackCooldown = ATTACK_COOLDOWN_TICKS;
            wallHits++;
            WaveTactics.markBusy(mob);
            mob.swingHand(net.minecraft.util.Hand.MAIN_HAND);

            if (mob.getWorld() instanceof ServerWorld serverWorld) {
                // Crack-Partikel + Schlag-Sound
                BlockState state = serverWorld.getBlockState(targetWallBlock);
                serverWorld.spawnParticles(
                    new net.minecraft.particle.BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                    targetWallBlock.getX() + 0.5, targetWallBlock.getY() + 0.5, targetWallBlock.getZ() + 0.5,
                    10, 0.3, 0.3, 0.3, 0.05);
                serverWorld.playSound(null, targetWallBlock, SoundEvents.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR,
                    SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(0.8f), 0.9f);

                int breakThreshold = mob.getCommandTags().contains("chaos_brute")
                    ? BRUTE_WALL_BREAK_HITS : WALL_BREAK_HITS;
                if (wallHits >= breakThreshold) {
                    serverWorld.breakBlock(targetWallBlock, false);
                    targetWallBlock = null;
                    wallHits = 0;
                }
            }
        }
    }

    /**
     * Raycast Richtung dest: Findet den ersten Wall-Block im Weg (analog SapperBreachGoal).
     */
    private BlockPos findBlockingWallBlock(BlockPos dest) {
        if (dest == null) return null;

        Vec3d start = new Vec3d(mob.getX(), mob.getEyeY(), mob.getZ());
        Vec3d end = dest.toCenterPos();

        BlockHitResult hit = mob.getWorld().raycast(new RaycastContext(
            start, end,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            mob
        ));

        if (hit.getType() != HitResult.Type.BLOCK) return null;

        BlockPos pos = hit.getBlockPos();
        return isWallBlock(pos) ? pos : null;
    }

    private boolean isWallBlock(BlockPos pos) {
        return pos != null && mob.getWorld().getBlockState(pos).isIn(WALL_BLOCKS);
    }

    // ==================== KAMPF & TARGETING ====================

    /**
     * Führt einen Angriff auf das Ziel aus
     */
    private void performAttack(LivingEntity target) {
        // Nutze tryAttack wenn verfügbar (standard mob attack)
        this.mob.tryAttack(target);

        // Schwing-Animation
        this.mob.swingHand(net.minecraft.util.Hand.MAIN_HAND);

        // Affix-Hook: SHADOWY-Tarnung fällt beim ersten Angriff
        MobAffixManager.onMobAttack(this.mob);

        // Wellen-Regie: Kampf pausiert die Anti-Stuck-Erkennung
        WaveTactics.markBusy(this.mob);
    }

    /**
     * Findet die beste Bedrohung mit EINEM konsolidierten Scan (statt 3 separaten).
     *
     * Gewichtung (niedrigerer Score = höhere Priorität):
     * - Wer den Mob gerade angreift: x0.2
     * - Healer/Builder-NPCs: x0.5 (Supporter ausschalten = taktische Tiefe)
     * - Andere Worker-NPCs: x0.75
     * - Spieler/Villager: x1.0
     */
    private LivingEntity findNearestThreat() {
        List<LivingEntity> candidates = this.mob.getWorld().getEntitiesByClass(
            LivingEntity.class,
            this.mob.getBoundingBox().expand(ENTITY_DETECTION_RANGE),
            entity -> entity.isAlive() && isValidThreat(entity)
        );

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (LivingEntity candidate : candidates) {
            double score = this.mob.squaredDistanceTo(candidate) * getThreatWeight(candidate);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }

        return best;
    }

    private boolean isValidThreat(LivingEntity entity) {
        if (entity instanceof VillagerEntity || entity instanceof CustomWorkerEntity) {
            return true;
        }
        if (entity instanceof PlayerEntity player) {
            return !player.isCreative() && !player.isSpectator();
        }
        return false;
    }

    private double getThreatWeight(LivingEntity entity) {
        // Höchste Priorität: Wer greift MICH an?
        if (mob.getAttacker() == entity) {
            return 0.2;
        }

        if (entity instanceof CustomWorkerEntity workerEntity) {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByEntityUUID(workerEntity.getUuid());
            if (worker != null) {
                NPCClass npcClass = worker.getNpcClass();
                if (!npcClass.fightsAtNight()) {
                    return 0.5;
                }
            }
            return 0.75;
        }

        return 1.0;
    }
}
