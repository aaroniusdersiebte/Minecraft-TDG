package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Client→Server Packet: Schickt 1-3 ausgewählte Freiwillige auf eine Quest (EXPEDITION-Tab).
 * Server validiert erneut (lebt noch? nicht bereits unterwegs?) bevor die Expedition startet.
 */
public class SendExpeditionPacket {
    public static final Identifier ID = new Identifier("chaosstream", "send_expedition");

    public final List<UUID> workerUuids;
    public final String questName;

    public SendExpeditionPacket(List<UUID> workerUuids, String questName) {
        this.workerUuids = workerUuids;
        this.questName = questName;
    }

    public static SendExpeditionPacket read(PacketByteBuf buf) {
        int count = buf.readVarInt();
        List<UUID> workerUuids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            workerUuids.add(buf.readUuid());
        }
        String questName = buf.readString();
        return new SendExpeditionPacket(workerUuids, questName);
    }

    public void write(PacketByteBuf buf) {
        buf.writeVarInt(workerUuids.size());
        for (UUID uuid : workerUuids) {
            buf.writeUuid(uuid);
        }
        buf.writeString(questName);
    }
}
