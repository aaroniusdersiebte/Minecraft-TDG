package com.chaosstream;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Öffnet Eisentüren automatisch für Spieler.
 * Türen schließen sich wieder wenn der Spieler weit genug weg ist.
 */
public class PlayerDoorHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("PlayerDoorHandler");

    private static final int CHECK_INTERVAL = 5; // Alle 5 Ticks prüfen
    private static final double OPEN_DISTANCE = 2.0; // Tür öffnen wenn Spieler < 2 Blöcke entfernt
    private static final double CLOSE_DISTANCE = 3.0; // Schließen-Check startet ab 3 Blöcken (enger)
    private static final int CLOSE_DELAY_TICKS = 60; // 3 Sekunden Delay (20 Ticks/s)

    // Tracke welche Türen wann geschlossen werden sollen (BlockPos -> Tick when it should close)
    private static final Map<BlockPos, Long> doorCloseTimers = new HashMap<>();

    private static int tickCounter = 0;

    /**
     * Wird jeden Server-Tick aufgerufen
     */
    public static void onServerTick(ServerWorld world) {
        long currentTick = world.getServer().getTicks();
        tickCounter++;
        
        if (tickCounter >= CHECK_INTERVAL) {
            tickCounter = 0;
            // Prüfe alle Spieler für automatisches Öffnen
            for (ServerPlayerEntity player : world.getPlayers()) {
                checkDoorsNearPlayer(world, player, currentTick);
            }
        }

        // Verarbeite Schließ-Timer
        processCloseTimers(world, currentTick);
    }

    /**
     * Prüft und öffnet Türen in der Nähe eines Spielers
     */
    private static void checkDoorsNearPlayer(ServerWorld world, ServerPlayerEntity player, long currentTick) {
        BlockPos playerPos = player.getBlockPos();

        // Prüfe Blöcke im Umkreis von 2 Blöcken
        for (int x = -2; x <= 2; x++) {
            for (int y = -1; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos checkPos = playerPos.add(x, y, z);
                    BlockState state = world.getBlockState(checkPos);

                    if (state.isOf(Blocks.IRON_DOOR)) {
                        double distance = Math.sqrt(player.squaredDistanceTo(
                            checkPos.getX() + 0.5,
                            checkPos.getY(),
                            checkPos.getZ() + 0.5
                        ));

                        if (distance <= OPEN_DISTANCE) {
                            boolean isOpen = state.get(DoorBlock.OPEN);
                            if (!isOpen) {
                                world.setBlockState(checkPos, state.with(DoorBlock.OPEN, true));
                                LOGGER.debug("[PlayerDoor] Tür automatisch geöffnet an {}", checkPos);
                            }
                            // Reset/Extend Timer solange Spieler nah dran ist
                            doorCloseTimers.put(checkPos, currentTick + CLOSE_DELAY_TICKS);
                        } else if (distance > OPEN_DISTANCE && distance <= CLOSE_DISTANCE) {
                             // Wenn in "Grauzone", stelle sicher dass Timer läuft falls offen
                             if (state.get(DoorBlock.OPEN) && !doorCloseTimers.containsKey(checkPos)) {
                                 doorCloseTimers.put(checkPos, currentTick + CLOSE_DELAY_TICKS);
                             }
                        }
                    }
                }
            }
        }
    }

    /**
     * Verarbeitet die Schließ-Timer für geöffnete Türen
     */
    private static void processCloseTimers(ServerWorld world, long currentTick) {
        Iterator<Map.Entry<BlockPos, Long>> it = doorCloseTimers.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<BlockPos, Long> entry = it.next();
            BlockPos doorPos = entry.getKey();
            long closeAtTick = entry.getValue();

            // Prüfe ob Zeit abgelaufen ist
            if (currentTick >= closeAtTick) {
                BlockState state = world.getBlockState(doorPos);
                
                // Prüfe ob Tür noch existiert und offen ist
                if (state.isOf(Blocks.IRON_DOOR)) {
                    if (state.get(DoorBlock.OPEN)) {
                        // Letzter Check: Ist wirklich KEIN Spieler mehr im Weg?
                        boolean anyoneBlocking = false;
                        for (ServerPlayerEntity player : world.getPlayers()) {
                            if (player.getBlockPos().equals(doorPos) || player.getBlockPos().up().equals(doorPos)) {
                                anyoneBlocking = true;
                                break;
                            }
                        }

                        if (!anyoneBlocking) {
                            world.setBlockState(doorPos, state.with(DoorBlock.OPEN, false));
                            LOGGER.debug("[PlayerDoor] Tür automatisch geschlossen an {}", doorPos);
                            it.remove();
                        } else {
                            // Spieler blockiert Tür, verschiebe Schließen
                            doorCloseTimers.put(doorPos, currentTick + 20); // 1 Sekunde mehr
                        }
                    } else {
                        // Tür ist bereits zu
                        it.remove();
                    }
                } else {
                    // Block ist keine Eisentür mehr
                    it.remove();
                }
            }
        }
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        doorCloseTimers.clear();
        tickCounter = 0;
    }
}
