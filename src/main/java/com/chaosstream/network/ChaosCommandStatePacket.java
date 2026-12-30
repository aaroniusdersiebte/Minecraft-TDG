package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Server→Client Packet: Aktueller Toggle-/Baseline-Status für COMMANDS- und KONSOLE-Tab
 * im Village Terminal (waves/speed/autodrop/scoreboard/pause + speed baseline + Live-Chaos/Wellen-Status)
 */
public class ChaosCommandStatePacket {
    public static final Identifier ID = new Identifier("chaosstream", "chaos_command_state");

    public final boolean wavesEnabled;
    public final boolean speedModeEnabled;
    public final double speedBaseline;
    public final boolean autoDropEnabled;
    public final boolean scoreboardEnabled;
    public final boolean paused;
    public final int chaosLevel;
    public final String wavePhase;
    public final int waveNumber;
    public final int speedLevel;
    // MO2/MO4/MO5 Show-Einstellungen
    public final int soundVolumePercent;
    public final boolean ambientPortalSound;
    public final String particleQuality;
    public final boolean tickerActionbar;

    public ChaosCommandStatePacket(boolean wavesEnabled, boolean speedModeEnabled, double speedBaseline,
                                    boolean autoDropEnabled, boolean scoreboardEnabled, boolean paused,
                                    int chaosLevel, String wavePhase, int waveNumber, int speedLevel,
                                    int soundVolumePercent, boolean ambientPortalSound, String particleQuality,
                                    boolean tickerActionbar) {
        this.wavesEnabled = wavesEnabled;
        this.speedModeEnabled = speedModeEnabled;
        this.speedBaseline = speedBaseline;
        this.autoDropEnabled = autoDropEnabled;
        this.scoreboardEnabled = scoreboardEnabled;
        this.paused = paused;
        this.chaosLevel = chaosLevel;
        this.wavePhase = wavePhase != null ? wavePhase : "INACTIVE";
        this.waveNumber = waveNumber;
        this.speedLevel = speedLevel;
        this.soundVolumePercent = soundVolumePercent;
        this.ambientPortalSound = ambientPortalSound;
        this.particleQuality = particleQuality != null ? particleQuality : "high";
        this.tickerActionbar = tickerActionbar;
    }

    public void write(PacketByteBuf buf) {
        buf.writeBoolean(wavesEnabled);
        buf.writeBoolean(speedModeEnabled);
        buf.writeDouble(speedBaseline);
        buf.writeBoolean(autoDropEnabled);
        buf.writeBoolean(scoreboardEnabled);
        buf.writeBoolean(paused);
        buf.writeVarInt(chaosLevel);
        buf.writeString(wavePhase);
        buf.writeVarInt(waveNumber);
        buf.writeVarInt(speedLevel);
        buf.writeVarInt(soundVolumePercent);
        buf.writeBoolean(ambientPortalSound);
        buf.writeString(particleQuality);
        buf.writeBoolean(tickerActionbar);
    }

    public static ChaosCommandStatePacket read(PacketByteBuf buf) {
        boolean wavesEnabled = buf.readBoolean();
        boolean speedModeEnabled = buf.readBoolean();
        double speedBaseline = buf.readDouble();
        boolean autoDropEnabled = buf.readBoolean();
        boolean scoreboardEnabled = buf.readBoolean();
        boolean paused = buf.readBoolean();
        int chaosLevel = buf.readVarInt();
        String wavePhase = buf.readString();
        int waveNumber = buf.readVarInt();
        int speedLevel = buf.readVarInt();
        int soundVolumePercent = buf.readVarInt();
        boolean ambientPortalSound = buf.readBoolean();
        String particleQuality = buf.readString();
        boolean tickerActionbar = buf.readBoolean();
        return new ChaosCommandStatePacket(wavesEnabled, speedModeEnabled, speedBaseline, autoDropEnabled,
            scoreboardEnabled, paused, chaosLevel, wavePhase, waveNumber, speedLevel,
            soundVolumePercent, ambientPortalSound, particleQuality, tickerActionbar);
    }
}
