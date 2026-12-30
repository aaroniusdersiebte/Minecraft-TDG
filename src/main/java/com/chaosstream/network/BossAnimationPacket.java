package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server → Client Packet für Boss-Auswahl-Animation (Boss-Glücksrad, Wave 5).
 * Löst Client-seitige Spinner-Animation aus (siehe SurpriseAnimationPacket-Vorbild).
 */
public class BossAnimationPacket {
    public static final Identifier ID = new Identifier("chaosstream", "boss_animation");

    public final int resultIndex; // BossType Ordinal
    public final long seed;       // Für deterministische Animation

    public BossAnimationPacket(int resultIndex, long seed) {
        this.resultIndex = resultIndex;
        this.seed = seed;
    }

    public void write(PacketByteBuf buf) {
        buf.writeInt(resultIndex);
        buf.writeLong(seed);
    }

    public static BossAnimationPacket read(PacketByteBuf buf) {
        int resultIndex = buf.readInt();
        long seed = buf.readLong();
        return new BossAnimationPacket(resultIndex, seed);
    }
}
