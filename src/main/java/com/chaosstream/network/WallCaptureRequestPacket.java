package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * C2S Packet: Streamer/Host erfasst die Mauer-Blueprint neu (ersetzt manuellen /chaos setwall-Aufruf).
 * Server-seitig auf Operatoren beschränkt (siehe NetworkHandler).
 */
public class WallCaptureRequestPacket {
    public static final Identifier ID = new Identifier("chaosstream", "wall_capture_request");

    public final int radius;

    public WallCaptureRequestPacket(int radius) {
        this.radius = radius;
    }

    public void write(PacketByteBuf buf) {
        buf.writeInt(radius);
    }

    public static WallCaptureRequestPacket read(PacketByteBuf buf) {
        return new WallCaptureRequestPacket(buf.readInt());
    }
}
