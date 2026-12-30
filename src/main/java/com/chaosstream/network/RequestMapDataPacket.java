package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Map-Daten an (Core/Spieler/NPC-Positionen)
 * Leeres Packet (keine Daten)
 */
public class RequestMapDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_map_data");

    public RequestMapDataPacket() {
        // Leeres Packet
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static RequestMapDataPacket read(PacketByteBuf buf) {
        return new RequestMapDataPacket();
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        // Keine Daten zu schreiben
    }
}
