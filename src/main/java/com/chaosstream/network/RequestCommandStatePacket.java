package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Fordert Command-Menü-Status an (Toggle-States)
 * Leeres Packet (keine Daten)
 */
public class RequestCommandStatePacket {
    public static final Identifier ID = new Identifier("chaosstream", "request_command_state");

    public RequestCommandStatePacket() {
        // Leeres Packet
    }

    public static RequestCommandStatePacket read(PacketByteBuf buf) {
        return new RequestCommandStatePacket();
    }

    public void write(PacketByteBuf buf) {
        // Keine Daten zu schreiben
    }
}
