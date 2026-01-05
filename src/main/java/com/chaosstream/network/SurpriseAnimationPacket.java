package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server → Client Packet für Surprise-Animation (Glücksrad)
 * Löst Client-seitige Spinner-Animation aus
 */
public class SurpriseAnimationPacket {
    public static final Identifier ID = new Identifier("chaosstream", "surprise_animation");

    public final String viewerName;
    public final int resultIndex;  // 0-3 (SurpriseType ordinal)
    public final long seed;        // Für deterministische Animation

    public SurpriseAnimationPacket(String viewerName, int resultIndex, long seed) {
        this.viewerName = viewerName;
        this.resultIndex = resultIndex;
        this.seed = seed;
    }

    /**
     * Schreibt Packet in Buffer
     */
    public void write(PacketByteBuf buf) {
        buf.writeString(viewerName);
        buf.writeInt(resultIndex);
        buf.writeLong(seed);
    }

    /**
     * Liest Packet aus Buffer
     */
    public static SurpriseAnimationPacket read(PacketByteBuf buf) {
        String viewerName = buf.readString();
        int resultIndex = buf.readInt();
        long seed = buf.readLong();
        return new SurpriseAnimationPacket(viewerName, resultIndex, seed);
    }
}
