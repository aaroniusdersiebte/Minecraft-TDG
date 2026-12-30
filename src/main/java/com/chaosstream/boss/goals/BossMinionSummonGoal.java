package com.chaosstream.boss.goals;

import com.chaosstream.boss.BossFightManager;
import com.chaosstream.boss.BossSpawnUtils;
import com.chaosstream.boss.BossType;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.EnumSet;

/**
 * Reiner Timer - keine Controls, spawnt alle 45s (900 Ticks) einen weiteren Lakaien
 * solange der Boss lebt. Registriert neue Lakaien bei BossFightManager für die
 * Bereinigung am Kampfende.
 */
public class BossMinionSummonGoal extends Goal {
    private static final int SUMMON_INTERVAL_TICKS = 900; // 45 Sekunden

    private final MobEntity boss;
    private final BossType type;
    private final int tier;
    private int timer = 0;

    public BossMinionSummonGoal(MobEntity boss, BossType type, int tier) {
        this.boss = boss;
        this.type = type;
        this.tier = tier;
        this.setControls(EnumSet.noneOf(Control.class));
    }

    @Override
    public boolean canStart() {
        return boss.isAlive();
    }

    @Override
    public boolean shouldContinue() {
        return boss.isAlive();
    }

    @Override
    public void tick() {
        if (++timer < SUMMON_INTERVAL_TICKS) return;
        timer = 0;

        if (!(boss.getWorld() instanceof ServerWorld world)) return;

        MobEntity minion = BossSpawnUtils.spawnMinion(world, boss.getBlockPos(), type, tier);
        if (minion != null) {
            BossFightManager.getInstance().trackMinion(minion.getUuid());
        }
    }

    @Override
    public void stop() {
        // Timer zurücksetzen (CLAUDE.md-Regel: alle State-Felder in stop() resetten)
        timer = 0;
    }
}
