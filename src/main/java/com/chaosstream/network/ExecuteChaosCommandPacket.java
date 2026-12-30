package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Client→Server Packet: Führt einen /chaos-Subcommand aus dem COMMANDS-Tab
 * des Village Terminals aus. argsString enthält alles nach "chaos ",
 * z.B. "add 50", "waves on", "givetower archer".
 *
 * Wird server-seitig über den bestehenden Brigadier-Dispatcher ausgeführt
 * (executeWithPrefix), damit alle Validierungen/Berechtigungen aus
 * CommandHandler unverändert greifen.
 */
public class ExecuteChaosCommandPacket {
    public static final Identifier ID = new Identifier("chaosstream", "execute_chaos_command");

    public final String argsString;

    public ExecuteChaosCommandPacket(String argsString) {
        this.argsString = argsString;
    }

    public void write(PacketByteBuf buf) {
        buf.writeString(argsString);
    }

    public static ExecuteChaosCommandPacket read(PacketByteBuf buf) {
        String argsString = buf.readString();
        return new ExecuteChaosCommandPacket(argsString);
    }
}
