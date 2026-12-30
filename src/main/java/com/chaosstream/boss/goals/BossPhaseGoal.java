package com.chaosstream.boss.goals;

import com.chaosstream.boss.BossFightManager;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.EnumSet;

/**
 * Reiner HP-Schwellen-Watcher (66%/33%) - keine Controls, läuft parallel zu allen
 * anderen Boss-Goals (siehe CommanderAuraGoal-Vorbild in com.chaosstream).
 * Delegiert den eigentlichen Phasenwechsel an BossFightManager, da BossBar-Titel
 * und Chat-Announcement dort zentral verwaltet werden.
 */
public class BossPhaseGoal extends Goal {
    private static final int CHECK_INTERVAL = 5;

    private final MobEntity boss;
    private int checkTimer = 0;

    public BossPhaseGoal(MobEntity boss) {
        this.boss = boss;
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
        if (++checkTimer < CHECK_INTERVAL) return;
        checkTimer = 0;

        if (!(boss.getWorld() instanceof ServerWorld world)) return;
        if (boss.getMaxHealth() <= 0) return;

        float hpPercent = boss.getHealth() / boss.getMaxHealth();
        BossFightManager.getInstance().checkPhaseTransition(world, boss, hpPercent);
    }
}
