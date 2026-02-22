package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.UUID;

/**
 * Client→Server Packet: NPC-Aktionen aus Detail-Screen
 * Ermöglicht Follow, Unfollow, AI-Reset und Klassenwechsel
 */
public class NPCActionPacket {
    public static final Identifier ID = new Identifier("chaosstream", "npc_action");

    public enum Action {
        FOLLOW,
        UNFOLLOW,
        RESET_AI,
        CHANGE_CLASS,
        HEAL_NPC
    }

    public final UUID workerUUID;
    public final Action action;
    public final String targetClass;  // Nur bei CHANGE_CLASS verwendet (z.B. "healer", "blacksmith")

    public NPCActionPacket(UUID workerUUID, Action action) {
        this(workerUUID, action, null);
    }

    public NPCActionPacket(UUID workerUUID, Action action, String targetClass) {
        this.workerUUID = workerUUID;
        this.action = action;
        this.targetClass = targetClass;
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeUuid(workerUUID);
        buf.writeEnumConstant(action);
        buf.writeBoolean(targetClass != null);
        if (targetClass != null) {
            buf.writeString(targetClass);
        }
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static NPCActionPacket read(PacketByteBuf buf) {
        UUID workerUUID = buf.readUuid();
        Action action = buf.readEnumConstant(Action.class);
        String targetClass = buf.readBoolean() ? buf.readString() : null;
        return new NPCActionPacket(workerUUID, action, targetClass);
    }
}
