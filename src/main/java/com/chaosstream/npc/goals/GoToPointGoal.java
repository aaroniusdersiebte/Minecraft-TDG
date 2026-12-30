package com.chaosstream.npc.goals;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.BlockPos;

import java.util.EnumSet;

/**
 * Patrol-Goal: NPC läuft zu einem extern gesetzten Ziel (Klick im MAP-Tab).
 *
 * Verhalten:
 * - Aktiviert sobald WorkerNPC.getPatrolTarget() != null
 * - Läuft zum Ziel, löscht das Ziel bei Ankunft oder Timeout
 * - Priorität 6: unterbricht passive Goals (PassiveRegen P10), aber nicht
 *   aktiven Kampf/Arbeit (P0-P5), damit ein Klick nicht mitten im Gefecht
 *   den NPC in Gefahr schickt
 */
public class GoToPointGoal extends Goal {
    private final CustomWorkerEntity worker;

    private BlockPos targetPos = null;
    private int navTicks = 0;
    private static final int NAV_TIMEOUT = 400; // 20 Sekunden max pro Anlauf
    private static final double ARRIVE_DIST_SQ = 2.0;

    public GoToPointGoal(CustomWorkerEntity worker) {
        this.worker = worker;
        this.setControls(EnumSet.of(Control.MOVE));
    }

    private WorkerNPC getWorkerData() {
        return NPCManager.getInstance().getWorkerByEntityUUID(worker.getUuid());
    }

    @Override
    public boolean canStart() {
        WorkerNPC workerData = getWorkerData();
        return workerData != null && workerData.getPatrolTarget() != null;
    }

    @Override
    public boolean shouldContinue() {
        if (!worker.isAlive()) {
            return false;
        }

        WorkerNPC workerData = getWorkerData();
        if (workerData == null || workerData.getPatrolTarget() == null) {
            return false;
        }

        if (targetPos != null) {
            double distSq = worker.squaredDistanceTo(
                targetPos.getX() + 0.5,
                targetPos.getY(),
                targetPos.getZ() + 0.5
            );
            if (distSq <= ARRIVE_DIST_SQ || navTicks > NAV_TIMEOUT) {
                return false;
            }
        }

        return true;
    }

    @Override
    public void start() {
        WorkerNPC workerData = getWorkerData();
        if (workerData == null) {
            return;
        }

        targetPos = workerData.getPatrolTarget();
        if (targetPos == null) {
            return;
        }

        navTicks = 0;
        worker.getNavigation().startMovingTo(
            targetPos.getX() + 0.5,
            targetPos.getY(),
            targetPos.getZ() + 0.5,
            0.6
        );
    }

    @Override
    public void tick() {
        navTicks++;

        if (targetPos == null) {
            return;
        }

        double distSq = worker.squaredDistanceTo(
            targetPos.getX() + 0.5,
            targetPos.getY(),
            targetPos.getZ() + 0.5
        );
        if (distSq <= ARRIVE_DIST_SQ) {
            worker.getNavigation().stop();
        }
    }

    @Override
    public void stop() {
        // Ziel nur löschen wenn es angekommen/timeout ist (nicht bei bloßer Unterbrechung
        // durch ein höher priorisiertes Goal - dann soll GoToPointGoal später weiterlaufen)
        WorkerNPC workerData = getWorkerData();
        if (workerData != null && targetPos != null) {
            double distSq = worker.squaredDistanceTo(
                targetPos.getX() + 0.5,
                targetPos.getY(),
                targetPos.getZ() + 0.5
            );
            if (distSq <= ARRIVE_DIST_SQ) {
                workerData.clearPatrolTarget();
                // Expeditions-Aufbruch: NPC despawnt mit Portal-Partikeln am Marker (spec.md Abschnitt 5)
                if (workerData.isOnExpedition() && worker.getWorld() instanceof net.minecraft.server.world.ServerWorld serverWorld) {
                    NPCManager.getInstance().despawnForExpeditionDeparture(workerData, serverWorld);
                }
            } else if (navTicks > NAV_TIMEOUT) {
                workerData.clearPatrolTarget();
            }
        }

        targetPos = null;
        navTicks = 0;

        if (worker.getNavigation().isFollowingPath()) {
            worker.getNavigation().stop();
        }
    }
}
