package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Village-Daten vom Server an
 * Wird gesendet, wenn der Client das GUI öffnet
 */
public class RequestVillageDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_village_data");

    /**
     * Deserialisierung (Server empfängt)
     * Leeres Packet - keine Daten notwendig
     */
    public static RequestVillageDataPacket read(PacketByteBuf buf) {
        return new RequestVillageDataPacket();
    }

    /**
     * Serialisierung (Client sendet)
     * Leeres Packet - keine Daten notwendig
     */
    public void write(PacketByteBuf buf) {
        // Leeres Packet - nur Request
    }
}
