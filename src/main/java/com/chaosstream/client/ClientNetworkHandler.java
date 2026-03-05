package com.chaosstream.client;

import com.chaosstream.client.hud.ChaosListOverlay;
import com.chaosstream.client.hud.FollowerModeIndicator;
import com.chaosstream.client.hud.NPCDetailData;
import com.chaosstream.client.hud.PlayerXPOverlay;
import com.chaosstream.client.hud.SpeedMeterOverlay;
import com.chaosstream.client.hud.ViewerEventOverlay;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.network.ChaosDataPacket;
import com.chaosstream.network.ChaosFactorPacket;
import com.chaosstream.network.FollowerModePacket;
import com.chaosstream.network.NPCActionPacket;
import com.chaosstream.network.OpenNPCScreenPacket;
import com.chaosstream.network.PlayerStatsPacket;
import com.chaosstream.network.VillageDataPacket;
import com.chaosstream.network.FollowNPCPacket;
import com.chaosstream.network.ResourceFlowDataPacket;
import com.chaosstream.network.RequestResourceFlowPacket;
import com.chaosstream.network.RequestEconomyDataPacket;
import com.chaosstream.network.RequestNPCDetailPacket;
import com.chaosstream.network.SpeedModePacket;
import com.chaosstream.network.ViewerEventPacket;
import com.chaosstream.network.SurpriseAnimationPacket;
import com.chaosstream.client.hud.SurpriseWheelOverlay;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * Client-Side Networking Handler
 * Empfängt Daten vom Server und aktualisiert das GUI
 */
@Environment(EnvType.CLIENT)
public class ClientNetworkHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-client-network");

    /**
     * Initialisiert Client-Side Networking
     * Wird in ChaosClient.onInitializeClient() aufgerufen
     */
    public static void initClient() {
        // Economy-Daten Receiver
        ClientPlayNetworking.registerGlobalReceiver(
            EconomyDataPacket.ID,
            (client, handler, buf, responseSender) -> {
                EconomyDataPacket packet = EconomyDataPacket.read(buf);

                // Update GUI auf Client-Thread
                client.execute(() -> {
                    updateGuiWithEconomyData(client, packet);
                });
            }
        );

        // Chaos-Daten Receiver
        ClientPlayNetworking.registerGlobalReceiver(
            ChaosDataPacket.ID,
            (client, handler, buf, responseSender) -> {
                ChaosDataPacket packet = ChaosDataPacket.read(buf);

                client.execute(() -> {
                    updateGuiWithChaosData(client, packet);
                });
            }
        );

        // Village-Daten Receiver
        ClientPlayNetworking.registerGlobalReceiver(
            VillageDataPacket.ID,
            (client, handler, buf, responseSender) -> {
                VillageDataPacket packet = VillageDataPacket.read(buf);

                client.execute(() -> {
                    updateGuiWithVillageData(client, packet);
                });
            }
        );

        // Speed-Modus Receiver (für SpeedMeterOverlay)
        ClientPlayNetworking.registerGlobalReceiver(
            SpeedModePacket.ID,
            (client, handler, buf, responseSender) -> {
                SpeedModePacket packet = SpeedModePacket.read(buf);
                client.execute(() -> SpeedMeterOverlay.getInstance()
                    .update(packet.enabled, packet.level, packet.chatSpeed, packet.baseline));
            }
        );

        // Chaos-Faktor Receiver (für Shopping List HUD)
        ClientPlayNetworking.registerGlobalReceiver(
            ChaosFactorPacket.ID,
            (client, handler, buf, responseSender) -> {
                ChaosFactorPacket packet = ChaosFactorPacket.read(buf);

                client.execute(() -> {
                    handleChaosFactorPacket(packet);
                });
            }
        );

        // Follower-Modus Receiver (für HUD-Icon)
        ClientPlayNetworking.registerGlobalReceiver(
            FollowerModePacket.ID,
            (client, handler, buf, responseSender) -> {
                FollowerModePacket packet = FollowerModePacket.read(buf);

                client.execute(() -> {
                    FollowerModeIndicator.getInstance().setMode(packet.isAggressive, packet.followerCount);
                    LOGGER.debug("Follower-Modus aktualisiert: {} ({} Follower)",
                        packet.isAggressive ? "AGGRESSIVE" : "DEFENSIVE", packet.followerCount);
                });
            }
        );

        // Resource-Flow-Daten Receiver (für Village Terminal)
        ClientPlayNetworking.registerGlobalReceiver(
            ResourceFlowDataPacket.ID,
            (client, handler, buf, responseSender) -> {
                ResourceFlowDataPacket packet = ResourceFlowDataPacket.read(buf);

                client.execute(() -> {
                    // VillageTerminalScreen updaten
                    if (client.currentScreen instanceof VillageTerminalScreen screen) {
                        screen.updateResourceFlowData(packet);
                    }
                    LOGGER.debug("Resource-Flow-Daten aktualisiert ({} Ressourcen, {} Engpässe)",
                        packet.resources.size(), packet.bottlenecks.size());
                });
            }
        );

        // Viewer-Event Receiver (für Event-Log Overlay)
        ClientPlayNetworking.registerGlobalReceiver(
            ViewerEventPacket.ID,
            (client, handler, buf, responseSender) -> {
                ViewerEventPacket packet = ViewerEventPacket.read(buf);

                client.execute(() -> {
                    ViewerEventOverlay.getInstance().addEvent(
                        packet.viewerName, packet.eventType, packet.target, packet.timestamp
                    );
                    LOGGER.debug("Viewer-Event empfangen: {} -> {} ({})",
                        packet.viewerName, packet.eventType, packet.target);
                });
            }
        );

        // Surprise-Animation Receiver (für Glücksrad-Overlay)
        ClientPlayNetworking.registerGlobalReceiver(
            SurpriseAnimationPacket.ID,
            (client, handler, buf, responseSender) -> {
                SurpriseAnimationPacket packet = SurpriseAnimationPacket.read(buf);

                client.execute(() -> {
                    SurpriseWheelOverlay.getInstance().startAnimation(
                        packet.viewerName, packet.resultIndex, packet.seed
                    );
                    LOGGER.debug("Surprise-Animation gestartet: {} -> Index {}",
                        packet.viewerName, packet.resultIndex);
                });
            }
        );

        // Player-Stats Receiver (XP-Leiste + Upgrade-Screen)
        ClientPlayNetworking.registerGlobalReceiver(
            PlayerStatsPacket.ID,
            (client, handler, buf, responseSender) -> {
                PlayerStatsPacket packet = PlayerStatsPacket.read(buf);
                client.execute(() -> {
                    PlayerXPOverlay.getInstance().update(packet);
                    // Upgrade-Screen live aktualisieren wenn offen
                    if (client.currentScreen instanceof com.chaosstream.client.screen.PlayerUpgradeScreen) {
                        client.setScreen(new com.chaosstream.client.screen.PlayerUpgradeScreen(packet));
                    }
                });
            }
        );

        // NPC-Detail-Screen Receiver (Rechtsklick auf NPC)
        ClientPlayNetworking.registerGlobalReceiver(
            OpenNPCScreenPacket.ID,
            (client, handler, buf, responseSender) -> {
                OpenNPCScreenPacket packet = OpenNPCScreenPacket.read(buf);

                client.execute(() -> {
                    openNPCDetailScreen(client, packet);
                });
            }
        );

        LOGGER.info("Client-Side Networking initialisiert!");
    }

    /**
     * Aktualisiert GUI mit Economy-Daten
     */
    private static void updateGuiWithEconomyData(MinecraftClient client, EconomyDataPacket packet) {
        if (client.currentScreen instanceof VillageTerminalScreen screen) {
            screen.updateEconomyData(packet);
            LOGGER.debug("Economy-Daten im VillageTerminal aktualisiert (Resources: {}, Workers: {})",
                packet.resources.size(), packet.workers.size());
        }
    }

    /**
     * Aktualisiert GUI mit Chaos-Daten (nicht mehr benötigt - behalten für eventuelle zukünftige Nutzung)
     */
    private static void updateGuiWithChaosData(MinecraftClient client, ChaosDataPacket packet) {
        LOGGER.debug("Chaos-Daten empfangen (Chaos: {}, Wave: {})", packet.chaosLevel, packet.wavePhase);
    }

    /**
     * Aktualisiert GUI mit Village-Daten (nicht mehr benötigt - behalten für eventuelle zukünftige Nutzung)
     */
    private static void updateGuiWithVillageData(MinecraftClient client, VillageDataPacket packet) {
        LOGGER.debug("Village-Daten empfangen (Core HP: {}/{}, Towers: {})",
            packet.coreHP, packet.coreMaxHP, packet.towers.size());
    }

    /**
     * Sendet Follow/Unfollow-Request an Server
     * @param workerUUID UUID des Workers
     * @param follow true = follow, false = unfollow
     */
    public static void sendFollowNPCRequest(UUID workerUUID, boolean follow) {
        FollowNPCPacket packet = new FollowNPCPacket(workerUUID, follow);
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);
        ClientPlayNetworking.send(FollowNPCPacket.ID, buf);
        LOGGER.debug("Follow-Request gesendet: Worker={}, Follow={}", workerUUID, follow);
    }

    /**
     * Fordert Resource-Flow-Daten vom Server an
     */
    public static void requestResourceFlowData() {
        RequestResourceFlowPacket packet = new RequestResourceFlowPacket();
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);
        ClientPlayNetworking.send(RequestResourceFlowPacket.ID, buf);
        LOGGER.debug("Resource-Flow-Daten angefordert");
    }

    /**
     * Fordert Economy-Daten vom Server an (für NPC-Liste)
     */
    public static void requestEconomyData() {
        RequestEconomyDataPacket packet = new RequestEconomyDataPacket();
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);
        ClientPlayNetworking.send(RequestEconomyDataPacket.ID, buf);
        LOGGER.debug("Economy-Daten angefordert");
    }

    /**
     * Fordert NPC-Detail-Daten vom Server an (öffnet NPCDetailScreen)
     */
    public static void requestNPCDetail(UUID workerUUID) {
        RequestNPCDetailPacket packet = new RequestNPCDetailPacket(workerUUID);
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);
        ClientPlayNetworking.send(RequestNPCDetailPacket.ID, buf);
        LOGGER.debug("NPC-Detail angefordert für {}", workerUUID);
    }

    /**
     * Verarbeitet Chaos-Faktor-Packet für Shopping List HUD
     */
    private static void handleChaosFactorPacket(ChaosFactorPacket packet) {
        ChaosListOverlay overlay = ChaosListOverlay.getInstance();

        if (packet.isReset) {
            // Liste zurücksetzen (neuer Chaos-Check beginnt)
            overlay.reset();
            LOGGER.debug("Chaos-Liste zurückgesetzt");
        } else if (packet.isFinal) {
            // Finale zeigen
            overlay.showFinale(packet.runningTotal);
            LOGGER.debug("Chaos-Check Finale: {}", packet.runningTotal);
        } else if (packet.isRolling) {
            // Rolling-Eintrag hinzufügen (Würfel-Animation in der Liste)
            overlay.addRollingEntry(packet.factorName, packet.factorValue, packet.points);
            overlay.setRunningTotal(packet.runningTotal);
            LOGGER.debug("Rolling gestartet: {} (Base: {})", packet.factorName, packet.points);
        } else {
            // Neuen Eintrag hinzufügen (oder Rolling-Eintrag aktualisieren)
            overlay.addEntry(packet.factorName, packet.factorValue, packet.points, packet.diceSymbol);
            overlay.setRunningTotal(packet.runningTotal);
            LOGGER.debug("Chaos-Faktor hinzugefügt: {} = {} (Total: {})",
                packet.factorName, packet.points, packet.runningTotal);
        }
    }

    // ===== NPC DETAIL SCREEN =====

    /**
     * Öffnet den NPC-Detail-Screen mit den empfangenen Daten
     */
    private static void openNPCDetailScreen(MinecraftClient client, OpenNPCScreenPacket packet) {
        // Daten in NPCDetailData umwandeln
        NPCDetailData data = new NPCDetailData();
        data.workerUUID = packet.workerUUID;
        data.viewerName = packet.viewerName;
        data.npcClassName = packet.npcClassName;
        data.level = packet.level;
        data.xp = packet.xp;
        data.xpForNextLevel = packet.xpForNextLevel;
        data.currentHP = packet.currentHP;
        data.maxHP = packet.maxHP;
        data.kills = packet.kills;
        data.damageDealt = packet.damageDealt;
        data.isFollowing = packet.isFollowing;
        data.followerOf = packet.followerOf;
        data.stats = packet.stats;
        data.inventory = packet.inventory;
        data.cooldownEndMs = packet.cooldownEndMs;

        // Screen öffnen
        client.setScreen(new NPCDetailScreen(data));
        LOGGER.debug("NPC-Detail-Screen geöffnet für {}", packet.viewerName);
    }

    /**
     * Sendet NPC-Action an Server (Follow, Unfollow, Reset, ClassChange)
     */
    public static void sendNPCAction(UUID workerUUID, NPCActionPacket.Action action) {
        sendNPCAction(workerUUID, action, null);
    }

    /**
     * Sendet NPC-Action an Server mit optionalem Target-Class Parameter
     */
    public static void sendNPCAction(UUID workerUUID, NPCActionPacket.Action action, String targetClass) {
        NPCActionPacket packet = new NPCActionPacket(workerUUID, action, targetClass);
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);
        ClientPlayNetworking.send(NPCActionPacket.ID, buf);
        LOGGER.debug("NPC-Action gesendet: Worker={}, Action={}, Target={}",
            workerUUID, action, targetClass);
    }
}
