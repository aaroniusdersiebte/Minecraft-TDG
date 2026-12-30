package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.UUID;

/**
 * Client→Server Packet: Fordert ein Turm-Upgrade an (TÜRME-Tab im Village Terminal).
 * Server validiert Berechtigung, Max-Stufe und Ressourcen selbst (siehe TowerUpgradeManager).
 */
public class TowerUpgradePacket {
    public static final Identifier ID = new Identifier("chaosstream", "tower_upgrade");

    public final UUID towerId;

    public TowerUpgradePacket(UUID towerId) {
        this.towerId = towerId;
    }

    /**
     * Serialisierung (Client sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeUuid(towerId);
    }

    /**
     * Deserialisierung (Server empfängt)
     */
    public static TowerUpgradePacket read(PacketByteBuf buf) {
        return new TowerUpgradePacket(buf.readUuid());
    }
}
