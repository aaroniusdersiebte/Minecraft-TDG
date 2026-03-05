package com.chaosstream.network;

import com.chaosstream.player.PlayerLevelUpOption;
import com.chaosstream.player.PlayerStat;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * S2C Packet: Spieler-Stats, XP, Level und Pending-Level-Up-Daten
 */
public class PlayerStatsPacket {
    public static final Identifier ID = new Identifier("chaosstream", "player_stats");

    public final int xp;
    public final int xpForNextLevel;
    public final int level;
    public final Map<PlayerStat, Integer> stats;
    public final boolean hasPendingLevelUp;
    // Optionen nur wenn hasPendingLevelUp == true
    public final List<PlayerLevelUpOptionData> options;

    public record PlayerLevelUpOptionData(
        int optionId,
        String statName,
        String rarityName,
        String rarityColor,
        int value,
        String displayString
    ) {}

    public PlayerStatsPacket(int xp, int xpForNextLevel, int level,
                              Map<PlayerStat, Integer> stats,
                              boolean hasPendingLevelUp,
                              List<PlayerLevelUpOptionData> options) {
        this.xp = xp;
        this.xpForNextLevel = xpForNextLevel;
        this.level = level;
        this.stats = stats;
        this.hasPendingLevelUp = hasPendingLevelUp;
        this.options = options;
    }

    public void write(PacketByteBuf buf) {
        buf.writeInt(xp);
        buf.writeInt(xpForNextLevel);
        buf.writeInt(level);

        // Stats
        buf.writeInt(stats.size());
        for (Map.Entry<PlayerStat, Integer> entry : stats.entrySet()) {
            buf.writeString(entry.getKey().name());
            buf.writeInt(entry.getValue());
        }

        buf.writeBoolean(hasPendingLevelUp);
        if (hasPendingLevelUp && options != null) {
            buf.writeInt(options.size());
            for (PlayerLevelUpOptionData opt : options) {
                buf.writeInt(opt.optionId());
                buf.writeString(opt.statName());
                buf.writeString(opt.rarityName());
                buf.writeString(opt.rarityColor());
                buf.writeInt(opt.value());
                buf.writeString(opt.displayString());
            }
        }
    }

    public static PlayerStatsPacket read(PacketByteBuf buf) {
        int xp = buf.readInt();
        int xpForNextLevel = buf.readInt();
        int level = buf.readInt();

        int statCount = buf.readInt();
        Map<PlayerStat, Integer> stats = new EnumMap<>(PlayerStat.class);
        for (int i = 0; i < statCount; i++) {
            PlayerStat stat = PlayerStat.valueOf(buf.readString());
            int value = buf.readInt();
            stats.put(stat, value);
        }

        boolean hasPending = buf.readBoolean();
        List<PlayerLevelUpOptionData> options = new ArrayList<>();
        if (hasPending) {
            int optCount = buf.readInt();
            for (int i = 0; i < optCount; i++) {
                int optionId = buf.readInt();
                String statName = buf.readString();
                String rarityName = buf.readString();
                String rarityColor = buf.readString();
                int value = buf.readInt();
                String displayString = buf.readString();
                options.add(new PlayerLevelUpOptionData(optionId, statName, rarityName, rarityColor, value, displayString));
            }
        }

        return new PlayerStatsPacket(xp, xpForNextLevel, level, stats, hasPending, options);
    }
}
