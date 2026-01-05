package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;

import java.util.EnumSet;

/**
 * Patrol-Goal: NPC patrouilliert nachts in der Nähe des Cores.
 *
 * Verhalten:
 * - Aktiviert wenn kein Kampf aktiv (andere Goals mit höherer Prio sind inaktiv)
 * - NPC bewegt sich langsam in Richtung Core
 * - Wandert in kleinem Radius um den Core
 * - Hat niedrige Priorität (2) - wird von Kampf unterbrochen
 *
 * Zweck:
 * - NPCs stehen nachts nicht einfach rum
 * - Bessere Verteidigungsposition (nah am Core)
 * - Natürlicheres Verhalten
 */
public class PatrolNearCoreGoal extends Goal {
    private final CustomWorkerEntity worker;

    // Patrol-Parameter
    private static final double PATROL_RADIUS = 8.0;  // Blöcke vom Core
    private static final double PATROL_RADIUS_SQ = PATROL_RADIUS * PATROL_RADIUS;
    private static final double WANDER_RADIUS = 3.0;  // Wander-Radius um Patrol-Punkt

    // State
    private BlockPos targetPos = null;
    private int idleTicks = 0;
    private static final int IDLE_DURATION = 60;  // 3 Sekunden Pause zwischen Bewegungen
    private static final int NAV_TIMEOUT = 100;   // 5 Sekunden max für Navigation

    private int navTicks = 0;

    public PatrolNearCoreGoal(CustomWorkerEntity worker) {
        this.worker = worker;
        this.setControls(EnumSet.of(Control.MOVE));
    }

    @Override
    public boolean canStart() {
        // Nur nachts aktivieren (wird nur in applyCombatModeAI verwendet)
        // Prüfe ob Core existiert
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            return false;
        }

        // Prüfe ob wir zu weit vom Core sind
        BlockPos corePos = villageManager.getVillageCorePos();
        double distSq = worker.squaredDistanceTo(
            corePos.getX() + 0.5,
            corePos.getY(),
            corePos.getZ() + 0.5
        );

        // Wenn wir weit vom Core sind -> zum Core gehen
        // Wenn wir nah am Core sind -> wandern
        return distSq > PATROL_RADIUS_SQ * 4 || // Zu weit weg
               (distSq <= PATROL_RADIUS_SQ && idleTicks >= IDLE_DURATION); // Nah genug, Zeit zu wandern
    }

    @Override
    public boolean shouldContinue() {
        // Beende wenn Core nicht mehr existiert
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            return false;
        }

        // Beende wenn NPC tot
        if (!worker.isAlive()) {
            return false;
        }

        // Beende wenn Ziel erreicht oder Timeout
        if (targetPos != null) {
            double distSq = worker.squaredDistanceTo(
                targetPos.getX() + 0.5,
                targetPos.getY(),
                targetPos.getZ() + 0.5
            );
            if (distSq <= 2.0 || navTicks > NAV_TIMEOUT) {
                return false;
            }
        }

        return true;
    }

    @Override
    public void start() {
        VillageManager villageManager = ChaosMod.getVillageManager();
        BlockPos corePos = villageManager.getVillageCorePos();

        if (corePos == null) {
            return;
        }

        double distSq = worker.squaredDistanceTo(
            corePos.getX() + 0.5,
            corePos.getY(),
            corePos.getZ() + 0.5
        );

        Random random = worker.getRandom();

        if (distSq > PATROL_RADIUS_SQ * 4) {
            // Zu weit weg -> Gehe zum Core
            int offsetX = random.nextInt(5) - 2;
            int offsetZ = random.nextInt(5) - 2;
            targetPos = corePos.add(offsetX, 0, offsetZ);
        } else {
            // Nah am Core -> Wandere in kleinem Radius
            int offsetX = random.nextInt((int)(WANDER_RADIUS * 2)) - (int)WANDER_RADIUS;
            int offsetZ = random.nextInt((int)(WANDER_RADIUS * 2)) - (int)WANDER_RADIUS;
            targetPos = worker.getBlockPos().add(offsetX, 0, offsetZ);
        }

        navTicks = 0;
        idleTicks = 0;

        // Starte Navigation (langsamer als Kampf-Geschwindigkeit)
        worker.getNavigation().startMovingTo(
            targetPos.getX() + 0.5,
            targetPos.getY(),
            targetPos.getZ() + 0.5,
            0.5  // Langsames Patrouillieren
        );
    }

    @Override
    public void tick() {
        navTicks++;

        // Prüfe ob wir angekommen sind
        if (targetPos != null) {
            double distSq = worker.squaredDistanceTo(
                targetPos.getX() + 0.5,
                targetPos.getY(),
                targetPos.getZ() + 0.5
            );
            if (distSq <= 2.0) {
                // Angekommen -> Stoppen und warten
                worker.getNavigation().stop();
                targetPos = null;
            }
        }
    }

    @Override
    public void stop() {
        targetPos = null;
        navTicks = 0;
        idleTicks = IDLE_DURATION; // Reset Idle für nächsten Start

        if (worker.getNavigation().isFollowingPath()) {
            worker.getNavigation().stop();
        }
    }

    /**
     * Wird extern aufgerufen um Idle-Zeit zu inkrementieren
     * (wenn dieses Goal nicht aktiv ist)
     */
    public void incrementIdleTicks() {
        if (idleTicks < IDLE_DURATION) {
            idleTicks++;
        }
    }
}
