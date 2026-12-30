package com.chaosstream.boss;

import com.chaosstream.SpawnUtils;
import com.chaosstream.boss.goals.BossMinionSummonGoal;
import com.chaosstream.boss.goals.BossPhaseGoal;
import com.chaosstream.boss.goals.BossSpecialAttackGoals;
import net.minecraft.entity.Entity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Random;

/**
 * Spawn-Helper für Boss + Lakaien, Geschwister zu SpawnUtils. Nutzt bewusst
 * SpawnUtils.applyTierEnhancements/addTowerDefenseGoals wieder statt die
 * 9-Tier-Skalierungsleiter zu duplizieren.
 */
public class BossSpawnUtils {
    private static final Random RANDOM = new Random();

    private static final double BOSS_HP_MULTIPLIER = 1.75;
    private static final double BOSS_DAMAGE_MULTIPLIER = 1.3;

    private BossSpawnUtils() {}

    public static MobEntity spawnBoss(ServerWorld world, BlockPos pos, BossType type, int tier) {
        BossDefinition def = BossDefinition.of(type);
        Entity created = def.baseType().create(world);
        if (!(created instanceof MobEntity boss)) return null;

        boss.refreshPositionAndAngles(pos, 0, 0);
        boss.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

        boss.setCustomName(Text.literal(def.coloredName()));
        boss.setCustomNameVisible(true);
        boss.getCommandTags().add("chaos_boss");

        SpawnUtils.addTowerDefenseGoals(boss);
        SpawnUtils.applyTierEnhancements(boss, Math.max(1, Math.min(10, tier)));

        // Boss-Multiplikator obendrauf auf die bereits tier-skalierten Basiswerte
        EntityAttributeInstance hpAttr = boss.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (hpAttr != null) {
            hpAttr.setBaseValue(hpAttr.getBaseValue() * BOSS_HP_MULTIPLIER);
            boss.setHealth(boss.getMaxHealth());
        }
        EntityAttributeInstance dmgAttr = boss.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (dmgAttr != null) {
            dmgAttr.setBaseValue(dmgAttr.getBaseValue() * BOSS_DAMAGE_MULTIPLIER);
        }
        boss.setGlowing(true);

        // Boss-Goals einmalig registrieren - bleiben für den gesamten Kampf bestehen
        // (niemals goalSelector.clear() während des Kampfs, siehe CLAUDE.md)
        boss.goalSelector.add(3, new BossPhaseGoal(boss));
        boss.goalSelector.add(3, new BossMinionSummonGoal(boss, type, tier));
        BossSpecialAttackGoals.addFor(boss, type);

        world.spawnEntity(boss);
        com.chaosstream.NightLogSummary.countSpawn();
        return boss;
    }

    public static MobEntity spawnMinion(ServerWorld world, BlockPos bossPos, BossType type, int tier) {
        BossDefinition def = BossDefinition.of(type);
        BlockPos pos = randomNearbyPos(world, bossPos);

        Entity created = def.minionType().create(world);
        if (!(created instanceof MobEntity minion)) return null;

        minion.refreshPositionAndAngles(pos, 0, 0);
        minion.initialize(world, world.getLocalDifficulty(pos), SpawnReason.MOB_SUMMONED, null, null);

        minion.setCustomName(Text.literal(def.coloredMinionName()));
        minion.setCustomNameVisible(true);
        minion.getCommandTags().add("chaos_boss_minion");

        SpawnUtils.addTowerDefenseGoals(minion);
        SpawnUtils.applyTierEnhancements(minion, Math.max(1, Math.min(10, tier - 2)));

        world.spawnEntity(minion);
        com.chaosstream.NightLogSummary.countSpawn();
        return minion;
    }

    private static BlockPos randomNearbyPos(ServerWorld world, BlockPos center) {
        double angle = RANDOM.nextDouble() * Math.PI * 2;
        double distance = 2 + RANDOM.nextDouble() * 3;

        int x = center.getX() + (int) (Math.cos(angle) * distance);
        int z = center.getZ() + (int) (Math.sin(angle) * distance);
        int y = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

        return new BlockPos(x, y, z);
    }
}
