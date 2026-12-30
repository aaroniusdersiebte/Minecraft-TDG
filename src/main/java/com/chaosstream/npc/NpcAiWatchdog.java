package com.chaosstream.npc;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.npc.goals.CombatGoals;
import com.chaosstream.npc.goals.FleeToSafetyGoal;
import com.chaosstream.npc.goals.FollowerGoals;
import com.chaosstream.npc.goals.GoalReset;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** KI-Watchdog gegen eingefrorene NPCs. */
final class NpcAiWatchdog {
    private static final Logger LOGGER = LoggerFactory.getLogger("NPCManager");

    private final NPCManager manager;

    NpcAiWatchdog(NPCManager manager) {
        this.manager = manager;
    }

    private static final double WATCHDOG_HOSTILE_RANGE = 12.0;
    private static final int WATCHDOG_IDLE_CHECKS = 2;          // 2 × 5 s ohne Reaktion → Reset
    private static final long WATCHDOG_RESET_COOLDOWN_MS = 30_000;
    private final Map<UUID, Integer> watchdogIdleChecks = new HashMap<>();
    private final Map<UUID, net.minecraft.util.math.Vec3d> watchdogLastPos = new HashMap<>();
    private final Map<UUID, Long> watchdogLastReset = new HashMap<>();
    private int watchdogResets = 0;

    /**
     * KI-Watchdog (alle 5 s vom Server-Tick): erkennt eingefrorene NPCs und setzt deren KI zurück.
     * <ul>
     *   <li>Verwaiste Control-Belegung (Goal läuft, ist aber nicht mehr registriert) → sofort Reset</li>
     *   <li>Kampf-NPC mit Gegner in Reichweite, aber kein Kampf-Goal aktiv, keine Navigation und
     *       keine Bewegung über 2 Prüfungen → Reset</li>
     * </ul>
     * Räumt außerdem die Anti-Zerg-Zählung (tote/entladene Gegner) auf.
     *
     * @param server Server
     */
    void tickAiWatchdog(MinecraftServer server) {
        CombatGoals.cleanupTargetAssignments(server);
        long now = System.currentTimeMillis();
        Set<UUID> seen = new HashSet<>();

        for (WorkerNPC worker : manager.workers.values()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE || worker.isOnExpedition()) continue;
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) continue;
            CustomWorkerEntity entity = manager.entities.get(entityUUID);
            if (entity == null || !entity.isAlive() || entity.isRemoved()) continue;
            seen.add(entityUUID);

            String reason = null;
            int orphans = GoalReset.countOrphans(entity);
            if (orphans > 0) {
                reason = orphans + " verwaiste(s) Goal(s)";
            } else if (looksFrozenInCombat(entity)) {
                int idle = watchdogIdleChecks.merge(entityUUID, 1, Integer::sum);
                if (idle >= WATCHDOG_IDLE_CHECKS) reason = "Gegner in Reichweite, aber keine Reaktion";
            } else {
                watchdogIdleChecks.remove(entityUUID);
            }
            watchdogLastPos.put(entityUUID, entity.getPos());

            if (reason == null) continue;
            Long last = watchdogLastReset.get(entityUUID);
            if (last != null && now - last < WATCHDOG_RESET_COOLDOWN_MS && orphans == 0) continue;

            watchdogLastReset.put(entityUUID, now);
            watchdogIdleChecks.remove(entityUUID);
            watchdogResets++;
            LOGGER.warn("[KI-Watchdog] {} eingefroren ({}) → AI-Reset (#{})",
                worker.getViewerName(), reason, watchdogResets);
            manager.safeResetAI(entity, worker.getNpcClass());
        }

        watchdogIdleChecks.keySet().retainAll(seen);
        watchdogLastPos.keySet().retainAll(seen);
        watchdogLastReset.keySet().retainAll(seen);
    }

    /**
     * Kampf-NPC (hat ein Kampf-Goal) steht still, obwohl ein Gegner nah ist und weder Flucht noch Kampf laufen.
     */
    private boolean looksFrozenInCombat(CustomWorkerEntity entity) {
        boolean hasCombatGoal = GoalReset.has(entity, CombatGoals.AttackHostileMobsGoal.class)
            || GoalReset.has(entity, CombatGoals.DefendCoreGoal.class)
            || GoalReset.has(entity, FollowerGoals.FollowerCombatGoal.class);
        if (!hasCombatGoal) return false;
        if (GoalReset.isRunning(entity, CombatGoals.AttackHostileMobsGoal.class)
            || GoalReset.isRunning(entity, CombatGoals.DefendCoreGoal.class)
            || GoalReset.isRunning(entity, FollowerGoals.FollowerCombatGoal.class)
            || GoalReset.isRunning(entity, FleeToSafetyGoal.class)) return false;
        if (!entity.getNavigation().isIdle()) return false;
        net.minecraft.util.math.Vec3d lastPos = watchdogLastPos.get(entity.getUuid());
        if (lastPos == null || lastPos.squaredDistanceTo(entity.getPos()) > 0.25) return false;
        // Niedrige HP: Kampf-Goals verweigern bewusst (außer am Core) → kein Freeze
        if (entity.getHealth() / entity.getMaxHealth() < 0.30f) return false;
        return !entity.getWorld().getEntitiesByClass(
            net.minecraft.entity.mob.HostileEntity.class,
            entity.getBoundingBox().expand(WATCHDOG_HOSTILE_RANGE, 5.0, WATCHDOG_HOSTILE_RANGE),
            m -> m.isAlive()).isEmpty();
    }

    /** @return Anzahl automatischer KI-Resets seit Serverstart (für /chaos perf o. ä.) */
    int getWatchdogResets() {
        return watchdogResets;
    }
}
