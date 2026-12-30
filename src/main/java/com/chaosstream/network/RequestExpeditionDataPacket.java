package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Expeditions-Daten an (Freiwilligen-Pool + aktive Expeditionen)
 * Leeres Packet (keine Daten)
 */
public class RequestExpeditionDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_expedition_data");

    public RequestExpeditionDataPacket() {
        // Leeres Packet
    }

    public static RequestExpeditionDataPacket read(PacketByteBuf buf) {
        return new RequestExpeditionDataPacket();
    }

    public void write(PacketByteBuf buf) {
        // Keine Daten zu schreiben
    }
}
