package com.chaosstream.npc;

import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * Zentraler Gegner-Cache für die NPC-KI.
 *
 * Statt dass jeder NPC pro Zielsuche {@code world.getEntitiesByClass(HostileEntity...)} aufruft,
 * hält der Cache pro {@link ServerWorld} einen Snapshot, der höchstens alle {@link #REFRESH_TICKS}
 * Ticks neu aufgebaut wird. Der Snapshot wird lazy befüllt: Liegt eine Anfrage-Box nicht in einem
 * bereits abgedeckten Bereich, wird EINMAL eine großzügig erweiterte Box ({@link #COVER_MARGIN})
 * abgefragt und ins Snapshot gemischt. Folgeanfragen in der Nähe (andere NPCs am Core, Follower
 * beim selben Spieler) werden dann nur noch aus der Liste gefiltert.
 *
 * Leak-Schutz: WeakHashMap pro Welt, die Liste wird bei jedem Refresh komplett ersetzt (nie
 * fortgeschrieben), tote/entfernte Entities werden bei jeder Abfrage herausgefiltert.
 * Nur auf dem Server-Thread benutzen – andere Threads bekommen eine direkte Abfrage.
 */
public final class HostileCache {
    /** Maximales Alter eines Snapshots in Ticks. */
    public static final int REFRESH_TICKS = 5;
    /** Zusätzlicher Rand um jede neu abgedeckte Box (Blöcke). */
    private static final double COVER_MARGIN = 16.0;

    private static final Map<ServerWorld, Snapshot> SNAPSHOTS = new WeakHashMap<>();

    private HostileCache() {}

    /** Snapshot einer Welt für ein Zeitfenster. */
    private static final class Snapshot {
        long time;
        final List<HostileEntity> mobs = new ArrayList<>();
        final Set<HostileEntity> known = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Box> covered = new ArrayList<>();

        void reset(long now) {
            time = now;
            mobs.clear();
            known.clear();
            covered.clear();
        }
    }

    /**
     * Liefert alle lebenden feindlichen Mobs in der Box, die das Prädikat erfüllen.
     *
     * @param world     Welt (bei Nicht-ServerWorld oder fremdem Thread: direkte Abfrage)
     * @param box       Suchbereich
     * @param predicate Zusatzfilter (null = alle)
     * @return neue, veränderbare Liste (nie null)
     */
    public static List<HostileEntity> query(World world, Box box, Predicate<? super HostileEntity> predicate) {
        Predicate<HostileEntity> filter = e -> e.isAlive() && !e.isRemoved()
            && box.intersects(e.getBoundingBox())
            && (predicate == null || predicate.test(e));

        if (!(world instanceof ServerWorld serverWorld)
            || serverWorld.getServer() == null
            || !serverWorld.getServer().isOnThread()) {
            return new ArrayList<>(world.getEntitiesByClass(HostileEntity.class, box, filter));
        }

        Snapshot snap = SNAPSHOTS.computeIfAbsent(serverWorld, w -> new Snapshot());
        long now = serverWorld.getTime();
        if (now - snap.time >= REFRESH_TICKS || now < snap.time) {
            snap.reset(now);
            // Leak-Schutz: Snapshot-Mobs referenzieren ihre Welt (= WeakHashMap-Key) → Welten
            // eines alten (integrierten) Servers explizit entfernen
            SNAPSHOTS.keySet().removeIf(w -> w.getServer() != serverWorld.getServer());
        }

        if (!isCovered(snap, box)) {
            Box cover = box.expand(COVER_MARGIN);
            for (HostileEntity mob : serverWorld.getEntitiesByClass(HostileEntity.class, cover, e -> true)) {
                if (snap.known.add(mob)) {
                    snap.mobs.add(mob);
                }
            }
            snap.covered.add(cover);
        }

        List<HostileEntity> result = new ArrayList<>();
        for (HostileEntity mob : snap.mobs) {
            if (filter.test(mob)) {
                result.add(mob);
            }
        }
        return result;
    }

    /**
     * Liefert alle lebenden feindlichen Mobs im Radius (Kugel) um einen Punkt.
     *
     * @param world     Welt
     * @param center    Mittelpunkt
     * @param radius    Radius in Blöcken
     * @param predicate Zusatzfilter (null = alle)
     * @return neue Liste (nie null)
     */
    public static List<HostileEntity> queryRadius(World world, Vec3d center, double radius,
                                                  Predicate<? super HostileEntity> predicate) {
        double rSq = radius * radius;
        Box box = new Box(center, center).expand(radius);
        return query(world, box, e -> e.squaredDistanceTo(center) <= rSq
            && (predicate == null || predicate.test(e)));
    }

    /**
     * Nächster lebender feindlicher Mob im Radius um einen Punkt.
     *
     * @param world  Welt
     * @param center Mittelpunkt
     * @param radius Radius in Blöcken
     * @return nächster Mob oder null
     */
    public static HostileEntity nearest(World world, Vec3d center, double radius) {
        HostileEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (HostileEntity mob : queryRadius(world, center, radius, null)) {
            double d = mob.squaredDistanceTo(center);
            if (d < bestSq) {
                bestSq = d;
                best = mob;
            }
        }
        return best;
    }

    /** Verwirft alle Snapshots (z. B. bei Welt-Reset). */
    public static void clear() {
        SNAPSHOTS.clear();
    }

    private static boolean isCovered(Snapshot snap, Box box) {
        for (Box c : snap.covered) {
            if (c.minX <= box.minX && c.minY <= box.minY && c.minZ <= box.minZ
                && c.maxX >= box.maxX && c.maxY >= box.maxY && c.maxZ >= box.maxZ) {
                return true;
            }
        }
        return false;
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        SNAPSHOTS.clear();
    }
}
