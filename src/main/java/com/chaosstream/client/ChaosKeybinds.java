package com.chaosstream.client;

import com.chaosstream.client.hud.PlayerXPOverlay;
import com.chaosstream.client.screen.PlayerUpgradeScreen;
import com.chaosstream.network.*;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import org.lwjgl.glfw.GLFW;

/**
 * Registriert und verwaltet Keybinds für Chaos Mod
 */
public class ChaosKeybinds {

    private static KeyBinding toggleFollowerModeKey;
    private static KeyBinding openVillageTerminalKey;
    private static KeyBinding openPlayerUpgradesKey;

    /**
     * Registriert alle Keybinds
     */
    public static void register() {
        // Follower-Modus Keybind (G-Taste)
        toggleFollowerModeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chaosstream.toggle_follower_mode",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_G,
                "category.chaosstream"
        ));

        // Village Terminal Keybind (H-Taste)
        openVillageTerminalKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chaosstream.open_village_terminal",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_H,
                "category.chaosstream"
        ));

        // Player Upgrades Keybind (L-Taste)
        openPlayerUpgradesKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.chaosstream.player_upgrades",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_L,
                "category.chaosstream"
        ));

        // Client Tick Event - prüft Keybinds
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Wechsle Follower-Modus
            while (toggleFollowerModeKey.wasPressed()) {
                if (client.player != null) {
                    ClientPlayNetworking.send(NetworkHandler.TOGGLE_FOLLOWER_MODE_PACKET_ID, new PacketByteBuf(Unpooled.buffer()));
                }
            }

            // Village Terminal öffnen (H)
            while (openVillageTerminalKey.wasPressed()) {
                if (client.player != null) {
                    client.setScreen(new VillageTerminalScreen());
                }
            }

            // Player Upgrades öffnen (L)
            while (openPlayerUpgradesKey.wasPressed()) {
                if (client.player != null) {
                    PlayerStatsPacket cachedData = PlayerXPOverlay.getInstance().getCachedPacket();
                    if (cachedData != null) {
                        client.setScreen(new PlayerUpgradeScreen(cachedData));
                    }
                }
            }
        });
    }

}
