package com.chaosstream.viewer;

import com.chaosstream.GameContext;
import com.chaosstream.network.ViewerEventPacket;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Koordiniert alle Viewer-Events und sendet Notifications an Clients.
 * Singleton-Pattern.
 */
public class ViewerEventManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-viewer");

    private MinecraftServer server;

    private ViewerEventManager() {}

    public static ViewerEventManager getInstance() {
        return GameContext.get(ViewerEventManager.class, ViewerEventManager::new);
    }

    /**
     * Setzt den Server (wird bei Server-Start aufgerufen)
     */
    public void setServer(MinecraftServer server) {
        this.server = server;
    }

    /**
     * Loggt ein Viewer-Event und sendet es an alle Clients
     * @param viewerName Name des Viewers der das Event ausgelöst hat
     * @param eventType Typ des Events (REVIVE, SURPRISE, SUPPORT, PUSH)
     * @param target Ziel/Ergebnis des Events (NPC-Name, Surprise-Ergebnis, etc.)
     */
    public void logEvent(String viewerName, String eventType, String target) {
        if (server == null) {
            LOGGER.warn("Server nicht gesetzt, kann Event nicht senden");
            return;
        }

        LOGGER.info("[VIEWER EVENT] {} -> {} ({})", viewerName, eventType, target);

        // MO2 Event-Ticker + MO3 Nacht-Zusammenfassung
        switch (eventType) {
            case "REVIVE" -> com.chaosstream.overlay.EventTicker.add("revive", "✚", viewerName + " hat " + target + " wiederbelebt");
            case "SURPRISE" -> com.chaosstream.overlay.EventTicker.add("viewer", "🎡", viewerName + " drehte das Glücksrad: " + target);
            case "SUPPORT" -> com.chaosstream.overlay.EventTicker.add("viewer", "🛡", viewerName + " schickt einen Eisengolem");
            case "PUSH" -> com.chaosstream.overlay.EventTicker.add("viewer", "💪", viewerName + " hat " + target + " geboostet");
            default -> com.chaosstream.overlay.EventTicker.add("viewer", "★", viewerName + ": " + eventType);
        }

        // Erstelle Packet und sende an alle Spieler
        ViewerEventPacket packet = new ViewerEventPacket(viewerName, eventType, target);

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, ViewerEventPacket.ID, buf);
        }
    }

    /**
     * Loggt ein Revive-Event
     */
    public void logRevive(String viewerName, String npcName) {
        logEvent(viewerName, "REVIVE", npcName);
    }

    /**
     * Loggt ein Surprise-Event
     */
    public void logSurprise(String viewerName, String result) {
        logEvent(viewerName, "SURPRISE", result);
    }

    /**
     * Loggt ein Support-Event (Iron Golem)
     */
    public void logSupport(String viewerName) {
        logEvent(viewerName, "SUPPORT", "Iron Golem");
    }

    /**
     * Loggt ein Push/Boost-Event
     */
    public void logPush(String viewerName, String npcName) {
        logEvent(viewerName, "PUSH", npcName);
    }
}
