package com.chaosstream.npc.goals;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathNode;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Goal das NPCs erlaubt, Eisentüren automatisch zu öffnen und zu schließen.
 *
 * VERBESSERUNG v2:
 * - Öffnet Türen im PFAD des NPCs (nicht nur direkt neben ihm)
 * - Prüft die nächsten 5 Nodes im aktuellen Pfad
 * - Schließt Türen hinter dem NPC automatisch
 */
public class AutoOpenIronDoorGoal extends Goal {
    private static final Logger LOGGER = LoggerFactory.getLogger("AutoOpenIronDoorGoal");

    private final CustomWorkerEntity entity;
    private final List<BlockPos> openedDoors = new ArrayList<>();
    private static final int CHECK_INTERVAL = 5; // Alle 5 Ticks (0.25 Sek) - schneller für besseres Pathfinding
    private static final int MAX_TRACKED_DOORS = 5;
    private static final double CLOSE_DISTANCE_SQ = 9.0; // 3 Blöcke squared (mehr Abstand)
    private static final int PATH_LOOKAHEAD = 5; // Schaue 5 Nodes im Pfad voraus

    public AutoOpenIronDoorGoal(CustomWorkerEntity entity) {
        this.entity = entity;
    }

    @Override
    public boolean canStart() {
        // PERFORMANCE: Nur alle CHECK_INTERVAL Ticks prüfen
        return entity.age % CHECK_INTERVAL == 0;
    }

    @Override
    public void tick() {
        World world = entity.getWorld();
        BlockPos entityPos = entity.getBlockPos();

        // 1. DIREKTE TÜREN: Prüfe Türen in unmittelbarer Nähe
        checkAndOpenNearbyDoors(world, entityPos);

        // 2. PFAD-TÜREN: Prüfe Türen im aktuellen Navigationspfad (VORAUS-ÖFFNEN!)
        checkAndOpenDoorsInPath(world);

        // 3. AUFRÄUMEN: Schließe Türen hinter dem NPC
        closeDistantDoors(world);
    }

    /**
     * Öffnet Türen direkt neben dem NPC (wie vorher)
     */
    private void checkAndOpenNearbyDoors(World world, BlockPos entityPos) {
        BlockPos[] checks = {
            entityPos,
            entityPos.up(), // Kopfhöhe
            entityPos.offset(entity.getHorizontalFacing()),
            entityPos.offset(entity.getHorizontalFacing()).up()
        };

        for (BlockPos pos : checks) {
            tryOpenDoor(world, pos);
        }
    }

    /**
     * NEU: Öffnet Türen im Navigationspfad des NPCs (schaut voraus!)
     */
    private void checkAndOpenDoorsInPath(World world) {
        Path path = entity.getNavigation().getCurrentPath();
        if (path == null) return;

        int currentIndex = path.getCurrentNodeIndex();
        int totalNodes = path.getLength();

        // Schaue die nächsten PATH_LOOKAHEAD Nodes an
        for (int i = currentIndex; i < Math.min(currentIndex + PATH_LOOKAHEAD, totalNodes); i++) {
            PathNode node = path.getNode(i);
            BlockPos nodePos = new BlockPos(node.x, node.y, node.z);

            // Prüfe die Position und eine Ebene höher (Türen sind 2 Blöcke hoch)
            tryOpenDoor(world, nodePos);
            tryOpenDoor(world, nodePos.up());

            // Prüfe auch benachbarte Positionen (manchmal ist der Pfad knapp neben der Tür)
            for (net.minecraft.util.math.Direction dir : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
                tryOpenDoor(world, nodePos.offset(dir));
                tryOpenDoor(world, nodePos.offset(dir).up());
            }
        }
    }

    /**
     * Versucht eine Tür an der Position zu öffnen
     */
    private void tryOpenDoor(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (!state.isOf(Blocks.IRON_DOOR)) return;

        boolean isOpen = state.get(DoorBlock.OPEN);
        if (!isOpen) {
            // Öffne die Tür
            world.setBlockState(pos, state.with(DoorBlock.OPEN, true));
            LOGGER.debug("[AutoDoor] NPC {} öffnet Eisentür an {}",
                entity.getCustomName() != null ? entity.getCustomName().getString() : "Unknown",
                pos);
        }

        // Tracke die Tür zum späteren Schließen
        if (!openedDoors.contains(pos) && openedDoors.size() < MAX_TRACKED_DOORS) {
            openedDoors.add(pos);
        }
    }

    /**
     * Schließt Türen die der NPC passiert hat
     */
    private void closeDistantDoors(World world) {
        Iterator<BlockPos> it = openedDoors.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();

            // Prüfe ob Tür noch existiert
            BlockState state = world.getBlockState(pos);
            if (!state.isOf(Blocks.IRON_DOOR)) {
                it.remove();
                continue;
            }

            // Wenn NPC weit genug weg ist (> 3 Blöcke)
            double distSq = entity.squaredDistanceTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (distSq > CLOSE_DISTANCE_SQ) {
                // Schließe Tür wenn offen
                if (state.get(DoorBlock.OPEN)) {
                    world.setBlockState(pos, state.with(DoorBlock.OPEN, false));
                    LOGGER.debug("[AutoDoor] NPC {} schließt Eisentür an {}",
                        entity.getCustomName() != null ? entity.getCustomName().getString() : "Unknown",
                        pos);
                }
                it.remove();
            }
        }
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }
}
