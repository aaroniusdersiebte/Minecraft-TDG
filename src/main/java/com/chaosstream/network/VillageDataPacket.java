package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
     * Tower-Daten für GUI (inkl. MG5-Upgrade-Infos)
     */
    public static class TowerData {
        public UUID id;
        public BlockPos position;
        public String type;
        public String displayName;
        public int level;
        public int maxLevel;
        /** Kosten für die nächste Stufe (ResourceType-Name -> Menge), leer bei Max-Stufe */
        public Map<String, Integer> upgradeCost;
        /** Dorf hat genug Ressourcen für die nächste Stufe */
        public boolean canAfford;
        /** Anfragender Spieler darf diesen Turm aufwerten (Besitzer/Operator) */
        public boolean mayUpgrade;

        public TowerData(UUID id, BlockPos position, String type, String displayName, int level, int maxLevel,
                         Map<String, Integer> upgradeCost, boolean canAfford, boolean mayUpgrade) {
            this.id = id;
            this.position = position;
            this.type = type;
            this.displayName = displayName;
            this.level = level;
            this.maxLevel = maxLevel;
            this.upgradeCost = upgradeCost;
            this.canAfford = canAfford;
            this.mayUpgrade = mayUpgrade;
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
            UUID id = buf.readUuid();
            BlockPos pos = buf.readBlockPos();
            String type = buf.readString();
            String displayName = buf.readString();
            int level = buf.readVarInt();
            int maxLevel = buf.readVarInt();
            int costCount = buf.readVarInt();
            Map<String, Integer> cost = new LinkedHashMap<>();
            for (int c = 0; c < costCount; c++) {
                String resource = buf.readString();
                int amount = buf.readVarInt();
                cost.put(resource, amount);
            }
            boolean canAfford = buf.readBoolean();
            boolean mayUpgrade = buf.readBoolean();
            towers.add(new TowerData(id, pos, type, displayName, level, maxLevel, cost, canAfford, mayUpgrade));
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
            buf.writeUuid(tower.id);
            buf.writeBlockPos(tower.position);
            buf.writeString(tower.type);
            buf.writeString(tower.displayName);
            buf.writeVarInt(tower.level);
            buf.writeVarInt(tower.maxLevel);
            buf.writeVarInt(tower.upgradeCost.size());
            for (Map.Entry<String, Integer> entry : tower.upgradeCost.entrySet()) {
                buf.writeString(entry.getKey());
                buf.writeVarInt(entry.getValue());
            }
            buf.writeBoolean(tower.canAfford);
            buf.writeBoolean(tower.mayUpgrade);
        }

        // Revival Queue
        buf.writeVarInt(revivalQueueSize);
        buf.writeVarInt(nextRevivals.size());
        for (String name : nextRevivals) {
            buf.writeString(name);
        }
    }
}
