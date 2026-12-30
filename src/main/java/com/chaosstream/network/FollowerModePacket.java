package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Server→Client Packet: Follower-Modus-Status + Follower-Liste für HUD
 */
public class FollowerModePacket {
    public static final Identifier ID = new Identifier("chaosstream", "follower_mode");

    public final boolean isAggressive;
    public final int followerCount;
    public final List<FollowerInfo> followers;

    public static class FollowerInfo {
        public final String name;
        public final int currentHp;
        public final int maxHp;

        public FollowerInfo(String name, int currentHp, int maxHp) {
            this.name = name;
            this.currentHp = currentHp;
            this.maxHp = maxHp;
        }
    }

    public FollowerModePacket(boolean isAggressive, List<FollowerInfo> followers) {
        this.isAggressive = isAggressive;
        this.followers = followers;
        this.followerCount = followers.size();
    }

    public static FollowerModePacket read(PacketByteBuf buf) {
        boolean isAggressive = buf.readBoolean();
        int count = buf.readVarInt();
        List<FollowerInfo> followers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String name = buf.readString();
            int currentHp = buf.readVarInt();
            int maxHp = buf.readVarInt();
            followers.add(new FollowerInfo(name, currentHp, maxHp));
        }
        return new FollowerModePacket(isAggressive, followers);
    }

    public void write(PacketByteBuf buf) {
        buf.writeBoolean(isAggressive);
        buf.writeVarInt(followers.size());
        for (FollowerInfo fi : followers) {
            buf.writeString(fi.name);
            buf.writeVarInt(fi.currentHp);
            buf.writeVarInt(fi.maxHp);
        }
    }
}
