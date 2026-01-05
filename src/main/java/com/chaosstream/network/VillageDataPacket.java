package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * Server→Client Packet: Village- und Tower-Daten für GUI
 * Enthält: Village Core Position/HP, Tower-Positionen, Revival-Queue
 */
public class VillageDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "village_data");

    // Village Core
    public final BlockPos corePos;
    public final int coreHP;
    public final int coreMaxHP;

    // Tower-Daten
    public final List<TowerData> towers;

    // Revival-Queue
    public final int revivalQueueSize;
    public final List<String> nextRevivals; // Namen der nächsten 5 NPCs in der Queue

    /**
     * Tower-Daten für GUI
     */
    public static class TowerData {
        public BlockPos position;
        public String type;
        public int level;

        public TowerData(BlockPos position, String type, int level) {
            this.position = position;
            this.type = type;
            this.level = level;
        }
    }

    public VillageDataPacket(
        BlockPos corePos,
        int coreHP,
        int coreMaxHP,
        List<TowerData> towers,
        int revivalQueueSize,
        List<String> nextRevivals
    ) {
        this.corePos = corePos;
        this.coreHP = coreHP;
        this.coreMaxHP = coreMaxHP;
        this.towers = towers;
        this.revivalQueueSize = revivalQueueSize;
        this.nextRevivals = nextRevivals;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static VillageDataPacket read(PacketByteBuf buf) {
        // Village Core
        BlockPos corePos = buf.readBlockPos();
        int coreHP = buf.readVarInt();
        int coreMaxHP = buf.readVarInt();

        // Towers
        int towerCount = buf.readVarInt();
        List<TowerData> towers = new ArrayList<>();
        for (int i = 0; i < towerCount; i++) {
            BlockPos pos = buf.readBlockPos();
            String type = buf.readString();
            int level = buf.readVarInt();
            towers.add(new TowerData(pos, type, level));
        }

        // Revival Queue
        int revivalQueueSize = buf.readVarInt();
        int nextRevivalCount = buf.readVarInt();
        List<String> nextRevivals = new ArrayList<>();
        for (int i = 0; i < nextRevivalCount; i++) {
            nextRevivals.add(buf.readString());
        }

        return new VillageDataPacket(corePos, coreHP, coreMaxHP, towers, revivalQueueSize, nextRevivals);
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        // Village Core
        buf.writeBlockPos(corePos);
        buf.writeVarInt(coreHP);
        buf.writeVarInt(coreMaxHP);

        // Towers
        buf.writeVarInt(towers.size());
        for (TowerData tower : towers) {
            buf.writeBlockPos(tower.position);
            buf.writeString(tower.type);
            buf.writeVarInt(tower.level);
        }

        // Revival Queue
        buf.writeVarInt(revivalQueueSize);
        buf.writeVarInt(nextRevivals.size());
        for (String name : nextRevivals) {
            buf.writeString(name);
        }
    }
}
