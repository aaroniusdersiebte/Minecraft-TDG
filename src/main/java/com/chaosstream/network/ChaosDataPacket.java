package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server→Client Packet: Chaos-System-Daten für GUI
 * Enthält: Chaos Level, Total Chaos, Spawn Multiplier, Wave Status
 */
public class ChaosDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "chaos_data");

    // Chaos-Daten
    public final int chaosLevel;
    public final int totalChaos;
    public final double spawnMultiplier;
    public final int mobSpawnCount;

    // Wave-Status
    public final boolean isWaveActive;
    public final String wavePhase;
    public final int currentWaveNumber;
    public final long waveCooldownSeconds;
    public final int monstersAlive;

    public ChaosDataPacket(
        int chaosLevel,
        int totalChaos,
        double spawnMultiplier,
        int mobSpawnCount,
        boolean isWaveActive,
        String wavePhase,
        int currentWaveNumber,
        long waveCooldownSeconds,
        int monstersAlive
    ) {
        this.chaosLevel = chaosLevel;
        this.totalChaos = totalChaos;
        this.spawnMultiplier = spawnMultiplier;
        this.mobSpawnCount = mobSpawnCount;
        this.isWaveActive = isWaveActive;
        this.wavePhase = wavePhase;
        this.currentWaveNumber = currentWaveNumber;
        this.waveCooldownSeconds = waveCooldownSeconds;
        this.monstersAlive = monstersAlive;
    }

    /**
     * Deserialisierung (Client empfängt)
     */
    public static ChaosDataPacket read(PacketByteBuf buf) {
        int chaosLevel = buf.readVarInt();
        int totalChaos = buf.readVarInt();
        double spawnMultiplier = buf.readDouble();
        int mobSpawnCount = buf.readVarInt();
        boolean isWaveActive = buf.readBoolean();
        String wavePhase = buf.readString();
        int currentWaveNumber = buf.readVarInt();
        long waveCooldownSeconds = buf.readLong();
        int monstersAlive = buf.readVarInt();

        return new ChaosDataPacket(
            chaosLevel, totalChaos, spawnMultiplier, mobSpawnCount,
            isWaveActive, wavePhase, currentWaveNumber, waveCooldownSeconds, monstersAlive
        );
    }

    /**
     * Serialisierung (Server sendet)
     */
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(chaosLevel);
        buf.writeVarInt(totalChaos);
        buf.writeDouble(spawnMultiplier);
        buf.writeVarInt(mobSpawnCount);
        buf.writeBoolean(isWaveActive);
        buf.writeString(wavePhase);
        buf.writeVarInt(currentWaveNumber);
        buf.writeLong(waveCooldownSeconds);
        buf.writeVarInt(monstersAlive);
    }
}
