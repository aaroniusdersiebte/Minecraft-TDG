package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.UUID;

/**
 * Client→Server Packet: Fordert NPC-Detail-Daten an
 * Enthält die UUID des gewünschten NPCs
 */
public class RequestNPCDetailPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_npc_detail");

    public final UUID workerUUID;

    /**
     * Konstruktor
     */
    public RequestNPCDetailPacket(UUID workerUUID) {
        this.workerUUID = workerUUID;
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static RequestNPCDetailPacket read(PacketByteBuf buf) {
        UUID uuid = buf.readUuid();
        return new RequestNPCDetailPacket(uuid);
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeUuid(workerUUID);
    }
}
