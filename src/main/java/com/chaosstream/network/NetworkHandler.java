package com.chaosstream.network;

import com.chaosstream.*;
import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.player.PendingPlayerLevelUp;
import com.chaosstream.player.PlayerLevelUpOption;
import com.chaosstream.player.PlayerStat;
import com.chaosstream.player.PlayerStatsManager;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/**
 * Server-Side Networking Handler
 * Registriert Packets und verarbeitet eingehende Commands
 *
 * Minecraft 1.20.1 Version
 */
public class NetworkHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");
    public static final Identifier TOGGLE_FOLLOWER_MODE_PACKET_ID = new Identifier("chaosstream", "toggle_follower_mode");
    public static final Identifier TRIGGER_SLOWMO_PACKET_ID = new Identifier("chaosstream", "trigger_slowmo");

    // Packet IDs für HUD-Features
    public static final Identifier CHAOS_FACTOR_PACKET_ID = ChaosFactorPacket.ID;
    public static final Identifier FOLLOWER_MODE_PACKET_ID = FollowerModePacket.ID;

    /**
     * Initialisiert Server-Side Networking
     * Wird in ChaosMod.onInitialize() aufgerufen
     */
    public static void initServer() {
        // Request-Handler registrieren (Client fordert Economy-Daten an)
        ServerPlayNetworking.registerGlobalReceiver(
            RequestEconomyDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> EconomySync.sendEconomyDataToClient(player));
            }
        );

        // Request-Handler für Chaos-Daten
        ServerPlayNetworking.registerGlobalReceiver(
            RequestChaosDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> VillageSync.sendChaosDataToClient(player));
            }
        );

        // Request-Handler für Village-Daten
        ServerPlayNetworking.registerGlobalReceiver(
            RequestVillageDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> VillageSync.sendVillageDataToClient(player));
            }
        );

        // Request-Handler für Map-Daten (MAP-Tab im Village Terminal)
        ServerPlayNetworking.registerGlobalReceiver(
            RequestMapDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> VillageSync.sendMapDataToClient(player));
            }
        );

        // Handler für Patrol-Command aus dem MAP-Tab (Klick auf Zielpunkt)
        ServerPlayNetworking.registerGlobalReceiver(
                PatrolCommandPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    PatrolCommandPacket packet = PatrolCommandPacket.read(buf);
                    server.execute(() -> NpcActions.handlePatrolCommand(player, packet));
                }
        );

        // Handler für Turm-Upgrade aus dem TÜRME-Tab (MG5) - Validierung komplett server-seitig
        ServerPlayNetworking.registerGlobalReceiver(
                TowerUpgradePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    TowerUpgradePacket packet = TowerUpgradePacket.read(buf);
                    server.execute(() -> {
                        TowerUpgradeManager.tryUpgrade(player, packet.towerId);
                        VillageSync.sendVillageDataToClient(player);
                        EconomySync.sendEconomyDataToClient(player);
                    });
                }
        );

        // Request-Handler für Expeditions-Daten (EXPEDITION-Tab im Village Terminal)
        ServerPlayNetworking.registerGlobalReceiver(
            RequestExpeditionDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> ExpeditionSync.sendExpeditionDataToClient(player));
            }
        );

        // Handler für Expeditions-Start aus dem EXPEDITION-Tab
        ServerPlayNetworking.registerGlobalReceiver(
            SendExpeditionPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                SendExpeditionPacket packet = SendExpeditionPacket.read(buf);
                server.execute(() -> ExpeditionSync.handleSendExpedition(player, packet));
            }
        );

        // Handler für Follower-Modus-Umschaltung
        ServerPlayNetworking.registerGlobalReceiver(
                TOGGLE_FOLLOWER_MODE_PACKET_ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> {
                        NPCManager.getInstance().toggleFollowerMode(player);
                    });
                }
        );

        // Handler für Follow/Unfollow NPC aus GUI
        ServerPlayNetworking.registerGlobalReceiver(
                FollowNPCPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    FollowNPCPacket packet = FollowNPCPacket.read(buf);
                    server.execute(() -> NpcActions.handleFollowNPCPacket(player, packet));
                }
        );

        // Request-Handler für Resource-Flow-Daten (F1 Overlay)
        ServerPlayNetworking.registerGlobalReceiver(
                RequestResourceFlowPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> EconomySync.sendResourceFlowDataToClient(player));
                }
        );

        // Handler für NPC-Aktionen aus Detail-Screen (Follow, Unfollow, Reset, ClassChange)
        ServerPlayNetworking.registerGlobalReceiver(
                NPCActionPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    NPCActionPacket packet = NPCActionPacket.read(buf);
                    server.execute(() -> NpcActions.handleNPCActionPacket(player, packet));
                }
        );

        // Handler für NPC-Detail-Request aus VillageTerminalScreen NPC-Liste
        ServerPlayNetworking.registerGlobalReceiver(
                RequestNPCDetailPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    RequestNPCDetailPacket packet = RequestNPCDetailPacket.read(buf);
                    server.execute(() -> {
                        WorkerNPC worker = NPCManager.getInstance().getWorkerByUUID(packet.workerUUID);
                        if (worker != null) {
                            NpcActions.sendOpenNPCScreenPacket(player, worker);
                        }
                    });
                }
        );

        // Handler für Spieler-Upgrade-Choice (C2S)
        ServerPlayNetworking.registerGlobalReceiver(
                PlayerUpgradeChoicePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    PlayerUpgradeChoicePacket packet = PlayerUpgradeChoicePacket.read(buf);
                    server.execute(() -> {
                        boolean success = PlayerStatsManager.getInstance().processLevelUpChoice(player, packet.choice);
                        if (success) {
                            sendPlayerStatsToClient(player);
                        }
                    });
                }
        );

        // Handler für Base-Upgrade-Choice (C2S) - nur Operatoren dürfen wählen
        ServerPlayNetworking.registerGlobalReceiver(
                BaseUpgradeChoicePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    BaseUpgradeChoicePacket packet = BaseUpgradeChoicePacket.read(buf);
                    server.execute(() -> {
                        if (!player.hasPermissionLevel(2)) {
                            player.sendMessage(net.minecraft.text.Text.literal(
                                "§cNur der Host/Streamer (Operator) darf Base-Upgrades wählen!"), false);
                            return;
                        }
                        boolean success = BaseUpgradeManager.getInstance().processChoice(packet.choice);
                        if (success) {
                            VillageSync.sendBaseUpgradeDataToAllClients(server);
                        }
                    });
                }
        );

        // Handler für Mauer-Erfassung (C2S) - nur Operatoren dürfen erfassen (ersetzt /chaos setwall)
        ServerPlayNetworking.registerGlobalReceiver(
                WallCaptureRequestPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    WallCaptureRequestPacket packet = WallCaptureRequestPacket.read(buf);
                    server.execute(() -> {
                        if (!player.hasPermissionLevel(2)) {
                            player.sendMessage(net.minecraft.text.Text.literal(
                                "§cNur der Host/Streamer (Operator) darf die Mauer erfassen!"), false);
                            return;
                        }

                        int radius = Math.max(5, Math.min(128, packet.radius));
                        VillageManager villageManager = ChaosMod.getVillageManager();
                        BlockPos center = villageManager.hasVillageCore()
                            ? villageManager.getVillageCorePos()
                            : player.getBlockPos();

                        WallBlueprintManager.getInstance().setBlueprintFromWorld(player.getServerWorld(), center, radius);
                        int count = WallBlueprintManager.getInstance().getBlueprintSize();

                        player.sendMessage(net.minecraft.text.Text.literal(
                            "§a[TD] Mauer erfasst: " + count + " Blöcke (Radius " + radius
                                + ", Center " + center.toShortString() + ")"), false);
                    });
                }
        );

        // Handler für Zeitlupe-Trigger (Fenster-Öffnen im Client)
        ServerPlayNetworking.registerGlobalReceiver(
                TRIGGER_SLOWMO_PACKET_ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> com.chaosstream.util.SlowMotionEffect.trigger(server));
                }
        );

        // Request-Handler für Command-State (COMMANDS-Tab im Village Terminal)
        ServerPlayNetworking.registerGlobalReceiver(
                RequestCommandStatePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> ShowSync.sendCommandStateToClient(player));
                }
        );

        // Handler für Command-Ausführung aus dem COMMANDS-Tab
        ServerPlayNetworking.registerGlobalReceiver(
                ExecuteChaosCommandPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    ExecuteChaosCommandPacket packet = ExecuteChaosCommandPacket.read(buf);
                    server.execute(() -> ShowSync.handleExecuteChaosCommand(server, player, packet));
                }
        );

        LOGGER.info("Server-Side Networking initialisiert!");
    }

    /**
     * Sendet Economy-Daten an Client (für GUI)
     */
    public static void sendEconomyDataToClient(ServerPlayerEntity player) {
        EconomySync.sendEconomyDataToClient(player);
    }

    /**
     * Sendet Chaos-Daten an Client (für GUI)
     */
    public static void sendChaosDataToClient(ServerPlayerEntity player) {
        VillageSync.sendChaosDataToClient(player);
    }

    /**
     * Sendet Village-Daten an Client (für GUI)
     */
    public static void sendVillageDataToClient(ServerPlayerEntity player) {
        VillageSync.sendVillageDataToClient(player);
    }

    /**
     * Sendet Live-Positionen an Client (für MAP-Tab: Core, Spieler, NPCs)
     */
    public static void sendMapDataToClient(ServerPlayerEntity player) {
        VillageSync.sendMapDataToClient(player);
    }

    /**
     * Sendet Freiwilligen-Pool + aktive Expeditionen an Client (EXPEDITION-Tab)
     * Ungültige/veraltete Freiwillige (kein aktiver NPC, bereits unterwegs) werden hier gefiltert.
     */
    public static void sendExpeditionDataToClient(ServerPlayerEntity player) {
        ExpeditionSync.sendExpeditionDataToClient(player);
    }

    /**
     * Sendet alle GUI-Daten an Client (Economy, Chaos, Village)
     * Wird beim Öffnen des GUIs aufgerufen
     */
    public static void sendAllGuiDataToClient(ServerPlayerEntity player) {
        EconomySync.sendEconomyDataToClient(player);
        VillageSync.sendChaosDataToClient(player);
        VillageSync.sendVillageDataToClient(player);
    }

    // ===== RESOURCE-FLOW OVERLAY =====

    /**
     * Sendet Resource-Flow-Daten an Client (für F1 Overlay)
     */
    public static void sendResourceFlowDataToClient(ServerPlayerEntity player) {
        EconomySync.sendResourceFlowDataToClient(player);
    }

    // ===== HUD-FEATURE PACKETS =====

    /**
     * Sendet Speed-Modus-Status an alle Spieler (für SpeedMeterOverlay)
     */
    public static void sendSpeedModeToAllClients(net.minecraft.server.MinecraftServer server,
                                                  boolean enabled, int level, double chatSpeed, double baseline) {
        ShowSync.sendSpeedModeToAllClients(server, enabled, level, chatSpeed, baseline);
    }

    /**
     * Sendet Chaos-Faktor an alle Spieler (für Shopping List Display)
     */
    public static void sendChaosFactorToAllClients(net.minecraft.server.MinecraftServer server, ChaosFactorPacket packet) {
        ShowSync.sendChaosFactorToAllClients(server, packet);
    }

    /**
     * Sendet Follower-Modus + Follower-Liste an einen Spieler (für HUD)
     */
    public static void sendFollowerModeToClient(ServerPlayerEntity player, boolean isAggressive, List<FollowerModePacket.FollowerInfo> followers) {
        NpcActions.sendFollowerModeToClient(player, isAggressive, followers);
    }

    // ===== NPC DETAIL SCREEN =====

    /**
     * Sendet NPC-Detail-Screen-Daten an Client
     * Wird aufgerufen wenn Spieler auf NPC rechtsklickt
     */
    public static void sendOpenNPCScreenPacket(ServerPlayerEntity player, WorkerNPC worker) {
        NpcActions.sendOpenNPCScreenPacket(player, worker);
    }

    // ===== PLAYER STATS =====

    /**
     * Sendet Spieler-Stats (XP, Level, Stats, PendingLevelUp) an Client
     */
    public static void sendPlayerStatsToClient(ServerPlayerEntity player) {
        try {
            PlayerStatsManager manager = PlayerStatsManager.getInstance();
            PlayerStatsManager.PlayerData data = manager.getPlayerData(player.getUuid());

            int xp = 0;
            int xpForNextLevel = PlayerStatsManager.getXPForNextLevel(1);
            int level = 1;
            Map<PlayerStat, Integer> stats = new EnumMap<>(PlayerStat.class);

            if (data != null) {
                xp = data.xp;
                level = data.level;
                xpForNextLevel = PlayerStatsManager.getXPForNextLevel(level);
                stats = data.stats.getAllStats();
            }

            boolean hasPending = manager.hasPendingLevelUp(player.getUuid());
            List<PlayerStatsPacket.PlayerLevelUpOptionData> optionData = new ArrayList<>();

            if (hasPending) {
                PendingPlayerLevelUp pending = manager.getPendingLevelUp(player.getUuid());
                if (pending != null) {
                    for (PlayerLevelUpOption opt : pending.getOptions()) {
                        optionData.add(new PlayerStatsPacket.PlayerLevelUpOptionData(
                            opt.getOptionId(),
                            opt.getStat().getDisplayName(),
                            opt.getRarity().name(),
                            opt.getRarity().getColorCode(),
                            opt.getValue(),
                            opt.getDisplayString()
                        ));
                    }
                }
            }

            PlayerStatsPacket packet = new PlayerStatsPacket(xp, xpForNextLevel, level, stats, hasPending, optionData);
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, PlayerStatsPacket.ID, buf);

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Player-Stats an {}", player.getName().getString(), e);
        }
    }

    // ===== BASE-UPGRADE =====

    /**
     * Sendet den aktuellen Base-Upgrade-Status an alle verbundenen Spieler.
     * State ist global (nicht pro Spieler), daher immer Broadcast statt Einzelversand.
     */
    public static void sendBaseUpgradeDataToAllClients(net.minecraft.server.MinecraftServer server) {
        VillageSync.sendBaseUpgradeDataToAllClients(server);
    }

    // ===== COMMANDS-TAB (Village Terminal) =====

    /**
     * Sendet aktuellen Toggle-/Baseline-Status für das COMMANDS-Tab an Client
     */
    public static void sendCommandStateToClient(ServerPlayerEntity player) {
        ShowSync.sendCommandStateToClient(player);
    }

}
