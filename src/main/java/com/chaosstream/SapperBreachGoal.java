package com.chaosstream;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

import com.chaosstream.enemy.WaveTactics;

import java.util.EnumSet;

/**
 * Sapper-Goal: Creeper sucht direkte Blockaden zum Core und sprengt sie.
 */
public class SapperBreachGoal extends Goal {
    private static final TagKey<Block> WALL_BLOCKS =
        TagKey.of(RegistryKeys.BLOCK, new Identifier("chaosstream", "wall_blocks"));
    private static final int PATH_UPDATE_INTERVAL = 20;
    private static final double CORE_MAX_DISTANCE = 200.0;
    private static final double BREACH_DISTANCE = 2.5;
    private static final double FINAL_APPROACH_DISTANCE = 200.0;
    private static final double FINAL_EXPLOSION_RANGE = 6.0;
    private static final double EXPLOSION_DAMAGE_RADIUS = 4.0;
    private static final float EXPLOSION_MAX_DAMAGE = 20.0f;

    private final CreeperEntity creeper;
    private final BlockPos corePos;
    private BlockPos targetWall;
    private Direction targetWallSide;
    private int updatePathTimer;
    private boolean exploded;

    public SapperBreachGoal(CreeperEntity creeper, BlockPos corePos) {
        this.creeper = creeper;
        this.corePos = corePos;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (corePos == null || !creeper.isAlive()) return false;
        if (creeper.getPos().distanceTo(corePos.toCenterPos()) > CORE_MAX_DISTANCE) return false;
        // Wellen-Regie: erst nach der Sammelphase der Gruppe vorrücken
        if (!WaveTactics.isReleased(creeper)) return false;

        targetWall = findWallBlock();
        if (targetWall != null) return true;

        double distanceToCore = creeper.getPos().distanceTo(corePos.toCenterPos());
        return distanceToCore <= FINAL_APPROACH_DISTANCE;
    }

    @Override
    public boolean shouldContinue() {
        if (!creeper.isAlive() || exploded) return false;
        if (targetWall != null) {
            return isWallBlock(targetWall);
        }

        double distanceToCore = creeper.getPos().distanceTo(corePos.toCenterPos());
        return distanceToCore <= FINAL_APPROACH_DISTANCE;
    }

    @Override
    public void start() {
        updatePathTimer = 0;
        exploded = false;
    }

    @Override
    public void stop() {
        targetWall = null;
        targetWallSide = null;
        updatePathTimer = 0;
        creeper.setTarget(null);
    }

    @Override
    public void tick() {
        updatePathTimer--;
        if (updatePathTimer <= 0) {
            updatePathTimer = PATH_UPDATE_INTERVAL;

            if (targetWall == null || !isWallBlock(targetWall)) {
                targetWall = findWallBlock();
            }

            if (targetWall == null) {
                creeper.setTarget(null);
                double distanceToCore = creeper.getPos().distanceTo(corePos.toCenterPos());
                if (distanceToCore <= FINAL_EXPLOSION_RANGE) {
                    triggerFinalExplosion(creeper.getBlockPos());
                } else {
                    // Schwachstelle der Mauer bevorzugen, danach direkt zum Core
                    BlockPos aim = WaveTactics.getBreachAim(creeper, corePos);
                    WaveTactics.noteDestination(creeper, aim.toCenterPos());
                    creeper.getNavigation().startMovingTo(
                        aim.getX() + 0.5,
                        aim.getY(),
                        aim.getZ() + 0.5,
                        1.0
                    );
                }
                return;
            }

            creeper.setTarget(null);
            WaveTactics.noteDestination(creeper, Vec3d.ofCenter(targetWall));
            creeper.getNavigation().startMovingTo(
                targetWall.getX() + 0.5,
                targetWall.getY(),
                targetWall.getZ() + 0.5,
                1.0
            );
        }

        if (targetWall != null && creeper.squaredDistanceTo(Vec3d.ofCenter(targetWall)) <= BREACH_DISTANCE * BREACH_DISTANCE) {
            explodeAt(targetWall);
        }
    }

    private void explodeAt(BlockPos pos) {
        if (exploded) return;
        exploded = true;

        if (!creeper.getWorld().isClient && creeper.getWorld() instanceof ServerWorld serverWorld) {
            breakWallArea(serverWorld, pos, targetWallSide);
            explodeNoBlockDamage(pos);
        }

        creeper.discard();
    }

    private BlockPos findWallBlock() {
        Vec3d start = new Vec3d(creeper.getX(), creeper.getEyeY(), creeper.getZ());
        // Raycast auf die schwächste Mauerstelle (Lücke aufweiten), sonst Core
        Vec3d end = WaveTactics.getBreachAim(creeper, corePos).toCenterPos();

        BlockHitResult hit = creeper.getWorld().raycast(new RaycastContext(
            start,
            end,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            creeper
        ));

        if (hit.getType() != HitResult.Type.BLOCK) return null;

        BlockPos pos = hit.getBlockPos();
        targetWallSide = hit.getSide();
        return isWallBlock(pos) ? pos : null;
    }

    private boolean isWallBlock(BlockPos pos) {
        BlockState state = creeper.getWorld().getBlockState(pos);
        return state.isIn(WALL_BLOCKS);
    }

    private void triggerFinalExplosion(BlockPos pos) {
        if (exploded) return;
        exploded = true;
        explodeNoBlockDamage(pos);
        creeper.discard();
    }

    private void explodeNoBlockDamage(BlockPos pos) {
        if (!creeper.getWorld().isClient && creeper.getWorld() instanceof ServerWorld serverWorld) {
            spawnExplosionEffects(serverWorld, pos);

            Box box = new Box(pos).expand(EXPLOSION_DAMAGE_RADIUS);
            for (LivingEntity entity : serverWorld.getEntitiesByClass(
                LivingEntity.class,
                box,
                target -> target.isAlive() &&
                          target != creeper &&
                          !(target instanceof PlayerEntity player && (player.isCreative() || player.isSpectator()))
            )) {
                double distance = entity.getPos().distanceTo(Vec3d.ofCenter(pos));
                double scale = 1.0 - (distance / EXPLOSION_DAMAGE_RADIUS);
                if (scale <= 0) continue;

                float damage = (float) (EXPLOSION_MAX_DAMAGE * scale);
                entity.damage(serverWorld.getDamageSources().explosion(creeper, creeper), damage);
                entity.takeKnockback(0.5 * scale, entity.getX() - creeper.getX(), entity.getZ() - creeper.getZ());
            }
        }
    }

    private void spawnExplosionEffects(ServerWorld world, BlockPos pos) {
        world.spawnParticles(ParticleTypes.EXPLOSION_EMITTER,
            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
            1, 0, 0, 0, 0);
        world.spawnParticles(ParticleTypes.EXPLOSION,
            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
            8, 0.5, 0.5, 0.5, 0.1);

        world.playSound(null, pos, SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);
    }

    private void breakWallArea(ServerWorld world, BlockPos origin, Direction side) {
        Direction horizontal = Direction.EAST;
        if (side == Direction.EAST || side == Direction.WEST) {
            horizontal = Direction.NORTH;
        }

        BlockPos pos1 = origin;
        BlockPos pos2 = origin.up();
        BlockPos pos3 = origin.offset(horizontal);
        BlockPos pos4 = origin.offset(horizontal).up();

        breakIfWall(world, pos1);
        breakIfWall(world, pos2);
        breakIfWall(world, pos3);
        breakIfWall(world, pos4);
    }

    private void breakIfWall(ServerWorld world, BlockPos pos) {
        if (world.getBlockState(pos).isIn(WALL_BLOCKS)) {
            world.breakBlock(pos, false);
        }
    }
}
