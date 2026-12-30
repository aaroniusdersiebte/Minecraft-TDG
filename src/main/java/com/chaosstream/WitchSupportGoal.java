package com.chaosstream;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import com.chaosstream.npc.entity.CustomWorkerEntity;

import java.util.EnumSet;
import java.util.List;

/**
 * "Hexen-Supporter": ersetzt das vanilla Witch-Verhalten (Trank werfen) durch eine
 * Support-Rolle für den Wave-Angriff.
 *
 * Verhalten:
 * - Hält Abstand zu Bedrohungen (Spieler/Worker) statt anzugreifen
 * - Pulst alle AURA_INTERVAL Ticks (5s) einen Buff (Speed + Regeneration) auf nahe Mobs
 * - Wird via "chaos_support"-Tag von NPCs priorisiert ausgeschaltet (siehe CombatGoals)
 */
public class WitchSupportGoal extends Goal {
    private static final double KEEP_AWAY_RANGE = 8.0;
    private static final double AURA_RANGE = 10.0;
    private static final int AURA_INTERVAL = 100; // 5 Sekunden
    private static final int UPDATE_INTERVAL = 10;

    private final MobEntity mob;
    private int auraTimer = 0;
    private int updateTicks = UPDATE_INTERVAL;

    public WitchSupportGoal(MobEntity mob) {
        this.mob = mob;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return mob.isAlive();
    }

    @Override
    public boolean shouldContinue() {
        return mob.isAlive();
    }

    @Override
    public void tick() {
        if (--updateTicks > 0) return;
        updateTicks = UPDATE_INTERVAL;

        // Abstand halten: vor der nächsten Bedrohung zurückweichen
        LivingEntity threat = findNearestThreat();
        if (threat != null && mob.squaredDistanceTo(threat) < KEEP_AWAY_RANGE * KEEP_AWAY_RANGE) {
            Vec3d away = mob.getPos().subtract(threat.getPos()).normalize();
            mob.getNavigation().startMovingTo(
                mob.getX() + away.x * 6, mob.getY(), mob.getZ() + away.z * 6, 1.0);
            mob.getLookControl().lookAt(threat, 30.0f, 30.0f);
        } else if (mob.getNavigation().isIdle()) {
            mob.getLookControl().lookAt(mob.getX() + mob.getRotationVector().x,
                mob.getEyeY(), mob.getZ() + mob.getRotationVector().z);
        }

        // Support-Aura pulsen
        auraTimer += UPDATE_INTERVAL;
        if (auraTimer >= AURA_INTERVAL) {
            auraTimer = 0;
            pulseAura();
        }
    }

    private void pulseAura() {
        if (!(mob.getWorld() instanceof ServerWorld world)) return;

        List<MobEntity> nearby = world.getEntitiesByClass(
            MobEntity.class,
            mob.getBoundingBox().expand(AURA_RANGE),
            other -> other.isAlive() && other != mob && !(other instanceof CustomWorkerEntity)
        );

        for (MobEntity ally : nearby) {
            ally.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, AURA_INTERVAL + 20, 0, false, false));
            ally.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, AURA_INTERVAL + 20, 0, false, false));
        }

        world.spawnParticles(ParticleTypes.WITCH,
            mob.getX(), mob.getY() + 1.0, mob.getZ(), 15, 1.0, 0.5, 1.0, 0.05);
    }

    private LivingEntity findNearestThreat() {
        List<LivingEntity> candidates = mob.getWorld().getEntitiesByClass(
            LivingEntity.class,
            mob.getBoundingBox().expand(KEEP_AWAY_RANGE),
            e -> e.isAlive() && (e instanceof CustomWorkerEntity
                || (e instanceof PlayerEntity player && !player.isCreative() && !player.isSpectator()))
        );

        LivingEntity closest = null;
        double closestDistSq = Double.MAX_VALUE;
        for (LivingEntity candidate : candidates) {
            double distSq = mob.squaredDistanceTo(candidate);
            if (distSq < closestDistSq) {
                closestDistSq = distSq;
                closest = candidate;
            }
        }
        return closest;
    }
}
