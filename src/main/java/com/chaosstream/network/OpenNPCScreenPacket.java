package com.chaosstream.network;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.stats.NPCStat;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.*;

/**
 * Server→Client Packet: Öffnet NPC-Detail-Screen
 * Enthält alle NPC-Daten für die UI-Anzeige
 */
public class OpenNPCScreenPacket {
    public static final Identifier ID = new Identifier("chaosstream", "open_npc_screen");

    // Identifikation
    public final UUID workerUUID;
    public final String viewerName;
    public final String npcClassName;

    // Level & XP
    public final int level;
    public final int xp;
    public final int xpForNextLevel;

    // HP
    public final int currentHP;
    public final int maxHP;

    // Kampf-Stats
    public final int kills;
    public final int damageDealt;

    // Follower-Status
    public final boolean isFollowing;
    public final UUID followerOf;  // null wenn nicht following

    // Stats (alle 9)
    public final Map<NPCStat, Integer> stats;

    // Follower-Inventar (nur befüllt wenn isFollowing)
    public final Map<ResourceType, Integer> inventory;

    // Klassenwechsel-Cooldown (0 = kein Cooldown)
    public final long cooldownEndMs;

    public OpenNPCScreenPacket(
            UUID workerUUID,
            String viewerName,
            String npcClassName,
            int level,
            int xp,
            int xpForNextLevel,
            int currentHP,
            int maxHP,
            int kills,
            int damageDealt,
            boolean isFollowing,
            UUID followerOf,
            Map<NPCStat, Integer> stats,
            Map<ResourceType, Integer> inventory,
            long cooldownEndMs
    ) {
        this.workerUUID = workerUUID;
        this.viewerName = viewerName;
        this.npcClassName = npcClassName;
        this.level = level;
        this.xp = xp;
        this.xpForNextLevel = xpForNextLevel;
        this.currentHP = currentHP;
        this.maxHP = maxHP;
        this.kills = kills;
        this.damageDealt = damageDealt;
        this.isFollowing = isFollowing;
        this.followerOf = followerOf;
        this.stats = stats != null ? stats : new EnumMap<>(NPCStat.class);
        this.inventory = inventory != null ? inventory : new EnumMap<>(ResourceType.class);
        this.cooldownEndMs = cooldownEndMs;
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        // Identifikation
        buf.writeUuid(workerUUID);
        buf.writeString(viewerName);
        buf.writeString(npcClassName);

        // Level & XP
        buf.writeVarInt(level);
        buf.writeVarInt(xp);
        buf.writeVarInt(xpForNextLevel);

        // HP
        buf.writeVarInt(currentHP);
        buf.writeVarInt(maxHP);

        // Kampf-Stats
        buf.writeVarInt(kills);
        buf.writeVarInt(damageDealt);

        // Follower-Status
        buf.writeBoolean(isFollowing);
        buf.writeBoolean(followerOf != null);
        if (followerOf != null) {
            buf.writeUuid(followerOf);
        }

        // Stats
        buf.writeVarInt(stats.size());
        stats.forEach((stat, value) -> {
            buf.writeEnumConstant(stat);
            buf.writeVarInt(value);
        });

        // Inventar
        buf.writeVarInt(inventory.size());
        inventory.forEach((type, amount) -> {
            buf.writeEnumConstant(type);
            buf.writeVarInt(amount);
        });

        // Cooldown
        buf.writeLong(cooldownEndMs);
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static OpenNPCScreenPacket read(PacketByteBuf buf) {
        // Identifikation
        UUID workerUUID = buf.readUuid();
        String viewerName = buf.readString();
        String npcClassName = buf.readString();

        // Level & XP
        int level = buf.readVarInt();
        int xp = buf.readVarInt();
        int xpForNextLevel = buf.readVarInt();

        // HP
        int currentHP = buf.readVarInt();
        int maxHP = buf.readVarInt();

        // Kampf-Stats
        int kills = buf.readVarInt();
        int damageDealt = buf.readVarInt();

        // Follower-Status
        boolean isFollowing = buf.readBoolean();
        UUID followerOf = buf.readBoolean() ? buf.readUuid() : null;

        // Stats
        Map<NPCStat, Integer> stats = new EnumMap<>(NPCStat.class);
        int statCount = buf.readVarInt();
        for (int i = 0; i < statCount; i++) {
            NPCStat stat = buf.readEnumConstant(NPCStat.class);
            int value = buf.readVarInt();
            stats.put(stat, value);
        }

        // Inventar
        Map<ResourceType, Integer> inventory = new EnumMap<>(ResourceType.class);
        int invCount = buf.readVarInt();
        for (int i = 0; i < invCount; i++) {
            ResourceType type = buf.readEnumConstant(ResourceType.class);
            int amount = buf.readVarInt();
            inventory.put(type, amount);
        }

        // Cooldown
        long cooldownEndMs = buf.readLong();

        return new OpenNPCScreenPacket(
                workerUUID, viewerName, npcClassName,
                level, xp, xpForNextLevel,
                currentHP, maxHP, kills, damageDealt,
                isFollowing, followerOf,
                stats, inventory, cooldownEndMs
        );
    }
}
