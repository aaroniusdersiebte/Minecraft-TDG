package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server→Client Packet: Follower-Modus-Status für HUD-Icon
 * Wird gesendet wenn der Modus gewechselt wird oder Follower zugewiesen/entfernt werden
 */
public class FollowerModePacket {
    public static final Identifier ID = new Identifier("chaosstream", "follower_mode");

    public final boolean isAggressive;   // true = AGGRESSIVE, false = DEFENSIVE
    public final int followerCount;      // Anzahl aktiver Follower

    /**
     * Konstruktor
     */
    public FollowerModePacket(boolean isAggressive, int followerCount) {
        this.isAggressive = isAggressive;
        this.followerCount = followerCount;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static FollowerModePacket read(PacketByteBuf buf) {
        boolean isAggressive = buf.readBoolean();
        int followerCount = buf.readVarInt();
        return new FollowerModePacket(isAggressive, followerCount);
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeBoolean(isAggressive);
        buf.writeVarInt(followerCount);
    }
}
