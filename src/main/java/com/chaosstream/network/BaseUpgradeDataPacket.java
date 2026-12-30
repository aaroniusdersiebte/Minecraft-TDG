package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C Packet: Base-Upgrade-Status (Level, XP, aktuelle Boni, ausstehende Optionen).
 * Wird an ALLE Clients gebroadcastet, da die Base geteilter State ist (nicht pro Spieler).
 */
public class BaseUpgradeDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "base_upgrade_data");

    public final int level;
    public final int xp;
    public final int xpForNextLevel;
    public final int wallTierIndex;
    public final int maxTowerSlots;
    public final int wallHPBonus;
    public final int damageBoostPercent;
    public final int resourceYieldPercent;
    public final int wallRegenPerInterval;
    public final boolean hasPendingUpgrade;
    public final List<BaseUpgradeOptionData> options;

    public record BaseUpgradeOptionData(
        int optionId,
        String typeName,
        String generalBuffTypeName,
        String rarityName,
        String rarityColor,
        int magnitude,
        String displayString
    ) {}

    public BaseUpgradeDataPacket(int level, int xp, int xpForNextLevel, int wallTierIndex, int maxTowerSlots,
                                  int wallHPBonus, int damageBoostPercent, int resourceYieldPercent,
                                  int wallRegenPerInterval, boolean hasPendingUpgrade, List<BaseUpgradeOptionData> options) {
        this.level = level;
        this.xp = xp;
        this.xpForNextLevel = xpForNextLevel;
        this.wallTierIndex = wallTierIndex;
        this.maxTowerSlots = maxTowerSlots;
        this.wallHPBonus = wallHPBonus;
        this.damageBoostPercent = damageBoostPercent;
        this.resourceYieldPercent = resourceYieldPercent;
        this.wallRegenPerInterval = wallRegenPerInterval;
        this.hasPendingUpgrade = hasPendingUpgrade;
        this.options = options;
    }

    public void write(PacketByteBuf buf) {
        buf.writeInt(level);
        buf.writeInt(xp);
        buf.writeInt(xpForNextLevel);
        buf.writeInt(wallTierIndex);
        buf.writeInt(maxTowerSlots);
        buf.writeInt(wallHPBonus);
        buf.writeInt(damageBoostPercent);
        buf.writeInt(resourceYieldPercent);
        buf.writeInt(wallRegenPerInterval);
        buf.writeBoolean(hasPendingUpgrade);

        if (hasPendingUpgrade && options != null) {
            buf.writeInt(options.size());
            for (BaseUpgradeOptionData opt : options) {
                buf.writeInt(opt.optionId());
                buf.writeString(opt.typeName());
                buf.writeString(opt.generalBuffTypeName());
                buf.writeString(opt.rarityName());
                buf.writeString(opt.rarityColor());
                buf.writeInt(opt.magnitude());
                buf.writeString(opt.displayString());
            }
        }
    }

    public static BaseUpgradeDataPacket read(PacketByteBuf buf) {
        int level = buf.readInt();
        int xp = buf.readInt();
        int xpForNextLevel = buf.readInt();
        int wallTierIndex = buf.readInt();
        int maxTowerSlots = buf.readInt();
        int wallHPBonus = buf.readInt();
        int damageBoostPercent = buf.readInt();
        int resourceYieldPercent = buf.readInt();
        int wallRegenPerInterval = buf.readInt();
        boolean hasPending = buf.readBoolean();

        List<BaseUpgradeOptionData> options = new ArrayList<>();
        if (hasPending) {
            int count = buf.readInt();
            for (int i = 0; i < count; i++) {
                int optionId = buf.readInt();
                String typeName = buf.readString();
                String generalBuffTypeName = buf.readString();
                String rarityName = buf.readString();
                String rarityColor = buf.readString();
                int magnitude = buf.readInt();
                String displayString = buf.readString();
                options.add(new BaseUpgradeOptionData(optionId, typeName, generalBuffTypeName, rarityName, rarityColor, magnitude, displayString));
            }
        }

        return new BaseUpgradeDataPacket(level, xp, xpForNextLevel, wallTierIndex, maxTowerSlots,
            wallHPBonus, damageBoostPercent, resourceYieldPercent, wallRegenPerInterval, hasPending, options);
    }
}
