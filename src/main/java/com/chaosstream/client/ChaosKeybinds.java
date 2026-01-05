package com.chaosstream.client;

import com.chaosstream.client.hud.ResourceFlowOverlay;
import com.chaosstream.network.*;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import com.chaosstream.network.RequestEconomyDataPacket;
import com.chaosstream.network.RequestChaosDataPacket;
import com.chaosstream.network.RequestVillageDataPacket;
import org.lwjgl.glfw.GLFW;

/**
 * Registriert und verwaltet Keybinds für Chaos Mod
 */
public class ChaosKeybinds {

    private static KeyBinding openCommandCenterKey;
    private static KeyBinding toggleFollowerModeKey;
    private static KeyBinding openResourceFlowKey;

    /**
     * Registriert alle Keybinds
     */
    public static void register() {
        // Command Center Keybind (M-Taste)
        openCommandCenterKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
            "key.chaosstream.open_command_center",
            InputUtil.Type.KEYSYM,
            GLFW.GLFW_KEY_M,
            "category.chaosstream"
        ));

        // Follower-Modus Keybind (G-Taste)
        toggleFollowerModeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chaosstream.toggle_follower_mode",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_G,
                "category.chaosstream"
        ));

        // Resource-Flow Overlay Keybind (H-Taste)
        openResourceFlowKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chaosstream.open_resource_flow",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_H,
                "category.chaosstream"
        ));

        // Client Tick Event - prüft Keybinds
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Öffne Command Center GUI
            while (openCommandCenterKey.wasPressed()) {
                if (client.player != null) {
                    // Fordere Daten vom Server an
                    requestGuiDataFromServer();

                    // Öffne GUI
                    client.setScreen(new ChaosCommandScreen());
                }
            }

            // Wechsle Follower-Modus
            while (toggleFollowerModeKey.wasPressed()) {
                if (client.player != null) {
                    // Sende Paket an den Server, um den Modus zu wechseln
                    ClientPlayNetworking.send(NetworkHandler.TOGGLE_FOLLOWER_MODE_PACKET_ID, new PacketByteBuf(Unpooled.buffer()));
                }
            }

            // Resource-Flow Overlay öffnen/schließen (H)
            while (openResourceFlowKey.wasPressed()) {
                if (client.player != null) {
                    ResourceFlowOverlay.getInstance().toggle();
                }
            }
        });
    }

    /**
     * Fordert alle GUI-Daten vom Server an
     */
    private static void requestGuiDataFromServer() {
        // Economy-Daten anfordern
        PacketByteBuf economyBuf = new PacketByteBuf(Unpooled.buffer());
        new RequestEconomyDataPacket().write(economyBuf);
        ClientPlayNetworking.send(RequestEconomyDataPacket.ID, economyBuf);

        // Chaos-Daten anfordern
        PacketByteBuf chaosBuf = new PacketByteBuf(Unpooled.buffer());
        new RequestChaosDataPacket().write(chaosBuf);
        ClientPlayNetworking.send(RequestChaosDataPacket.ID, chaosBuf);

        // Village-Daten anfordern
        PacketByteBuf villageBuf = new PacketByteBuf(Unpooled.buffer());
        new RequestVillageDataPacket().write(villageBuf);
        ClientPlayNetworking.send(RequestVillageDataPacket.ID, villageBuf);
    }
}
