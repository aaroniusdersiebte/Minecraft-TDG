package com.chaosstream;

import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;

import java.util.EnumSet;
import java.util.List;

/**
 * "Kommandant"-Aura: passive Buff-Aura für nahe Mobs, läuft PARALLEL zum normalen
 * Angriffsverhalten (keine Controls beansprucht → konkurriert nicht mit anderen Goals).
 *
 * Refresh alle AURA_INTERVAL Ticks (5s), Reichweite 10 Blöcke, gibt Strength I.
 */
public class CommanderAuraGoal extends Goal {
    private static final double AURA_RANGE = 10.0;
    private static final int AURA_INTERVAL = 100; // 5 Sekunden

    private final MobEntity mob;
    private int auraTimer = 0;

    public CommanderAuraGoal(MobEntity mob) {
        this.mob = mob;
        // Bewusst KEINE Controls: läuft parallel zu Angriffs-/TD-Goals
        this.setControls(EnumSet.noneOf(Control.class));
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
        if (++auraTimer < AURA_INTERVAL) return;
        auraTimer = 0;

        if (!(mob.getWorld() instanceof ServerWorld world)) return;

        List<MobEntity> nearby = world.getEntitiesByClass(
            MobEntity.class,
            mob.getBoundingBox().expand(AURA_RANGE),
            other -> other.isAlive() && other != mob
        );

        for (MobEntity ally : nearby) {
            ally.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, AURA_INTERVAL + 20, 0, false, false));
        }

        world.spawnParticles(ParticleTypes.ANGRY_VILLAGER,
            mob.getX(), mob.getY() + 2.0, mob.getZ(), 8, 0.6, 0.3, 0.6, 0.02);
    }
}
