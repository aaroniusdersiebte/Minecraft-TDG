package com.chaosstream.client.hud;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.stats.NPCStat;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client-seitiger Daten-Container für NPC-Detail-Screen
 * Speichert die vom Server empfangenen NPC-Daten für die UI-Anzeige
 */
@Environment(EnvType.CLIENT)
public class NPCDetailData {
    // Identifikation
    public UUID workerUUID;
    public String viewerName;
    public String npcClassName;

    // Level & XP
    public int level;
    public int xp;
    public int xpForNextLevel;

    // HP
    public int currentHP;
    public int maxHP;

    // Kampf-Stats
    public int kills;
    public int damageDealt;

    // Follower-Status
    public boolean isFollowing;
    public UUID followerOf;

    // Stats (alle 9)
    public Map<NPCStat, Integer> stats;

    // Follower-Inventar
    public Map<ResourceType, Integer> inventory;

    // Klassenwechsel-Cooldown
    public long cooldownEndMs;

    public NPCDetailData() {
        this.stats = new EnumMap<>(NPCStat.class);
        this.inventory = new EnumMap<>(ResourceType.class);
    }

    /**
     * Berechnet XP-Fortschritt in Prozent (0-100)
     */
    public int getXPPercent() {
        if (xpForNextLevel <= 0) return 100;
        return Math.min(100, (xp * 100) / xpForNextLevel);
    }

    /**
     * Berechnet HP-Fortschritt in Prozent (0-100)
     */
    public int getHPPercent() {
        if (maxHP <= 0) return 100;
        return Math.min(100, (currentHP * 100) / maxHP);
    }

    /**
     * Gibt den deutschen Anzeigenamen der Klasse zurück
     */
    public String getClassDisplayName() {
        return switch (npcClassName) {
            case "STONE_MINER" -> "Stein-Sammler";
            case "IRON_MINER" -> "Eisen-Sammler";
            case "GOLD_MINER" -> "Gold-Sammler";
            case "FARMER" -> "Bauer";
            case "MUSHROOM_COLLECTOR" -> "Pilz-Sammler";
            case "WOOD_COLLECTOR" -> "Holz-Sammler";
            case "COOK" -> "Koch";
            case "BLACKSMITH" -> "Schmied";
            case "ALCHEMIST" -> "Alchemist";
            case "BLASTER" -> "Bastler";
            case "HEALER" -> "Heiler";
            case "BUILDER" -> "Baumeister";
            default -> npcClassName;
        };
    }

    /**
     * Gibt zurück ob Cooldown aktiv ist
     */
    public boolean hasCooldown() {
        return cooldownEndMs > System.currentTimeMillis();
    }

    /**
     * Gibt verbleibende Cooldown-Sekunden zurück
     */
    public int getRemainingCooldownSeconds() {
        long remaining = cooldownEndMs - System.currentTimeMillis();
        return remaining > 0 ? (int) (remaining / 1000) : 0;
    }

    /**
     * Formatiert Cooldown als MM:SS
     */
    public String getFormattedCooldown() {
        int seconds = getRemainingCooldownSeconds();
        int minutes = seconds / 60;
        int secs = seconds % 60;
        return String.format("%02d:%02d", minutes, secs);
    }

    /**
     * Berechnet Gesamt-Items im Inventar
     */
    public int getTotalInventoryItems() {
        return inventory.values().stream().mapToInt(Integer::intValue).sum();
    }
}
