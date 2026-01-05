package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Economy-Daten an
 * Leeres Packet (keine Daten)
 *
 * Minecraft 1.20.1 Version (ohne CustomPayload)
 */
public class RequestEconomyDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_economy_data");

    /**
     * Konstruktor
     */
    public RequestEconomyDataPacket() {
        // Leeres Packet
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static RequestEconomyDataPacket read(PacketByteBuf buf) {
        return new RequestEconomyDataPacket();  // Keine Daten
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        // Keine Daten zu schreiben
    }
}
