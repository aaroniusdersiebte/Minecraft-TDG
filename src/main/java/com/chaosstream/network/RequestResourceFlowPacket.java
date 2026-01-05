package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Resource-Flow-Daten an
 * Leeres Packet (keine Daten)
 *
 * Minecraft 1.20.1 Version (ohne CustomPayload)
 */
public class RequestResourceFlowPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_resource_flow");

    /**
     * Konstruktor
     */
    public RequestResourceFlowPacket() {
        // Leeres Packet
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static RequestResourceFlowPacket read(PacketByteBuf buf) {
        return new RequestResourceFlowPacket();  // Keine Daten
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        // Keine Daten zu schreiben
    }
}
