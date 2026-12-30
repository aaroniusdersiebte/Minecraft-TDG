package com.chaosstream.client;

import com.chaosstream.client.hud.ChaosListOverlay;
import com.chaosstream.client.hud.FollowerModeIndicator;
import com.chaosstream.client.hud.PlayerXPOverlay;
import com.chaosstream.client.hud.ResourceFlowOverlay;
import com.chaosstream.client.hud.SpeedMeterOverlay;
import com.chaosstream.client.hud.ViewerEventOverlay;
import com.chaosstream.client.hud.SurpriseWheelOverlay;
import com.chaosstream.client.render.CustomWorkerRenderer;
import com.chaosstream.npc.entity.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-side Mod-Entrypoint für Chaos Stream Mod
 * Verantwortlich für:
 * - Client-Side Networking (Packet-Empfang vom Server)
 * - Entity-Renderer-Registrierung (CustomWorkerEntity)
 * - Zukünftige Client-Features (Rechtsklick-Menü, JourneyMap Integration)
 */
@Environment(EnvType.CLIENT)
public class ChaosClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-client");

    @Override
    public void onInitializeClient() {
        LOGGER.info("Chaos Stream Client initialisiert!");

        // Registriere Custom Worker Entity Renderer
        EntityRendererRegistry.register(ModEntities.CUSTOM_WORKER, CustomWorkerRenderer::new);
        LOGGER.info("Custom Worker Renderer registriert!");

        // Initialize Client-Side Networking (DefenderSyncPacket, DefenderInventoryPacket)
        ClientNetworkHandler.initClient();
        LOGGER.info("Client-Side Networking bereit!");

        // Registriere Keybinds ('K' für Defender Management)
        ChaosKeybinds.register();
        LOGGER.info("Keybinds registriert!");

        // Registriere HUD-Render-Callbacks für Overlays
        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> {
            // Speed-Meter (oben links, nur wenn Speed-Modus aktiv)
            SpeedMeterOverlay.getInstance().render(drawContext, tickDelta);

            // Chaos Shopping List (rechts)
            ChaosListOverlay.getInstance().render(drawContext, tickDelta);

            // Follower Mode Icon (oben links)
            FollowerModeIndicator.getInstance().render(drawContext, tickDelta);

            // Player XP-Leiste (unter FollowerModeIndicator)
            PlayerXPOverlay.getInstance().render(drawContext, tickDelta);

            // Resource-Flow Overlay (F1, zentriert)
            ResourceFlowOverlay.getInstance().render(drawContext, tickDelta);

            // Viewer-Event Log (rechts, unter Chaos-Liste)
            ViewerEventOverlay.getInstance().render(drawContext, tickDelta);
            com.chaosstream.client.hud.UpgradeCardOverlay.getInstance().render(drawContext);

            // Surprise-Wheel (zentriert, bei Animation)
            SurpriseWheelOverlay.getInstance().render(drawContext, tickDelta);
        });
        LOGGER.info("HUD-Overlays registriert!");

        // TODO: Client-Side Rechtsklick-Event für Defender-GUI (UseEntityCallback ist Server-Side)
        // Minecraft 1.20.1 hat kein Client-Side UseEntityCallback Event
        // Rechtsklick auf Defender öffnet aktuell nur über Keybind 'K'

        // TODO: JourneyMap Plugin initialisieren
    }
}
