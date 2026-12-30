package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server→Client Packet: Live-Positionen für den MAP-Tab im Village Terminal
 * Enthält: Village Core Position, Spieler-Positionen, NPC-Positionen (nur ACTIVE)
 */
public class MapDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "map_data");

    public final boolean hasCore;
    public final BlockPos corePos;
    public final List<PlayerEntry> players;
    public final List<NpcEntry> npcs;

    public static class PlayerEntry {
        public final UUID uuid;
        public final String name;
        public final BlockPos pos;

        public PlayerEntry(UUID uuid, String name, BlockPos pos) {
            this.uuid = uuid;
            this.name = name;
            this.pos = pos;
        }
    }

    public static class NpcEntry {
        public final UUID workerUUID;
        public final String viewerName;
        public final String jobClass;
        public final BlockPos pos;
        public final int currentHP;
        public final int maxHP;

        public NpcEntry(UUID workerUUID, String viewerName, String jobClass, BlockPos pos, int currentHP, int maxHP) {
            this.workerUUID = workerUUID;
            this.viewerName = viewerName;
            this.jobClass = jobClass;
            this.pos = pos;
            this.currentHP = currentHP;
            this.maxHP = maxHP;
        }
    }

    public MapDataPacket(boolean hasCore, BlockPos corePos, List<PlayerEntry> players, List<NpcEntry> npcs) {
        this.hasCore = hasCore;
        this.corePos = corePos;
        this.players = players;
        this.npcs = npcs;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static MapDataPacket read(PacketByteBuf buf) {
        boolean hasCore = buf.readBoolean();
        BlockPos corePos = hasCore ? buf.readBlockPos() : BlockPos.ORIGIN;

        int playerCount = buf.readVarInt();
        List<PlayerEntry> players = new ArrayList<>();
        for (int i = 0; i < playerCount; i++) {
            UUID uuid = buf.readUuid();
            String name = buf.readString();
            BlockPos pos = buf.readBlockPos();
            players.add(new PlayerEntry(uuid, name, pos));
        }

        int npcCount = buf.readVarInt();
        List<NpcEntry> npcs = new ArrayList<>();
        for (int i = 0; i < npcCount; i++) {
            UUID workerUUID = buf.readUuid();
            String viewerName = buf.readString();
            String jobClass = buf.readString();
            BlockPos pos = buf.readBlockPos();
            int currentHP = buf.readVarInt();
            int maxHP = buf.readVarInt();
            npcs.add(new NpcEntry(workerUUID, viewerName, jobClass, pos, currentHP, maxHP));
        }

        return new MapDataPacket(hasCore, corePos, players, npcs);
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeBoolean(hasCore);
        if (hasCore) {
            buf.writeBlockPos(corePos);
        }

        buf.writeVarInt(players.size());
        for (PlayerEntry p : players) {
            buf.writeUuid(p.uuid);
            buf.writeString(p.name);
            buf.writeBlockPos(p.pos);
        }

        buf.writeVarInt(npcs.size());
        for (NpcEntry n : npcs) {
            buf.writeUuid(n.workerUUID);
            buf.writeString(n.viewerName);
            buf.writeString(n.jobClass);
            buf.writeBlockPos(n.pos);
            buf.writeVarInt(n.currentHP);
            buf.writeVarInt(n.maxHP);
        }
    }
}
