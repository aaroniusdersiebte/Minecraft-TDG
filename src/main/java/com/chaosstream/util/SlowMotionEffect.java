package com.chaosstream.util;

import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Kurzer "Zeitlupe"-Effekt für alle Spieler gleichzeitig.
 * Wird beim Öffnen von GUI-Fenstern (NPC-Detail, Village-Terminal,
 * Player-Upgrade) sowie bei Lootbox-/Chaos-Drop-Events ausgelöst.
 */
public class SlowMotionEffect {
    private static final int DURATION_TICKS = 40; // 2 Sekunden
    private static final int SLOWNESS_AMPLIFIER = 2; // Slowness III
    private static final int MINING_FATIGUE_AMPLIFIER = 1; // Mining Fatigue II

    public static void trigger(MinecraftServer server) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.addStatusEffect(new StatusEffectInstance(
                StatusEffects.SLOWNESS, DURATION_TICKS, SLOWNESS_AMPLIFIER, false, false, true));
            player.addStatusEffect(new StatusEffectInstance(
                StatusEffects.MINING_FATIGUE, DURATION_TICKS, MINING_FATIGUE_AMPLIFIER, false, false, true));
        }
    }
}
