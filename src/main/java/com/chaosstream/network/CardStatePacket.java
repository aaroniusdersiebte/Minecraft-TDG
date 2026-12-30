package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server → Client: Stand der Upgrade-Karten (MG9) als JSON, gleiche Struktur wie
 * {@code overlay-state.json → cards}.
 */
public class CardStatePacket {
    public static final Identifier ID = new Identifier("chaosstream", "card_state");
    private static final int MAX_LENGTH = 32767;

    public final String json;

    public CardStatePacket(String json) {
        this.json = json;
    }

    public void write(PacketByteBuf buf) {
        buf.writeString(json, MAX_LENGTH);
    }

    public static CardStatePacket read(PacketByteBuf buf) {
        return new CardStatePacket(buf.readString(MAX_LENGTH));
    }
}
