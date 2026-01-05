package com.chaosstream.network;

import com.chaosstream.economy.ResourceType;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.*;
import com.chaosstream.npc.stats.NPCStat;

/**
 * Server→Client Packet: Economy-Daten für GUI
 * Enthält: Ressourcen, Worker-Liste, Produktionsraten
 *
 * Minecraft 1.20.1 Version (ohne CustomPayload)
 */
public class EconomyDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "economy_data");

    // Daten
    public final Map<ResourceType, Integer> resources;
    public final List<WorkerData> workers;
    public final Map<ResourceType, Double> productionRates;

    /**
     * Worker-Daten für GUI (erweitert für interaktive NPC-Liste)
     */
    public static class WorkerData {
        // Basis-Infos
        public String name;
        public String jobClass;
        public String workplace;
        public String status;

        // Neue Felder für UI-Interaktion
        public UUID workerUUID;          // Für Follow-Commands
        public int level;
        public int xp;
        public int xpForNextLevel;
        public int currentHP;
        public int maxHP;
        public int kills;
        public int damageDealt;
        public boolean isFollowing;
        public UUID followingPlayerUUID; // UUID des Spielers dem gefolgt wird (null wenn frei)
        public Map<NPCStat, Integer> stats; // Stats für Tooltip

        // Einfacher Konstruktor (Abwärtskompatibilität)
        public WorkerData(String name, String jobClass, String workplace, String status) {
            this.name = name;
            this.jobClass = jobClass;
            this.workplace = workplace;
            this.status = status;
            this.workerUUID = null;
            this.level = 1;
            this.xp = 0;
            this.xpForNextLevel = 100;
            this.currentHP = 20;
            this.maxHP = 20;
            this.kills = 0;
            this.damageDealt = 0;
            this.isFollowing = false;
            this.followingPlayerUUID = null;
            this.stats = new EnumMap<>(NPCStat.class);
        }

        // Vollständiger Konstruktor
        public WorkerData(String name, String jobClass, String workplace, String status,
                          UUID workerUUID, int level, int xp, int xpForNextLevel,
                          int currentHP, int maxHP, int kills, int damageDealt, boolean isFollowing,
                          UUID followingPlayerUUID, Map<NPCStat, Integer> stats) {
            this.name = name;
            this.jobClass = jobClass;
            this.workplace = workplace;
            this.status = status;
            this.workerUUID = workerUUID;
            this.level = level;
            this.xp = xp;
            this.xpForNextLevel = xpForNextLevel;
            this.currentHP = currentHP;
            this.maxHP = maxHP;
            this.kills = kills;
            this.damageDealt = damageDealt;
            this.isFollowing = isFollowing;
            this.followingPlayerUUID = followingPlayerUUID;
            this.stats = stats != null ? stats : new EnumMap<>(NPCStat.class);
        }
    }

    /**
     * Konstruktor
     */
    public EconomyDataPacket(
        Map<ResourceType, Integer> resources,
        List<WorkerData> workers,
        Map<ResourceType, Double> productionRates
    ) {
        this.resources = resources;
        this.workers = workers;
        this.productionRates = productionRates;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static EconomyDataPacket read(PacketByteBuf buf) {
        Map<ResourceType, Integer> resources = readResources(buf);
        List<WorkerData> workers = readWorkers(buf);
        Map<ResourceType, Double> productionRates = readProductionRates(buf);

        return new EconomyDataPacket(resources, workers, productionRates);
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        // Ressourcen schreiben
        buf.writeVarInt(resources.size());
        resources.forEach((type, amount) -> {
            buf.writeEnumConstant(type);
            buf.writeVarInt(amount);
        });

        // Worker schreiben (erweitert)
        buf.writeVarInt(workers.size());
        workers.forEach(worker -> {
            // Basis-Infos
            buf.writeString(worker.name);
            buf.writeString(worker.jobClass);
            buf.writeString(worker.workplace);
            buf.writeString(worker.status);

            // Neue Felder
            buf.writeBoolean(worker.workerUUID != null);
            if (worker.workerUUID != null) {
                buf.writeUuid(worker.workerUUID);
            }
            buf.writeVarInt(worker.level);
            buf.writeVarInt(worker.xp);
            buf.writeVarInt(worker.xpForNextLevel);
            buf.writeVarInt(worker.currentHP);
            buf.writeVarInt(worker.maxHP);
            buf.writeVarInt(worker.kills);
            buf.writeVarInt(worker.damageDealt);
            buf.writeBoolean(worker.isFollowing);
            buf.writeBoolean(worker.followingPlayerUUID != null);
            if (worker.followingPlayerUUID != null) {
                buf.writeUuid(worker.followingPlayerUUID);
            }

            // Stats schreiben
            buf.writeVarInt(worker.stats.size());
            worker.stats.forEach((stat, value) -> {
                buf.writeEnumConstant(stat);
                buf.writeVarInt(value);
            });
        });

        // Produktionsraten schreiben
        buf.writeVarInt(productionRates.size());
        productionRates.forEach((type, rate) -> {
            buf.writeEnumConstant(type);
            buf.writeDouble(rate);
        });
    }

    private static Map<ResourceType, Integer> readResources(PacketByteBuf buf) {
        Map<ResourceType, Integer> resources = new HashMap<>();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            ResourceType type = buf.readEnumConstant(ResourceType.class);
            int amount = buf.readVarInt();
            resources.put(type, amount);
        }
        return resources;
    }

    private static List<WorkerData> readWorkers(PacketByteBuf buf) {
        List<WorkerData> workers = new ArrayList<>();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            // Basis-Infos
            String name = buf.readString();
            String jobClass = buf.readString();
            String workplace = buf.readString();
            String status = buf.readString();

            // Neue Felder
            UUID workerUUID = buf.readBoolean() ? buf.readUuid() : null;
            int level = buf.readVarInt();
            int xp = buf.readVarInt();
            int xpForNextLevel = buf.readVarInt();
            int currentHP = buf.readVarInt();
            int maxHP = buf.readVarInt();
            int kills = buf.readVarInt();
            int damageDealt = buf.readVarInt();
            boolean isFollowing = buf.readBoolean();
            UUID followingPlayerUUID = buf.readBoolean() ? buf.readUuid() : null;

            // Stats lesen
            Map<NPCStat, Integer> stats = new EnumMap<>(NPCStat.class);
            int statCount = buf.readVarInt();
            for (int j = 0; j < statCount; j++) {
                NPCStat stat = buf.readEnumConstant(NPCStat.class);
                int value = buf.readVarInt();
                stats.put(stat, value);
            }

            workers.add(new WorkerData(name, jobClass, workplace, status,
                workerUUID, level, xp, xpForNextLevel, currentHP, maxHP,
                kills, damageDealt, isFollowing, followingPlayerUUID, stats));
        }
        return workers;
    }

    private static Map<ResourceType, Double> readProductionRates(PacketByteBuf buf) {
        Map<ResourceType, Double> rates = new HashMap<>();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            ResourceType type = buf.readEnumConstant(ResourceType.class);
            double rate = buf.readDouble();
            rates.put(type, rate);
        }
        return rates;
    }
}
