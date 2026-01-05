package com.chaosstream.network;

import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.economy.ResourceType;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.*;

/**
 * Server→Client Packet: Resource-Flow-Daten für Overlay
 * Enthält: Alle 9 Ressourcen mit Produktion, Verbrauch, Netto-Raten
 * Plus: NPC-Counts, Mauer-Status, Engpässe
 *
 * Minecraft 1.20.1 Version (ohne CustomPayload)
 */
public class ResourceFlowDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "resource_flow_data");

    // Ressourcen-Daten
    public final Map<ResourceType, ResourceFlowData> resources;

    // NPC-Statistiken
    public final int totalNPCs;
    public final int fighterCount;
    public final int healerCount;

    // Struktur-Status
    public final int wallHealthPercent;
    public final int coreHealthPercent;
    public final int wallBlocksMissing;
    public final int towerCount;

    // Engpässe
    public final List<BottleneckData> bottlenecks;

    // Revival-Daten (NEU)
    public final String currentlyRevivingName;  // Name des NPCs der gerade wiederbelebt wird
    public final String currentlyRevivingClass; // Klasse des NPCs
    public final int revivalRemainingSeconds;   // Verbleibende Zeit in Sekunden
    public final int revivalTotalSeconds;       // Gesamtzeit für Revival
    public final List<String> revivalQueue;     // Nächste NPCs in der Warteschlange (max 3)
    public final int revivalQueueSize;          // Gesamtgröße der Queue

    /**
     * Daten für eine einzelne Ressource
     */
    public static class ResourceFlowData {
        public final int currentStock;
        public final double productionRate;   // pro Minute
        public final double consumptionRate;  // pro Minute
        public final double netRate;          // Produktion - Verbrauch
        public final String mainProducer;     // "STONE_MINER"
        public final String mainConsumer;     // "TOWER_RELOAD"

        public ResourceFlowData(int currentStock, double productionRate, double consumptionRate,
                               double netRate, String mainProducer, String mainConsumer) {
            this.currentStock = currentStock;
            this.productionRate = productionRate;
            this.consumptionRate = consumptionRate;
            this.netRate = netRate;
            this.mainProducer = mainProducer;
            this.mainConsumer = mainConsumer;
        }
    }

    /**
     * Engpass-Daten
     */
    public static class BottleneckData {
        public final ResourceType resource;
        public final String cause;
        public final int severity;  // 1=Warning, 2=Critical, 3=Blocked
        public final String recommendation;

        public BottleneckData(ResourceType resource, String cause, int severity, String recommendation) {
            this.resource = resource;
            this.cause = cause;
            this.severity = severity;
            this.recommendation = recommendation;
        }
    }

    /**
     * Konstruktor
     */
    public ResourceFlowDataPacket(
        Map<ResourceType, ResourceFlowData> resources,
        int totalNPCs, int fighterCount, int healerCount,
        int wallHealthPercent, int coreHealthPercent, int wallBlocksMissing, int towerCount,
        List<BottleneckData> bottlenecks,
        String currentlyRevivingName, String currentlyRevivingClass,
        int revivalRemainingSeconds, int revivalTotalSeconds,
        List<String> revivalQueue, int revivalQueueSize
    ) {
        this.resources = resources;
        this.totalNPCs = totalNPCs;
        this.fighterCount = fighterCount;
        this.healerCount = healerCount;
        this.wallHealthPercent = wallHealthPercent;
        this.coreHealthPercent = coreHealthPercent;
        this.wallBlocksMissing = wallBlocksMissing;
        this.towerCount = towerCount;
        this.bottlenecks = bottlenecks;
        this.currentlyRevivingName = currentlyRevivingName;
        this.currentlyRevivingClass = currentlyRevivingClass;
        this.revivalRemainingSeconds = revivalRemainingSeconds;
        this.revivalTotalSeconds = revivalTotalSeconds;
        this.revivalQueue = revivalQueue;
        this.revivalQueueSize = revivalQueueSize;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static ResourceFlowDataPacket read(PacketByteBuf buf) {
        // Ressourcen lesen
        Map<ResourceType, ResourceFlowData> resources = new EnumMap<>(ResourceType.class);
        int resourceCount = buf.readVarInt();
        for (int i = 0; i < resourceCount; i++) {
            ResourceType type = buf.readEnumConstant(ResourceType.class);
            int currentStock = buf.readVarInt();
            double productionRate = buf.readDouble();
            double consumptionRate = buf.readDouble();
            double netRate = buf.readDouble();
            String mainProducer = buf.readString();
            String mainConsumer = buf.readString();

            resources.put(type, new ResourceFlowData(
                currentStock, productionRate, consumptionRate, netRate,
                mainProducer, mainConsumer
            ));
        }

        // NPC-Stats lesen
        int totalNPCs = buf.readVarInt();
        int fighterCount = buf.readVarInt();
        int healerCount = buf.readVarInt();

        // Struktur-Status lesen
        int wallHealthPercent = buf.readVarInt();
        int coreHealthPercent = buf.readVarInt();
        int wallBlocksMissing = buf.readVarInt();
        int towerCount = buf.readVarInt();

        // Engpässe lesen
        List<BottleneckData> bottlenecks = new ArrayList<>();
        int bottleneckCount = buf.readVarInt();
        for (int i = 0; i < bottleneckCount; i++) {
            ResourceType resource = buf.readEnumConstant(ResourceType.class);
            String cause = buf.readString();
            int severity = buf.readVarInt();
            String recommendation = buf.readString();
            bottlenecks.add(new BottleneckData(resource, cause, severity, recommendation));
        }

        // Revival-Daten lesen
        String currentlyRevivingName = buf.readString();
        if (currentlyRevivingName.isEmpty()) currentlyRevivingName = null;
        String currentlyRevivingClass = buf.readString();
        if (currentlyRevivingClass.isEmpty()) currentlyRevivingClass = null;
        int revivalRemainingSeconds = buf.readVarInt();
        int revivalTotalSeconds = buf.readVarInt();
        int revivalQueueCount = buf.readVarInt();
        List<String> revivalQueue = new ArrayList<>();
        for (int i = 0; i < revivalQueueCount; i++) {
            revivalQueue.add(buf.readString());
        }
        int revivalQueueSize = buf.readVarInt();

        return new ResourceFlowDataPacket(
            resources, totalNPCs, fighterCount, healerCount,
            wallHealthPercent, coreHealthPercent, wallBlocksMissing, towerCount, bottlenecks,
            currentlyRevivingName, currentlyRevivingClass,
            revivalRemainingSeconds, revivalTotalSeconds, revivalQueue, revivalQueueSize
        );
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        // Ressourcen schreiben
        buf.writeVarInt(resources.size());
        resources.forEach((type, data) -> {
            buf.writeEnumConstant(type);
            buf.writeVarInt(data.currentStock);
            buf.writeDouble(data.productionRate);
            buf.writeDouble(data.consumptionRate);
            buf.writeDouble(data.netRate);
            buf.writeString(data.mainProducer);
            buf.writeString(data.mainConsumer);
        });

        // NPC-Stats schreiben
        buf.writeVarInt(totalNPCs);
        buf.writeVarInt(fighterCount);
        buf.writeVarInt(healerCount);

        // Struktur-Status schreiben
        buf.writeVarInt(wallHealthPercent);
        buf.writeVarInt(coreHealthPercent);
        buf.writeVarInt(wallBlocksMissing);
        buf.writeVarInt(towerCount);

        // Engpässe schreiben
        buf.writeVarInt(bottlenecks.size());
        bottlenecks.forEach(b -> {
            buf.writeEnumConstant(b.resource);
            buf.writeString(b.cause);
            buf.writeVarInt(b.severity);
            buf.writeString(b.recommendation);
        });

        // Revival-Daten schreiben
        buf.writeString(currentlyRevivingName != null ? currentlyRevivingName : "");
        buf.writeString(currentlyRevivingClass != null ? currentlyRevivingClass : "");
        buf.writeVarInt(revivalRemainingSeconds);
        buf.writeVarInt(revivalTotalSeconds);
        buf.writeVarInt(revivalQueue.size());
        revivalQueue.forEach(buf::writeString);
        buf.writeVarInt(revivalQueueSize);
    }
}
