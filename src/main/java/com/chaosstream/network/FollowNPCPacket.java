package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.UUID;

/**
 * Client→Server Packet: Follow/Unfollow NPC aus GUI
 * Ermöglicht interaktives Follower-Management ohne Commands
 */
public class FollowNPCPacket {
    public static final Identifier ID = new Identifier("chaosstream", "follow_npc");

    public final UUID workerUUID;
    public final boolean follow;  // true = follow, false = unfollow

    public FollowNPCPacket(UUID workerUUID, boolean follow) {
        this.workerUUID = workerUUID;
        this.follow = follow;
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeUuid(workerUUID);
        buf.writeBoolean(follow);
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static FollowNPCPacket read(PacketByteBuf buf) {
        UUID workerUUID = buf.readUuid();
        boolean follow = buf.readBoolean();
        return new FollowNPCPacket(workerUUID, follow);
    }
}
