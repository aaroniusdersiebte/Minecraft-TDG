package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.npc.HostileCache;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

import java.util.EnumSet;
import java.util.UUID;

/**
 * Patrol-Goal: NPC bezieht nachts einen festen Posten auf einem Ring um den Core.
 *
 * Verhalten:
 * - Jeder NPC bekommt einen deterministischen Posten: Winkel aus dem Hash seiner UUID
 *   (Goldener-Schnitt-Streuung → gleichmäßig verteilt, ändert sich nicht wenn andere NPCs sterben/joinen)
 * - Weit vom Posten → hingehen; am Posten → alle 3 s kleine Wander-Bewegung (±2 Blöcke) um den Posten
 * - Heiler stehen auf einem inneren Ring auf der Seite des Cores, die vom nächsten Gegner abgewandt ist
 * - Stuck-Erkennung beim Laufen (Repath, dann Sprung/Kurz-Teleport)
 * - Niedrige Priorität - wird von Kampf unterbrochen; ein manuelles Ziel (MAP-Tab) hat Vorrang
 */
public class PatrolNearCoreGoal extends Goal {
    private final CustomWorkerEntity worker;

    // Patrol-Parameter
    private static final double POST_RADIUS = 8.0;        // Ring-Radius der Kämpfer-Posten
    private static final double HEALER_POST_RADIUS = 3.5; // Innerer Ring für Heiler (hinter der Front)
    private static final double HEALER_THREAT_RANGE = 32.0; // Gegner in diesem Core-Radius bestimmen die Heiler-Seite
    private static final int WANDER_RADIUS = 2;            // Wander-Variation um den Posten
    private static final double AT_POST_DIST_SQ = 2.5 * 2.5;
    private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));

    // State
    private BlockPos targetPos = null;
    private int idleTicks = 0;
    private static final int IDLE_DURATION = 60;  // 3 Sekunden Pause zwischen Wander-Bewegungen
    private static final int NAV_TIMEOUT = 200;   // 10 Sekunden max für Navigation

    private int navTicks = 0;
    private final StuckDetector stuckDetector = new StuckDetector();

    public PatrolNearCoreGoal(CustomWorkerEntity worker) {
        this.worker = worker;
        this.setControls(EnumSet.of(Control.MOVE));
    }

    /**
     * Deterministischer Posten-Winkel aus einer UUID (Bogenmaß, 0..2π).
     *
     * @param uuid UUID des NPCs
     * @return Winkel
     */
    public static double postAngle(UUID uuid) {
        long h = uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits();
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        // Ganzzahliger Index (0..1023) * goldener Winkel → gute Streuung auch bei wenigen NPCs
        long index = Math.floorMod(h, 1024L);
        return (index * GOLDEN_ANGLE) % (2.0 * Math.PI);
    }

    private boolean isHealer() {
        WorkerNPC data = NPCManager.getInstance().getWorkerByEntityUUID(worker.getUuid());
        return data != null && data.getNpcClass().heals();
    }

    private boolean hasManualTarget() {
        WorkerNPC data = NPCManager.getInstance().getWorkerByEntityUUID(worker.getUuid());
        return data != null && data.getPatrolTarget() != null;
    }

    /**
     * Berechnet den Posten dieses NPCs (begehbarer Block, sonst Ring-Punkt auf Core-Höhe).
     */
    private BlockPos computePost(BlockPos corePos) {
        double angle;
        double radius;
        if (isHealer()) {
            // Heiler: Seite des Cores, die vom nächsten Gegner abgewandt ist
            Vec3d core = Vec3d.ofBottomCenter(corePos);
            HostileEntity threat = HostileCache.nearest(worker.getWorld(), core, HEALER_THREAT_RANGE);
            if (threat != null && (Math.abs(threat.getX() - core.x) > 0.1 || Math.abs(threat.getZ() - core.z) > 0.1)) {
                angle = Math.atan2(core.z - threat.getZ(), core.x - threat.getX());
            } else {
                angle = postAngle(worker.getUuid());
            }
            radius = HEALER_POST_RADIUS;
        } else {
            angle = postAngle(worker.getUuid());
            radius = POST_RADIUS;
        }
        int x = (int) Math.floor(corePos.getX() + 0.5 + Math.cos(angle) * radius);
        int z = (int) Math.floor(corePos.getZ() + 0.5 + Math.sin(angle) * radius);
        BlockPos ring = new BlockPos(x, corePos.getY(), z);
        BlockPos standable = StuckDetector.findStandableY(worker.getWorld(), ring, 4);
        return standable != null ? standable : ring;
    }

    private double distSqTo(BlockPos pos) {
        return worker.squaredDistanceTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    @Override
    public boolean canStart() {
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            return false;
        }
        // Idle-Timer läuft goal-intern hoch solange das Goal nicht aktiv ist
        if (idleTicks < IDLE_DURATION) {
            idleTicks++;
            // Posten-Check (Block-Suche) nur alle 10 Ticks, solange noch Pause ist
            if (idleTicks % 10 != 0) {
                return false;
            }
        }

        // Manuelles Ziel (MAP-Tab) hat Vorrang vor dem Posten
        if (hasManualTarget()) {
            return false;
        }

        BlockPos post = computePost(villageManager.getVillageCorePos());
        // Weit vom Posten → hingehen; am Posten → nach Pause etwas wandern
        return distSqTo(post) > AT_POST_DIST_SQ || idleTicks >= IDLE_DURATION;
    }

    @Override
    public boolean shouldContinue() {
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            return false;
        }
        if (!worker.isAlive() || hasManualTarget()) {
            return false;
        }
        if (targetPos == null || navTicks > NAV_TIMEOUT) {
            return false;
        }
        return distSqTo(targetPos) > 2.0;
    }

    @Override
    public void start() {
        VillageManager villageManager = ChaosMod.getVillageManager();
        BlockPos corePos = villageManager.getVillageCorePos();
        navTicks = 0;
        idleTicks = 0;
        stuckDetector.reset();

        if (corePos == null) {
            targetPos = null;
            return;
        }

        BlockPos post = computePost(corePos);
        if (distSqTo(post) > AT_POST_DIST_SQ) {
            // Zum eigenen Posten gehen
            targetPos = post;
        } else {
            // Am Posten → kleine Wander-Variation um den Posten
            Random random = worker.getRandom();
            int offsetX = random.nextInt(WANDER_RADIUS * 2 + 1) - WANDER_RADIUS;
            int offsetZ = random.nextInt(WANDER_RADIUS * 2 + 1) - WANDER_RADIUS;
            BlockPos wander = StuckDetector.findStandableY(worker.getWorld(), post.add(offsetX, 0, offsetZ), 2);
            targetPos = wander != null ? wander : post;
        }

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
        if (targetPos == null) {
            return;
        }

        if (distSqTo(targetPos) <= 2.0) {
            // Angekommen -> Stoppen und warten
            worker.getNavigation().stop();
            targetPos = null;
            return;
        }

        // Navigation abgebrochen (z. B. Pfad zu Ende, aber nicht angekommen) → neu anstoßen
        if (worker.getNavigation().isIdle() && navTicks % 20 == 0) {
            worker.getNavigation().startMovingTo(targetPos.getX() + 0.5, targetPos.getY(), targetPos.getZ() + 0.5, 0.5);
        }

        switch (stuckDetector.tick(worker)) {
            case REPATH -> {
                worker.getNavigation().stop();
                worker.getNavigation().startMovingTo(targetPos.getX() + 0.5, targetPos.getY(), targetPos.getZ() + 0.5, 0.5);
            }
            case UNSTUCK -> StuckDetector.unstuck(worker, Vec3d.ofBottomCenter(targetPos));
            default -> { }
        }
    }

    @Override
    public void stop() {
        targetPos = null;
        navTicks = 0;
        idleTicks = 0; // Pause bis zur nächsten Wander-Bewegung startet neu
        stuckDetector.reset();

        if (worker.getNavigation().isFollowingPath()) {
            worker.getNavigation().stop();
        }
    }
}
