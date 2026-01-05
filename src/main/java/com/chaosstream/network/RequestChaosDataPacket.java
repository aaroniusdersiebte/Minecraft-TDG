package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Chaos-Daten vom Server an
 * Wird gesendet, wenn der Client das GUI öffnet
 */
public class RequestChaosDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_chaos_data");

    /**
     * Deserialisierung (Server empfängt)
     * Leeres Packet - keine Daten notwendig
     */
    public static RequestChaosDataPacket read(PacketByteBuf buf) {
        return new RequestChaosDataPacket();
    }

    /**
     * Serialisierung (Client sendet)
     * Leeres Packet - keine Daten notwendig
     */
    public void write(PacketByteBuf buf) {
        // Leeres Packet - nur Request
    }
}
