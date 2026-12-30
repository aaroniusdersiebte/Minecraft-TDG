package com.chaosstream.boss.goals;

import com.chaosstream.boss.BossFightManager;
import com.chaosstream.boss.BossType;
import net.minecraft.entity.AreaEffectCloudEntity;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.EnumSet;
import java.util.List;

/**
 * Ein Signature-Angriff pro Element (Prio 0 - Controls MOVE+LOOK, aber nur während des
 * kurzen Windups aktiv beansprucht). Alle vier folgen demselben Zustandsautomaten:
 * Cooldown (via canStart dekrementiert, Vorbild: vanilla Cooldown-Goals) -> Windup
 * (Boss bleibt stehen, schaut Ziel an) -> Ausführung -> stop() setzt Cooldown neu.
 *
 * Prio 0 statt z.B. 4: AttackVillageCoreGoal (Prio 1) beansprucht MOVE+LOOK nahezu
 * permanent, ein niedriger priorisierter Goal käme laut GoalSelector-Mechanik nie zum
 * Zug (höhere Priorität gewinnt Controls immer, kann aber laufende niedrigere Priorität
 * unterbrechen). Prio 0 lässt den Spezialangriff den Nahkampf kurz unterbrechen und
 * danach automatisch zurückfallen, sobald canStart() wieder false liefert.
 *
 * "Mehrphasig": statt zusätzliche Goals bei Phasenwechsel hinzuzufügen (verboten laut
 * CLAUDE.md GoalSelector-Regeln), skaliert Radius/Schaden/Cooldown mit der aktuellen
 * Phase aus BossFightManager.getCurrentPhase() - derselbe Goal wird spürbar gefährlicher.
 */
public class BossSpecialAttackGoals {
    private static final double ACTIVATION_RANGE = 16.0;

    private BossSpecialAttackGoals() {}

    public static void addFor(MobEntity boss, BossType type) {
        switch (type) {
            case FIRE -> boss.goalSelector.add(0, new FireRainGoal(boss));
            case ICE -> boss.goalSelector.add(0, new FrostNovaGoal(boss));
            case POISON -> boss.goalSelector.add(0, new PoisonCloudGoal(boss));
            case LIGHTNING -> boss.goalSelector.add(0, new LightningComboGoal(boss));
        }
    }

    private abstract static class BaseAttackGoal extends Goal {
        protected final MobEntity boss;
        private int cooldownRemaining;
        private int windupRemaining;
        protected Vec3d targetPos;

        BaseAttackGoal(MobEntity boss, int initialDelayTicks) {
            this.boss = boss;
            this.cooldownRemaining = initialDelayTicks;
            this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        protected abstract int windupTicks();
        protected abstract int cooldownTicks();
        protected abstract void execute(ServerWorld world);

        @Override
        public boolean canStart() {
            if (cooldownRemaining > 0) {
                cooldownRemaining--;
                return false;
            }
            if (!boss.isAlive() || !(boss.getWorld() instanceof ServerWorld world)) return false;

            PlayerEntity target = boss.getTarget() instanceof PlayerEntity p
                ? p
                : world.getClosestPlayer(boss, ACTIVATION_RANGE);
            return target != null;
        }

        @Override
        public void start() {
            if (!(boss.getWorld() instanceof ServerWorld world)) return;
            PlayerEntity target = boss.getTarget() instanceof PlayerEntity p
                ? p
                : world.getClosestPlayer(boss, ACTIVATION_RANGE);
            this.targetPos = target != null ? target.getPos() : boss.getPos();
            this.windupRemaining = windupTicks();
        }

        @Override
        public boolean shouldContinue() {
            return boss.isAlive() && windupRemaining > 0;
        }

        @Override
        public void tick() {
            boss.getNavigation().stop();
            if (targetPos != null) {
                boss.getLookControl().lookAt(targetPos.x, targetPos.y, targetPos.z);
            }
            windupRemaining--;
            if (windupRemaining == 0 && boss.getWorld() instanceof ServerWorld world) {
                execute(world);
            }
        }

        @Override
        public void stop() {
            cooldownRemaining = cooldownTicks();
            windupRemaining = 0;
            targetPos = null;
        }

        protected int currentPhase() {
            return BossFightManager.getInstance().getCurrentPhase();
        }
    }

    /**
     * Feuer: Feuerregen am Zielort - AoE-Brennen + Schaden, Radius/Schaden steigt pro Phase.
     */
    private static class FireRainGoal extends BaseAttackGoal {
        FireRainGoal(MobEntity boss) {
            super(boss, 100);
        }

        @Override protected int windupTicks() { return 40; }
        @Override protected int cooldownTicks() { return 400 - (currentPhase() - 1) * 100; }

        @Override
        protected void execute(ServerWorld world) {
            double radius = 3.0 + currentPhase();
            float damage = 4.0f + currentPhase() * 1.5f;

            world.spawnParticles(ParticleTypes.FLAME,
                targetPos.x, targetPos.y + 0.2, targetPos.z, 60, radius * 0.6, 0.3, radius * 0.6, 0.05);
            world.spawnParticles(ParticleTypes.LAVA,
                targetPos.x, targetPos.y + 0.2, targetPos.z, 20, radius * 0.4, 0.2, radius * 0.4, 0.02);
            world.playSound(null, targetPos.x, targetPos.y, targetPos.z,
                SoundEvents.ENTITY_BLAZE_SHOOT, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.5f), 0.8f);
            world.playSound(null, targetPos.x, targetPos.y, targetPos.z,
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

            Box area = new Box(targetPos.subtract(radius, 1, radius), targetPos.add(radius, 2, radius));
            List<PlayerEntity> players = world.getEntitiesByClass(PlayerEntity.class, area, PlayerEntity::isAlive);
            for (PlayerEntity player : players) {
                player.damage(world.getDamageSources().mobAttack(boss), damage);
                player.setOnFireFor(4 + currentPhase());
            }
        }
    }

    /**
     * Eis: Frost Nova um den Boss - AoE-Slowness + Schaden, Radius/Amplifier steigt pro Phase.
     */
    private static class FrostNovaGoal extends BaseAttackGoal {
        FrostNovaGoal(MobEntity boss) {
            super(boss, 120);
        }

        @Override protected int windupTicks() { return 30; }
        @Override protected int cooldownTicks() { return 350 - (currentPhase() - 1) * 80; }

        @Override
        protected void execute(ServerWorld world) {
            double radius = 3.5 + currentPhase() * 0.5;
            float damage = 3.0f + currentPhase();

            world.spawnParticles(ParticleTypes.SNOWFLAKE,
                boss.getX(), boss.getY() + 0.5, boss.getZ(), 80, radius * 0.5, 0.5, radius * 0.5, 0.02);
            world.playSound(null, boss.getBlockPos(),
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.2f), 0.6f);
            world.playSound(null, boss.getBlockPos(),
                SoundEvents.ENTITY_PLAYER_HURT_FREEZE, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 0.8f);

            Box area = boss.getBoundingBox().expand(radius);
            List<PlayerEntity> players = world.getEntitiesByClass(PlayerEntity.class, area, PlayerEntity::isAlive);
            for (PlayerEntity player : players) {
                player.damage(world.getDamageSources().mobAttack(boss), damage);
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 100, 1 + currentPhase(), false, true, true));
            }
        }
    }

    /**
     * Gift: lingernde Giftwolke am Zielort (AreaEffectCloudEntity, wie Vanilla-Lingering-Potions).
     */
    private static class PoisonCloudGoal extends BaseAttackGoal {
        PoisonCloudGoal(MobEntity boss) {
            super(boss, 140);
        }

        @Override protected int windupTicks() { return 35; }
        @Override protected int cooldownTicks() { return 380 - (currentPhase() - 1) * 90; }

        @Override
        protected void execute(ServerWorld world) {
            float radius = 3.0f + currentPhase() * 0.5f;
            int amplifier = Math.min(2, currentPhase() - 1);

            AreaEffectCloudEntity cloud = new AreaEffectCloudEntity(world, targetPos.x, targetPos.y, targetPos.z);
            cloud.setRadius(radius);
            cloud.setDuration(100 + currentPhase() * 40);
            cloud.addEffect(new StatusEffectInstance(StatusEffects.POISON, 60, amplifier));
            world.spawnEntity(cloud);

            world.spawnParticles(ParticleTypes.WITCH,
                targetPos.x, targetPos.y + 0.3, targetPos.z, 40, radius * 0.5, 0.3, radius * 0.5, 0.02);
            world.playSound(null, targetPos.x, targetPos.y, targetPos.z,
                SoundEvents.ENTITY_WITCH_THROW, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.2f), 1.0f);
            world.playSound(null, targetPos.x, targetPos.y, targetPos.z,
                SoundEvents.BLOCK_BREWING_STAND_BREW, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 0.8f);
        }
    }

    /**
     * Blitz: Mehrfach-Blitzschlag-Kombo um das Ziel (kosmetische Lightning-Chain +
     * manueller Schaden, da cosmetic=true keinen Vanilla-Schaden verursacht).
     */
    private static class LightningComboGoal extends BaseAttackGoal {
        LightningComboGoal(MobEntity boss) {
            super(boss, 110);
        }

        @Override protected int windupTicks() { return 25; }
        @Override protected int cooldownTicks() { return 320 - (currentPhase() - 1) * 70; }

        @Override
        protected void execute(ServerWorld world) {
            int strikeCount = 2 + currentPhase();
            double radius = 2.5;
            float damagePerStrike = 3.0f + currentPhase() * 0.5f;

            for (int i = 0; i < strikeCount; i++) {
                double offsetX = (world.getRandom().nextDouble() - 0.5) * radius * 2;
                double offsetZ = (world.getRandom().nextDouble() - 0.5) * radius * 2;
                double strikeX = targetPos.x + offsetX;
                double strikeZ = targetPos.z + offsetZ;

                LightningEntity lightning = EntityType.LIGHTNING_BOLT.create(world);
                if (lightning != null) {
                    lightning.refreshPositionAfterTeleport(strikeX, targetPos.y, strikeZ);
                    lightning.setCosmetic(true);
                    world.spawnEntity(lightning);
                }

                Box strikeArea = new Box(strikeX - 1.5, targetPos.y - 1, strikeZ - 1.5, strikeX + 1.5, targetPos.y + 3, strikeZ + 1.5);
                List<PlayerEntity> players = world.getEntitiesByClass(PlayerEntity.class, strikeArea, PlayerEntity::isAlive);
                for (PlayerEntity player : players) {
                    player.damage(world.getDamageSources().mobAttack(boss), damagePerStrike);
                }
            }

            world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,
                targetPos.x, targetPos.y + 1.5, targetPos.z, 50, radius, 1.5, radius, 0.1);
        }
    }
}
