package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.npc.TargetingUtils;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumSet;

/**
 * Flucht-Goal: NPC flieht zum Core wenn HP kritisch niedrig.
 *
 * Verhalten:
 * - Aktiviert bei HP < 30%
 * - Navigiert zum Village Core
 * - Bleibt aktiv bis HP >= 70%
 * - Hat HÖCHSTE Priorität (0) - unterbricht alle anderen Goals
 *
 * States:
 * - FLEEING: Aktiv auf dem Weg zum Core
 * - RESTING: Am Core, wartet auf Regeneration
 */
public class FleeToSafetyGoal extends Goal {
    private static final Logger LOGGER = LoggerFactory.getLogger("FleeToSafetyGoal");

    private final CustomWorkerEntity worker;

    // HP Schwellenwerte
    private static final double LOW_HP_THRESHOLD = 0.30;  // 30% HP -> Flucht starten
    private static final double SAFE_HP_THRESHOLD = 0.70; // 70% HP -> Wieder kämpfen

    // Distanzen
    private static final double CORE_SAFETY_RADIUS = 5.0;  // Blöcke vom Core = "sicher"
    private static final double CORE_SAFETY_RADIUS_SQ = CORE_SAFETY_RADIUS * CORE_SAFETY_RADIUS;

    // State
    public enum FleeState { FLEEING, RESTING }
    private FleeState state = FleeState.FLEEING;
    private BlockPos corePos = null;

    // Performance: Navigation Intervall
    private int navUpdateTicks = 0;
    private static final int NAV_UPDATE_INTERVAL = 20; // Alle 1 Sek neu-pathen

    public FleeToSafetyGoal(CustomWorkerEntity worker) {
        this.worker = worker;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    /**
     * Prüft ob dieser NPC gerade flieht (für andere Goals)
     */
    public boolean isFleeing() {
        return state == FleeState.FLEEING || state == FleeState.RESTING;
    }

    /**
     * Prüft ob der NPC am Core angekommen ist und sich ausruht
     */
    public boolean isResting() {
        return state == FleeState.RESTING;
    }

    @Override
    public boolean canStart() {
        // Prüfe ob HP kritisch niedrig
        float hpPercent = worker.getHealth() / worker.getMaxHealth();
        if (hpPercent >= LOW_HP_THRESHOLD) {
            return false; // HP ist OK
        }

        // Prüfe ob Core existiert
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            return false; // Kein Core zum Fliehen
        }

        corePos = villageManager.getVillageCorePos();

        // NEU: Wenn wir bereits am Core sind UND ein Gegner nah ist, 
        // erlauben wir den Kampf-Goals den Vorrang (canStart = false)
        if (isAtCore() && isEnemyNearby(6.0)) {
            return false;
        }

        return true;
    }

    @Override
    public boolean shouldContinue() {
        // Beende wenn HP wieder sicher
        float hpPercent = worker.getHealth() / worker.getMaxHealth();
        if (hpPercent >= SAFE_HP_THRESHOLD) {
            LOGGER.info("[FleeGoal] {} HP wiederhergestellt ({:.0f}%) - kehre zurück",
                worker.getCustomName() != null ? worker.getCustomName().getString() : "NPC",
                hpPercent * 100);
            return false;
        }

        // NEU: Wenn wir am Core sind UND ein Gegner nah ist,
        // stoppen wir dieses Goal um Kampf zu ermöglichen
        if (isAtCore() && isEnemyNearby(6.0)) {
            return false;
        }

        // Beende wenn Core nicht mehr existiert
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            return false;
        }

        // Beende wenn NPC tot
        if (!worker.isAlive()) {
            return false;
        }

        return true;
    }

    private boolean isAtCore() {
        if (corePos == null) return false;
        return worker.squaredDistanceTo(corePos.getX() + 0.5, corePos.getY(), corePos.getZ() + 0.5) <= CORE_SAFETY_RADIUS_SQ;
    }

    private boolean isEnemyNearby(double range) {
        return !worker.getWorld().getEntitiesByClass(
            net.minecraft.entity.mob.HostileEntity.class,
            worker.getBoundingBox().expand(range),
            entity -> entity.isAlive() && TargetingUtils.isTargetWithinVerticalRange(worker, entity, 5.0)
        ).isEmpty();
    }

    @Override
    public void start() {
        state = FleeState.FLEEING;
        navUpdateTicks = NAV_UPDATE_INTERVAL; // Sofort pathen

        LOGGER.info("[FleeGoal] {} flieht zum Core! HP: {:.0f}%",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "NPC",
            (worker.getHealth() / worker.getMaxHealth()) * 100);

        // Visuelles Feedback: Panische Partikel
        if (worker.getWorld() instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(ParticleTypes.DAMAGE_INDICATOR,
                worker.getX(), worker.getY() + 1.5, worker.getZ(),
                5, 0.3, 0.3, 0.3, 0.1);
        }
    }

    @Override
    public void tick() {
        if (corePos == null) {
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (villageManager.hasVillageCore()) {
                corePos = villageManager.getVillageCorePos();
            } else {
                stop();
                return;
            }
        }

        // Distanz zum Core
        double distSq = worker.squaredDistanceTo(
            corePos.getX() + 0.5,
            corePos.getY(),
            corePos.getZ() + 0.5
        );

        switch (state) {
            case FLEEING -> {
                // Bereits am Core?
                if (distSq <= CORE_SAFETY_RADIUS_SQ) {
                    state = FleeState.RESTING;
                    worker.getNavigation().stop();
                    LOGGER.debug("[FleeGoal] {} am Core - ruhe aus", worker.getCustomName());
                    return;
                }

                // Navigiere zum Core (Performance: nicht jeden Tick)
                navUpdateTicks++;
                if (navUpdateTicks >= NAV_UPDATE_INTERVAL) {
                    navUpdateTicks = 0;
                    worker.getNavigation().startMovingTo(
                        corePos.getX() + 0.5,
                        corePos.getY(),
                        corePos.getZ() + 0.5,
                        1.3  // Schneller als normal (Panik!)
                    );
                }
            }

            case RESTING -> {
                // Bleibe am Core, stoppe Navigation
                if (worker.getNavigation().isFollowingPath()) {
                    worker.getNavigation().stop();
                }

                // Wenn wir zu weit vom Core weggedriftet sind, zurück zu FLEEING
                if (distSq > CORE_SAFETY_RADIUS_SQ * 2) {
                    state = FleeState.FLEEING;
                }

                // Healing-Partikel alle 40 Ticks
                if (worker.age % 40 == 0 && worker.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.HEART,
                        worker.getX(), worker.getY() + 1.5, worker.getZ(),
                        1, 0.2, 0.2, 0.2, 0.0);
                }
            }
        }
    }

    @Override
    public void stop() {
        corePos = null;
        state = FleeState.FLEEING;
        navUpdateTicks = 0;

        // Navigation nur stoppen wenn noch aktiv
        if (worker.getNavigation().isFollowingPath()) {
            worker.getNavigation().stop();
        }
    }
}
