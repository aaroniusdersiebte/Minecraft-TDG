package com.chaosstream.npc.goals;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CampfireBlock;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Stuck-Erkennung für laufende NPCs (eine Instanz pro Goal).
 *
 * Solange die Navigation aktiv ist, wird alle {@link #WINDOW_TICKS} Ticks geprüft, ob der NPC
 * mindestens {@link #MIN_PROGRESS} Block vorangekommen ist. Wenn nicht:
 * 1. + 2. Fenster → {@link Action#REPATH} (Goal pfadet neu)
 * 3. Fenster → {@link Action#UNSTUCK}: Sprung + (falls möglich) kurzer Teleport auf einen sicheren
 *    Block max. {@link #MAX_TELEPORT} Blöcke Richtung Ziel (bzw. Goal-eigene Logik, z. B. Teleport zum Owner).
 *
 * Bei stehender Navigation (z. B. in Angriffsreichweite) wird das Fenster zurückgesetzt → keine Fehlalarme.
 */
public class StuckDetector {
    /** Prüf-Fenster in Ticks (3 s). */
    public static final int WINDOW_TICKS = 60;
    /** Mindestfortschritt pro Fenster in Blöcken. */
    public static final double MIN_PROGRESS = 1.0;
    /** Anzahl Repath-Versuche vor der Eskalation. */
    public static final int MAX_REPATHS = 2;
    /** Maximale Teleport-Distanz in Blöcken. */
    public static final int MAX_TELEPORT = 4;

    /** Ergebnis eines Ticks. */
    public enum Action {
        /** Alles in Ordnung. */
        NONE,
        /** Kein Fortschritt – Goal soll neu pathen. */
        REPATH,
        /** Weiterhin kein Fortschritt – Goal soll {@link #unstuck} ausführen (oder eigene Logik). */
        UNSTUCK
    }

    private Vec3d windowStart = null;
    private int windowTicks = 0;
    private int failedWindows = 0;

    /** Setzt den Detektor zurück (in start()/stop() und nach Zielwechsel aufrufen). */
    public void reset() {
        windowStart = null;
        windowTicks = 0;
        failedWindows = 0;
    }

    /**
     * Pro Tick aufrufen, solange das Goal läuft.
     *
     * @param mob laufender NPC
     * @return empfohlene Aktion
     */
    public Action tick(MobEntity mob) {
        if (mob.getNavigation().isIdle()) {
            // Steht absichtlich (Angriff, Ankunft) → kein Stuck
            windowStart = null;
            windowTicks = 0;
            return Action.NONE;
        }
        if (windowStart == null) {
            windowStart = mob.getPos();
            windowTicks = 0;
            return Action.NONE;
        }
        if (++windowTicks < WINDOW_TICKS) {
            return Action.NONE;
        }
        // Fenster abgelaufen → Fortschritt bewerten (horizontal + vertikal)
        double moved = mob.getPos().distanceTo(windowStart);
        windowStart = mob.getPos();
        windowTicks = 0;
        if (moved >= MIN_PROGRESS) {
            failedWindows = 0;
            return Action.NONE;
        }
        failedWindows++;
        if (failedWindows <= MAX_REPATHS) {
            return Action.REPATH;
        }
        failedWindows = 0;
        return Action.UNSTUCK;
    }

    /**
     * Standard-Befreiung: springen und auf einen sicheren Block max. 4 Blöcke Richtung Ziel teleportieren.
     *
     * @param mob  festhängender NPC
     * @param goal Zielpunkt (Gegner, Posten …)
     * @return true wenn teleportiert wurde
     */
    public static boolean unstuck(MobEntity mob, Vec3d goal) {
        mob.getJumpControl().setActive();
        BlockPos safe = findSafeTowards(mob.getWorld(), mob.getBlockPos(), goal, MAX_TELEPORT);
        if (safe == null) {
            return false;
        }
        mob.getNavigation().stop();
        mob.requestTeleport(safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5);
        if (mob.getWorld() instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(ParticleTypes.PORTAL,
                mob.getX(), mob.getY() + 1.0, mob.getZ(), 12, 0.3, 0.5, 0.3, 0.05);
        }
        return true;
    }

    /**
     * Sucht von weit nach nah einen sicheren Block in Richtung Ziel.
     *
     * @param world   Welt
     * @param from    Startposition
     * @param goal    Zielpunkt
     * @param maxDist maximale horizontale Distanz
     * @return sicherer Block oder null
     */
    public static BlockPos findSafeTowards(World world, BlockPos from, Vec3d goal, int maxDist) {
        double dx = goal.x - (from.getX() + 0.5);
        double dz = goal.z - (from.getZ() + 0.5);
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.5) {
            return null;
        }
        dx /= len;
        dz /= len;
        int steps = (int) Math.min(maxDist, Math.floor(len));
        for (int d = steps; d >= 1; d--) {
            int x = (int) Math.floor(from.getX() + 0.5 + dx * d);
            int z = (int) Math.floor(from.getZ() + 0.5 + dz * d);
            BlockPos found = findStandableY(world, new BlockPos(x, from.getY(), z), 2);
            if (found != null && isLineClear(world, from, dx, dz, d)) {
                return found;
            }
        }
        return null;
    }

    /**
     * Prüft, ob die Strecke bis (ausschließlich) Schritt {@code d} frei ist (Füße + Kopf), damit nicht
     * durch Mauern teleportiert wird. Ein Schritt gilt als frei, wenn auf Höhe 0 oder +1 (Stufe) Platz ist.
     */
    private static boolean isLineClear(World world, BlockPos from, double dx, double dz, int d) {
        for (int i = 1; i < d; i++) {
            int x = (int) Math.floor(from.getX() + 0.5 + dx * i);
            int z = (int) Math.floor(from.getZ() + 0.5 + dz * i);
            BlockPos feet = new BlockPos(x, from.getY(), z);
            boolean level = isFree(world, feet) && isFree(world, feet.up());
            boolean step = isFree(world, feet.up()) && isFree(world, feet.up(2));
            if (!level && !step) {
                return false;
            }
        }
        return true;
    }

    /**
     * Sucht in der Spalte ab {@code around} (±range, nahe Höhen zuerst) einen begehbaren Block.
     *
     * @param world  Welt
     * @param around Ausgangsposition
     * @param range  Suchbereich in Y
     * @return begehbare Position (Füße) oder null
     */
    public static BlockPos findStandableY(World world, BlockPos around, int range) {
        if (isSafeStandPos(world, around)) return around;
        for (int dy = 1; dy <= range; dy++) {
            BlockPos up = around.up(dy);
            if (isSafeStandPos(world, up)) return up;
            BlockPos down = around.down(dy);
            if (isSafeStandPos(world, down)) return down;
        }
        return null;
    }

    /**
     * Sicherer Standplatz: fester Block darunter, 2 Luft-/Passierblöcke ohne Flüssigkeit, keine Gefahrenblöcke.
     *
     * @param world Welt
     * @param pos   Fußposition
     * @return true wenn sicher
     */
    public static boolean isSafeStandPos(World world, BlockPos pos) {
        if (!world.isChunkLoaded(pos)) return false;
        BlockPos below = pos.down();
        BlockState ground = world.getBlockState(below);
        if (!ground.isSideSolidFullSquare(world, below, Direction.UP)) return false;
        if (ground.isOf(Blocks.MAGMA_BLOCK) || ground.getBlock() instanceof CampfireBlock) return false;
        return isFree(world, pos) && isFree(world, pos.up());
    }

    private static boolean isFree(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (!state.getCollisionShape(world, pos).isEmpty()) return false;
        if (!state.getFluidState().isEmpty()) return false;
        return !(state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE) || state.isOf(Blocks.LAVA)
            || state.isOf(Blocks.SWEET_BERRY_BUSH) || state.isOf(Blocks.COBWEB)
            || state.getBlock() instanceof CampfireBlock);
    }
}
