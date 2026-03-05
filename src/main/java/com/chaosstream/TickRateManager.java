package com.chaosstream;

import com.chaosstream.network.NetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * Steuert den "Speed-Modus": 7 Stufen, relativ zur konfigurierten Baseline.
 *
 * Ratio = chatSpeed / baseline:
 *   Stufe 1 (< 0.25):  Totenstille  — Slowness III + Mining Fatigue II  | Mobs -60%
 *   Stufe 2 (0.25–0.6): Ruhig       — Slowness II                       | Mobs -35%
 *   Stufe 3 (0.6–0.9):  Entspannt   — Slowness I                        | Mobs -15%
 *   Stufe 4 (0.9–1.1):  Normal      — keine Effekte                     | Mobs  ±0%
 *   Stufe 5 (1.1–1.6):  Aktiv       — Speed I  + Haste I                | Mobs +40%
 *   Stufe 6 (1.6–2.5):  Hype        — Speed II + Haste II               | Mobs +90%
 *   Stufe 7 (> 2.5):    CHAOS       — Speed III + Haste II + Jump II    | Mobs +160% + Strength II
 */
public class TickRateManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("TickRateManager");

    private static final UUID MOB_SPEED_UUID     = UUID.fromString("a8f4c3d2-1b2e-4f6a-9c8d-7e5f3a2b1c0d");
    private static final UUID MOB_STRENGTH_UUID  = UUID.fromString("b9e5d4c3-2c3f-4a7b-ad9e-8f6e4b3c2d1e");
    private static final String MOB_SPEED_NAME    = "chaos_speed_mode";
    private static final String MOB_STRENGTH_NAME = "chaos_strength_mode";

    // 15s Dauer, wird alle 10s erneuert → immer aktiv
    private static final int EFFECT_DURATION = 300;

    // Labels für jede Stufe (Index 1–7)
    private static final String[] LEVEL_LABELS = {
        "",
        "§7☁ TOTENSTILLE",
        "§7◌ Ruhig",
        "§e◑ Entspannt",
        "§f● Normal",
        "§a▲ Aktiv",
        "§6▲▲ Hype",
        "§c§l⚡ CHAOS"
    };

    private static TickRateManager instance;

    private boolean enabled = false;
    private int currentLevel = 4; // Startet auf Normal
    private double lastChatSpeed = 0.0;

    private TickRateManager() {}

    public static TickRateManager getInstance() {
        if (instance == null) {
            instance = new TickRateManager();
        }
        return instance;
    }

    // ===== UPDATE =====

    public void updateFromChatSpeed(double chatSpeed, MinecraftServer server) {
        if (!enabled) return;
        lastChatSpeed = chatSpeed;

        int newLevel = calculateLevel(chatSpeed);

        if (newLevel != currentLevel) {
            LOGGER.info("Speed-Level: {} -> {} (chat={}/min, baseline={}/min, ratio={}%)",
                currentLevel, newLevel, String.format("%.1f", chatSpeed),
                String.format("%.1f", ChaosSettingsManager.getInstance().getSpeedBaseline()),
                String.format("%.0f", (chatSpeed / ChaosSettingsManager.getInstance().getSpeedBaseline()) * 100));
            currentLevel = newLevel;
            broadcastLevelChange(server, newLevel, chatSpeed);
        }

        applyEffects(server);
    }

    private int calculateLevel(double chatSpeed) {
        double baseline = ChaosSettingsManager.getInstance().getSpeedBaseline();
        if (baseline <= 0) baseline = 5.0;
        double ratio = chatSpeed / baseline;

        if (ratio < 0.25) return 1;
        if (ratio < 0.60) return 2;
        if (ratio < 0.90) return 3;
        if (ratio < 1.10) return 4;
        if (ratio < 1.60) return 5;
        if (ratio < 2.50) return 6;
        return 7;
    }

    // ===== EFFEKTE ANWENDEN =====

    public void applyEffects(MinecraftServer server) {
        if (!enabled) return;

        for (ServerWorld world : server.getWorlds()) {
            for (ServerPlayerEntity player : world.getPlayers()) {
                applyPlayerEffect(player);
            }
            for (Entity entity : world.iterateEntities()) {
                if (entity instanceof HostileEntity mob) {
                    applyMobModifiers(mob);
                }
            }
        }
    }

    private void applyPlayerEffect(ServerPlayerEntity player) {
        // Zuerst alle Speed-Effekte clearen, dann neu setzen
        player.removeStatusEffect(StatusEffects.SPEED);
        player.removeStatusEffect(StatusEffects.SLOWNESS);
        player.removeStatusEffect(StatusEffects.HASTE);
        player.removeStatusEffect(StatusEffects.MINING_FATIGUE);
        player.removeStatusEffect(StatusEffects.JUMP_BOOST);

        switch (currentLevel) {
            case 1 -> {
                // Totenstille: Slowness III + Mining Fatigue II
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.SLOWNESS, EFFECT_DURATION, 2, false, true, true));
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.MINING_FATIGUE, EFFECT_DURATION, 1, false, true, true));
            }
            case 2 -> {
                // Ruhig: Slowness II
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.SLOWNESS, EFFECT_DURATION, 1, false, true, true));
            }
            case 3 -> {
                // Entspannt: Slowness I
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.SLOWNESS, EFFECT_DURATION, 0, false, true, true));
            }
            case 4 -> {
                // Normal: keine Effekte (bereits gecleant)
            }
            case 5 -> {
                // Aktiv: Speed I + Haste I
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.SPEED, EFFECT_DURATION, 0, false, true, true));
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.HASTE, EFFECT_DURATION, 0, false, true, true));
            }
            case 6 -> {
                // Hype: Speed II + Haste II
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.SPEED, EFFECT_DURATION, 1, false, true, true));
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.HASTE, EFFECT_DURATION, 1, false, true, true));
            }
            case 7 -> {
                // CHAOS: Speed III + Haste II + Jump Boost II
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.SPEED, EFFECT_DURATION, 2, false, true, true));
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.HASTE, EFFECT_DURATION, 1, false, true, true));
                player.addStatusEffect(new StatusEffectInstance(
                    StatusEffects.JUMP_BOOST, EFFECT_DURATION, 1, false, true, true));
            }
        }
    }

    private void applyMobModifiers(HostileEntity mob) {
        EntityAttributeInstance speedAttr = mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
        EntityAttributeInstance attackAttr = mob.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);

        // Alte Modifier entfernen
        if (speedAttr != null) speedAttr.removeModifier(MOB_SPEED_UUID);
        if (attackAttr != null) attackAttr.removeModifier(MOB_STRENGTH_UUID);

        double speedMod = switch (currentLevel) {
            case 1 -> -0.60;
            case 2 -> -0.35;
            case 3 -> -0.15;
            case 4 ->  0.00;
            case 5 -> +0.40;
            case 6 -> +0.90;
            case 7 -> +1.60;
            default -> 0.0;
        };

        if (speedMod != 0.0 && speedAttr != null) {
            speedAttr.addTemporaryModifier(new EntityAttributeModifier(
                MOB_SPEED_UUID, MOB_SPEED_NAME, speedMod,
                EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
        }

        // Stufe 7: Mobs auch stärker (Strength II equivalent via Attribut)
        if (currentLevel == 7 && attackAttr != null) {
            attackAttr.addTemporaryModifier(new EntityAttributeModifier(
                MOB_STRENGTH_UUID, MOB_STRENGTH_NAME, +0.50,
                EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    // ===== CLEANUP =====

    public void removeAllEffects(MinecraftServer server) {
        if (server == null) return;

        for (ServerWorld world : server.getWorlds()) {
            for (ServerPlayerEntity player : world.getPlayers()) {
                player.removeStatusEffect(StatusEffects.SPEED);
                player.removeStatusEffect(StatusEffects.SLOWNESS);
                player.removeStatusEffect(StatusEffects.HASTE);
                player.removeStatusEffect(StatusEffects.MINING_FATIGUE);
                player.removeStatusEffect(StatusEffects.JUMP_BOOST);
            }
            for (Entity entity : world.iterateEntities()) {
                if (entity instanceof HostileEntity mob) {
                    EntityAttributeInstance sa = mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
                    EntityAttributeInstance aa = mob.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
                    if (sa != null) sa.removeModifier(MOB_SPEED_UUID);
                    if (aa != null) aa.removeModifier(MOB_STRENGTH_UUID);
                }
            }
        }
        LOGGER.info("Speed-Modus-Effekte entfernt.");
    }

    // ===== BROADCAST =====

    private void broadcastLevelChange(MinecraftServer server, int level, double chatSpeed) {
        double baseline = ChaosSettingsManager.getInstance().getSpeedBaseline();
        int ratioPercent = (int) ((chatSpeed / baseline) * 100);
        String msg = "§e[Speed] " + LEVEL_LABELS[level]
            + " §8(Stufe " + level + "/7 | Chat " + ratioPercent + "% von Baseline)";

        for (ServerWorld world : server.getWorlds()) {
            for (ServerPlayerEntity player : world.getPlayers()) {
                player.sendMessage(Text.literal(msg), true);
            }
        }

        // HUD-Overlay aktualisieren
        NetworkHandler.sendSpeedModeToAllClients(server, enabled, level, chatSpeed, baseline);
    }

    // ===== GETTER =====

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        currentLevel = 4;
        LOGGER.info("Speed-Modus: {}", enabled ? "AKTIV" : "DEAKTIVIERT");
    }

    public boolean isEnabled() { return enabled; }
    public int getCurrentLevel() { return currentLevel; }
    public double getLastChatSpeed() { return lastChatSpeed; }
    public String getLevelLabel(int level) { return level >= 1 && level <= 7 ? LEVEL_LABELS[level] : "?"; }
}
