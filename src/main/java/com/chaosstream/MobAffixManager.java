package com.chaosstream;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/**
 * Event-Hooks für {@link MobAffix}-Effekte, die nicht beim Spawn passieren können:
 * - SHADOWY: Unsichtbarkeit fällt beim ersten Angriff des Mobs
 * - EXPLOSIVE: Explosion (nur Entity-Schaden) beim Tod
 *
 * Wird nur an den natürlichen Touchpoints aufgerufen (Angriff, Tod) - kein Polling, keine Tick-Kosten.
 */
public final class MobAffixManager {
    private static final double EXPLOSION_RADIUS = 4.0;
    private static final float EXPLOSION_MAX_DAMAGE = 12.0f;

    private MobAffixManager() {}

    private static boolean hasAffix(MobEntity mob, MobAffix affix) {
        return mob.getCommandTags().contains("chaos_affix_" + affix.name().toLowerCase());
    }

    /**
     * Wird aufgerufen wenn ein (potenziell affixter) Mob angreift.
     * Entfernt die SHADOWY-Tarnung nach dem ersten Angriff.
     */
    public static void onMobAttack(MobEntity mob) {
        if (hasAffix(mob, MobAffix.SHADOWY)) {
            mob.removeStatusEffect(StatusEffects.INVISIBILITY);
            mob.getCommandTags().remove("chaos_affix_shadowy");
        }
    }

    /**
     * Wird aufgerufen wenn ein (potenziell affixter) Mob stirbt.
     * Löst die EXPLOSIVE-Explosion aus (Entity-Schaden, kein Terrain-Schaden).
     */
    public static void onMobDeath(LivingEntity entity) {
        if (!(entity instanceof MobEntity mob)) return;
        if (!hasAffix(mob, MobAffix.EXPLOSIVE)) return;
        if (!(mob.getWorld() instanceof ServerWorld world)) return;

        Vec3d pos = mob.getPos();

        world.spawnParticles(ParticleTypes.EXPLOSION,
            pos.x, pos.y + 0.5, pos.z, 1, 0, 0, 0, 0);
        world.playSound(null, mob.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE,
            SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 1.1f);

        Box box = new Box(pos.subtract(EXPLOSION_RADIUS, EXPLOSION_RADIUS, EXPLOSION_RADIUS),
            pos.add(EXPLOSION_RADIUS, EXPLOSION_RADIUS, EXPLOSION_RADIUS));

        List<LivingEntity> nearby = world.getEntitiesByClass(LivingEntity.class, box,
            target -> target.isAlive() && target != mob
                && !(target instanceof PlayerEntity player && (player.isCreative() || player.isSpectator())));

        for (LivingEntity target : nearby) {
            double distance = target.getPos().distanceTo(pos);
            double scale = 1.0 - (distance / EXPLOSION_RADIUS);
            if (scale <= 0) continue;

            float damage = (float) (EXPLOSION_MAX_DAMAGE * scale);
            target.damage(world.getDamageSources().explosion(mob, mob), damage);
        }
    }
}
