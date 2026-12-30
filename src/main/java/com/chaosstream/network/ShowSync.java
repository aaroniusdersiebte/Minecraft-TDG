package com.chaosstream.network;

import com.chaosstream.*;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** HUD-Pakete (Speed, Chaos-Faktor) und COMMANDS-Tab. */
final class ShowSync {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");

    /**
     * Sendet Speed-Modus-Status an alle Spieler (für SpeedMeterOverlay)
     */
    public static void sendSpeedModeToAllClients(net.minecraft.server.MinecraftServer server,
                                                  boolean enabled, int level, double chatSpeed, double baseline) {
        SpeedModePacket packet = new SpeedModePacket(enabled, level, chatSpeed, baseline);
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, SpeedModePacket.ID, buf);
        }
    }

    /**
     * Sendet Chaos-Faktor an alle Spieler (für Shopping List Display)
     */
    public static void sendChaosFactorToAllClients(net.minecraft.server.MinecraftServer server, ChaosFactorPacket packet) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, ChaosFactorPacket.ID, buf);
        }
    }

    /**
     * Sendet aktuellen Toggle-/Baseline-Status für das COMMANDS-Tab an Client
     */
    public static void sendCommandStateToClient(ServerPlayerEntity player) {
        try {
            ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
            ScoreboardManager scoreboardManager = ChaosMod.getScoreboardManager();

            ChaosCommandStatePacket packet = new ChaosCommandStatePacket(
                settings.isWavesEnabled(),
                settings.isSpeedModeEnabled(),
                settings.getSpeedBaseline(),
                settings.isAutoDropEnabled(),
                scoreboardManager.isEnabled(),
                settings.isPaused(),
                ChaosMod.getChaosManager() != null ? ChaosMod.getChaosManager().getChaosLevel() : 0,
                ChaosMod.getWaveManager() != null ? ChaosMod.getWaveManager().getCurrentPhase() : "INACTIVE",
                ChaosMod.getWaveManager() != null ? ChaosMod.getWaveManager().getCurrentWaveNumber() : 0,
                TickRateManager.getInstance().getCurrentLevel(),
                Math.round(settings.getSoundVolume() * 100),
                settings.isAmbientPortalSound(),
                settings.getParticleQuality(),
                settings.isEventTickerActionbar()
            );

            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, ChaosCommandStatePacket.ID, buf);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden des Command-States an {}", player.getName().getString(), e);
        }
    }

    /**
     * Führt einen /chaos-Subcommand aus, der über das COMMANDS-Tab ausgelöst wurde.
     * Läuft über den bestehenden Brigadier-Dispatcher (CommandHandler.register),
     * damit alle Argument-Validierungen und Berechtigungen unverändert greifen -
     * keine duplizierte Command-Logik.
     */
    static void handleExecuteChaosCommand(net.minecraft.server.MinecraftServer server,
                                                    ServerPlayerEntity player, ExecuteChaosCommandPacket packet) {
        try {
            String fullCommand = "chaos " + packet.argsString;
            server.getCommandManager().executeWithPrefix(player.getCommandSource(), fullCommand);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Ausführen des Chaos-Commands '{}' für {}",
                packet.argsString, player.getName().getString(), e);
            player.sendMessage(net.minecraft.text.Text.literal("§cFehler beim Ausführen: " + e.getMessage()), false);
        }

        // UI-Refresh: betroffene Tabs sofort aktualisieren
        sendCommandStateToClient(player);
        EconomySync.sendEconomyDataToClient(player);
        EconomySync.sendResourceFlowDataToClient(player);
    }
}
