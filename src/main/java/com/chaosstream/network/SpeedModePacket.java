package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

public class SpeedModePacket {
    public static final Identifier ID = new Identifier("chaosstream", "speed_mode");

    public final boolean enabled;
    public final int level;
    public final double chatSpeed;
    public final double baseline;

    public SpeedModePacket(boolean enabled, int level, double chatSpeed, double baseline) {
        this.enabled = enabled;
        this.level = level;
        this.chatSpeed = chatSpeed;
        this.baseline = baseline;
    }

    public void write(PacketByteBuf buf) {
        buf.writeBoolean(enabled);
        buf.writeInt(level);
        buf.writeDouble(chatSpeed);
        buf.writeDouble(baseline);
    }

    public static SpeedModePacket read(PacketByteBuf buf) {
        boolean enabled = buf.readBoolean();
        int level = buf.readInt();
        double chatSpeed = buf.readDouble();
        double baseline = buf.readDouble();
        return new SpeedModePacket(enabled, level, chatSpeed, baseline);
    }
}
