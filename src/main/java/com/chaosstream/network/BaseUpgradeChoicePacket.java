package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * C2S Packet: Streamer/Host wählt Base-Upgrade-Option (1-3).
 * Server-seitig auf Operatoren beschränkt (siehe NetworkHandler).
 */
public class BaseUpgradeChoicePacket {
    public static final Identifier ID = new Identifier("chaosstream", "base_upgrade_choice");

    public final int choice;

    public BaseUpgradeChoicePacket(int choice) {
        this.choice = choice;
    }

    public void write(PacketByteBuf buf) {
        buf.writeInt(choice);
    }

    public static BaseUpgradeChoicePacket read(PacketByteBuf buf) {
        return new BaseUpgradeChoicePacket(buf.readInt());
    }
}
