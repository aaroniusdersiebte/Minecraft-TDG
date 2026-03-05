package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * C2S Packet: Spieler wählt Level-Up-Option (1-3)
 */
public class PlayerUpgradeChoicePacket {
    public static final Identifier ID = new Identifier("chaosstream", "player_upgrade_choice");

    public final int choice;

    public PlayerUpgradeChoicePacket(int choice) {
        this.choice = choice;
    }

    public void write(PacketByteBuf buf) {
        buf.writeInt(choice);
    }

    public static PlayerUpgradeChoicePacket read(PacketByteBuf buf) {
        return new PlayerUpgradeChoicePacket(buf.readInt());
    }
}
