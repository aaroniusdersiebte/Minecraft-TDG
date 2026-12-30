package com.chaosstream;

import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.baseupgrade.WallTier;
import com.chaosstream.enemy.WaveTactics;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;

/**
 * Rammbock-Goal: läuft wie AttackVillageCoreGoal/SapperBreachGoal per Raycast auf einen
 * blockierenden Wall-Block zu, bricht ihn aber nur bei Stone/Iron-Tier per Melee-Schlägen.
 * Bei Obsidian-Tier wird der Mob stattdessen zurückgestoßen und versucht es nach einem
 * Cooldown erneut (kein permanenter Stopp, aber Obsidian macht ihn faktisch wirkungslos).
 */
public class RammbockBreachGoal extends Goal {
    private static final TagKey<Block> WALL_BLOCKS =
        TagKey.of(RegistryKeys.BLOCK, new Identifier("chaosstream", "wall_blocks"));

    private static final int PATH_UPDATE_INTERVAL = 20;
    private static final double CORE_MAX_DISTANCE = 200.0;
    private static final double ATTACK_REACH = 3.0;
    private static final int ATTACK_COOLDOWN_TICKS = 20;

    private static final int WALL_BREAK_HITS_STONE = 2;
    private static final int WALL_BREAK_HITS_IRON = 4;
    private static final int STAGGER_COOLDOWN_TICKS = 60;
    private static final double STAGGER_KNOCKBACK = 0.8;

    private final MobEntity mob;
    private final BlockPos corePos;
    private BlockPos targetWall;
    private int updatePathTimer;
    private int attackCooldown;
    private int staggerCooldown;
    private int wallHits;

    public RammbockBreachGoal(MobEntity mob, BlockPos corePos) {
        this.mob = mob;
        this.corePos = corePos;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (corePos == null || !mob.isAlive()) return false;
        if (mob.getPos().distanceTo(corePos.toCenterPos()) > CORE_MAX_DISTANCE) return false;
        if (!WaveTactics.isReleased(mob)) return false;

        targetWall = findWallBlock();
        return targetWall != null;
    }

    @Override
    public boolean shouldContinue() {
        if (!mob.isAlive()) return false;
        return targetWall != null && isWallBlock(targetWall);
    }

    @Override
    public void start() {
        updatePathTimer = 0;
        staggerCooldown = 0;
        wallHits = 0;
    }

    @Override
    public void stop() {
        targetWall = null;
        wallHits = 0;
        attackCooldown = 0;
        staggerCooldown = 0;
        updatePathTimer = 0;
        mob.setTarget(null);
    }

    @Override
    public void tick() {
        updatePathTimer--;
        attackCooldown--;
        if (staggerCooldown > 0) staggerCooldown--;

        if (updatePathTimer <= 0) {
            updatePathTimer = PATH_UPDATE_INTERVAL;

            if (targetWall == null || !isWallBlock(targetWall)) {
                targetWall = findWallBlock();
                wallHits = 0;
            }

            if (targetWall == null) {
                mob.getNavigation().stop();
                return;
            }

            WaveTactics.noteDestination(mob, Vec3d.ofCenter(targetWall));
            mob.getNavigation().startMovingTo(
                targetWall.getX() + 0.5, targetWall.getY(), targetWall.getZ() + 0.5, 1.0);
        }

        if (targetWall == null) return;

        mob.getLookControl().lookAt(Vec3d.ofCenter(targetWall));

        double distSq = mob.squaredDistanceTo(Vec3d.ofCenter(targetWall));
        if (distSq <= ATTACK_REACH * ATTACK_REACH && attackCooldown <= 0 && staggerCooldown <= 0) {
            attackCooldown = ATTACK_COOLDOWN_TICKS;
            attemptBreach();
        }
    }

    private void attemptBreach() {
        if (!(mob.getWorld() instanceof ServerWorld serverWorld)) return;

        mob.swingHand(Hand.MAIN_HAND);
        WaveTactics.markBusy(mob); // Wandangriff = kein Stillstand fürs Anti-Stuck

        int tierIdx = BaseUpgradeManager.getInstance().getWallTierIndex();
        if (tierIdx == WallTier.OBSIDIAN.getIndex()) {
            applyStagger(serverWorld);
            return;
        }

        BlockState state = serverWorld.getBlockState(targetWall);
        serverWorld.spawnParticles(
            new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
            targetWall.getX() + 0.5, targetWall.getY() + 0.5, targetWall.getZ() + 0.5,
            10, 0.3, 0.3, 0.3, 0.05);
        serverWorld.playSound(null, targetWall, SoundEvents.BLOCK_ANVIL_LAND,
            SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(0.7f), 0.9f);

        wallHits++;
        int threshold = tierIdx == WallTier.IRON.getIndex() ? WALL_BREAK_HITS_IRON : WALL_BREAK_HITS_STONE;
        if (wallHits >= threshold) {
            serverWorld.breakBlock(targetWall, false);
            targetWall = null;
            wallHits = 0;
        }
    }

    private void applyStagger(ServerWorld serverWorld) {
        staggerCooldown = STAGGER_COOLDOWN_TICKS;

        serverWorld.spawnParticles(ParticleTypes.CLOUD,
            mob.getX(), mob.getY() + mob.getHeight() * 0.5, mob.getZ(),
            12, 0.3, 0.3, 0.3, 0.05);
        serverWorld.playSound(null, mob.getBlockPos(), SoundEvents.ENTITY_RAVAGER_STUNNED,
            SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        mob.takeKnockback(STAGGER_KNOCKBACK,
            mob.getX() - targetWall.getX(), mob.getZ() - targetWall.getZ());
    }

    private BlockPos findWallBlock() {
        Vec3d start = new Vec3d(mob.getX(), mob.getEyeY(), mob.getZ());
        // Schwachstelle der Mauer bevorzugen (Lücke aufbrechen), sonst Core
        Vec3d end = WaveTactics.getBreachAim(mob, corePos).toCenterPos();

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
}
