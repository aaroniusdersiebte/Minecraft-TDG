package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/**
 * Client→Server Packet: Schickt einen Worker-NPC zu einem Zielpunkt (Klick auf MAP-Tab)
 */
public class PatrolCommandPacket {
    public static final Identifier ID = new Identifier("chaosstream", "patrol_command");

    public final UUID workerUUID;
    public final BlockPos target;

    public PatrolCommandPacket(UUID workerUUID, BlockPos target) {
        this.workerUUID = workerUUID;
        this.target = target;
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeUuid(workerUUID);
        buf.writeBlockPos(target);
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static PatrolCommandPacket read(PacketByteBuf buf) {
        UUID workerUUID = buf.readUuid();
        BlockPos target = buf.readBlockPos();
        return new PatrolCommandPacket(workerUUID, target);
    }
}
