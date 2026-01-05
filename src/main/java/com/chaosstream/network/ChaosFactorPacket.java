package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server→Client Packet: Einzelner Chaos-Faktor für Shopping List Display
 * Wird während der Chaos-Check-Animation gesendet
 */
public class ChaosFactorPacket {
    public static final Identifier ID = new Identifier("chaosstream", "chaos_factor");

    // Faktor-Daten
    public final String factorName;      // z.B. "Zuschauer"
    public final String factorValue;     // z.B. "150"
    public final int points;             // +150
    public final String diceSymbol;      // null oder "+", "-", "x2", "x0.5"
    public final int runningTotal;       // Kumulativer Wert
    public final boolean isRolling;      // true während Würfel-Animation
    public final boolean isFinal;        // true für Finale-Phase
    public final boolean isReset;        // true um Liste zu resetten (Intro)

    /**
     * Konstruktor für normale Faktoren
     */
    public ChaosFactorPacket(String factorName, String factorValue, int points,
                             String diceSymbol, int runningTotal,
                             boolean isRolling, boolean isFinal) {
        this.factorName = factorName;
        this.factorValue = factorValue;
        this.points = points;
        this.diceSymbol = diceSymbol;
        this.runningTotal = runningTotal;
        this.isRolling = isRolling;
        this.isFinal = isFinal;
        this.isReset = false;
    }

    /**
     * Konstruktor für Reset-Packet (am Anfang)
     */
    public static ChaosFactorPacket createReset() {
        return new ChaosFactorPacket("", "", 0, null, 0, false, false, true);
    }

    /**
     * Privater Konstruktor mit allen Feldern
     */
    private ChaosFactorPacket(String factorName, String factorValue, int points,
                              String diceSymbol, int runningTotal,
                              boolean isRolling, boolean isFinal, boolean isReset) {
        this.factorName = factorName;
        this.factorValue = factorValue;
        this.points = points;
        this.diceSymbol = diceSymbol;
        this.runningTotal = runningTotal;
        this.isRolling = isRolling;
        this.isFinal = isFinal;
        this.isReset = isReset;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static ChaosFactorPacket read(PacketByteBuf buf) {
        String factorName = buf.readString();
        String factorValue = buf.readString();
        int points = buf.readVarInt();
        boolean hasDice = buf.readBoolean();
        String diceSymbol = hasDice ? buf.readString() : null;
        int runningTotal = buf.readVarInt();
        boolean isRolling = buf.readBoolean();
        boolean isFinal = buf.readBoolean();
        boolean isReset = buf.readBoolean();

        return new ChaosFactorPacket(factorName, factorValue, points,
            diceSymbol, runningTotal, isRolling, isFinal, isReset);
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeString(factorName);
        buf.writeString(factorValue);
        buf.writeVarInt(points);
        buf.writeBoolean(diceSymbol != null);
        if (diceSymbol != null) {
            buf.writeString(diceSymbol);
        }
        buf.writeVarInt(runningTotal);
        buf.writeBoolean(isRolling);
        buf.writeBoolean(isFinal);
        buf.writeBoolean(isReset);
    }
}