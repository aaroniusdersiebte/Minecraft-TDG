package com.chaosstream.util;

import net.minecraft.entity.Entity;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Kamera-Momente für Zuschauer: Partikel-Burst am NPC + Titel beim Streamer.
 * Titel laufen über eine Warteschlange, damit sie sich nicht überschreiben.
 * Nur vom Server-Thread aufrufen.
 */
public final class CameraMoment {
    private static final int TITLE_GAP_TICKS = 70;  // Abstand zwischen zwei Titeln
    private static final int MAX_QUEUE = 4;         // ältere Momente verfallen

    private record Moment(Text title, Text subtitle, SoundEvent sound) {}

    private static final Deque<Moment> QUEUE = new ArrayDeque<>();
    private static int cooldown = 0;

    private CameraMoment() {}

    /** @param npc Entity des NPCs, null wenn nicht in der Welt (z.B. Expedition) */
    public static void levelUp(Entity npc, String viewerName, int level) {
        burst(npc, ParticleTypes.TOTEM_OF_UNDYING, 60);
        com.chaosstream.overlay.EventTicker.add("levelup", "⬆", viewerName + " ist jetzt Level " + level);
        enqueue("§a" + viewerName + " ist Level " + level + "!", "§7Level-Up",
            SoundEvents.ENTITY_PLAYER_LEVELUP);
    }

    public static void bossKill(Entity npc, String viewerName, String bossName) {
        burst(npc, ParticleTypes.FIREWORK, 80);
        com.chaosstream.overlay.EventTicker.add("boss", "🏆", viewerName + " hat " + bossName + " besiegt");
        enqueue("§6" + viewerName + " hat den Boss besiegt!", bossName,
            SoundEvents.UI_TOAST_CHALLENGE_COMPLETE);
    }

    public static void death(Entity npc, String viewerName) {
        burst(npc, ParticleTypes.SOUL, 40);
        com.chaosstream.overlay.EventTicker.add("death", "☠", viewerName + " ist gefallen");
        enqueue("§c" + viewerName + " ist gefallen!", "§7Wiederbelebung mit !revive",
            SoundEvents.ENTITY_WITHER_HURT);
    }

    /** Freier Kamera-Moment ohne Partikel (z.B. Nacht-Zusammenfassung MO3). */
    public static void custom(String title, String subtitle, SoundEvent sound) {
        enqueue(title, subtitle, sound);
    }

    public static void tick(MinecraftServer server) {
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        Moment moment = QUEUE.poll();
        if (moment == null) return;

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(5, 40, 15));
            player.networkHandler.sendPacket(new SubtitleS2CPacket(moment.subtitle()));
            player.networkHandler.sendPacket(new TitleS2CPacket(moment.title()));
            player.playSound(moment.sound(), SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(0.7f), 1.0f);
        }
        cooldown = TITLE_GAP_TICKS;
    }

    private static void enqueue(String title, String subtitle, SoundEvent sound) {
        if (QUEUE.size() >= MAX_QUEUE) QUEUE.poll();
        QUEUE.add(new Moment(Text.literal(title), Text.literal(subtitle), sound));
    }

    private static void burst(Entity npc, ParticleEffect particle, int count) {
        if (npc == null || !(npc.getWorld() instanceof ServerWorld world)) return;
        world.spawnParticles(particle, npc.getX(), npc.getY() + 1.0, npc.getZ(),
            count, 0.4, 0.6, 0.4, 0.2);
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        QUEUE.clear();
        cooldown = 0;
    }
}
