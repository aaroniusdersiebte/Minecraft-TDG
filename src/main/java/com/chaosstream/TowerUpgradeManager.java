package com.chaosstream;

import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;

import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * MG5: Server-seitige Turm-Upgrade-Logik (Stufe 1 → 2 → 3).
 * Validiert Berechtigung, Max-Stufe und Ressourcen – dem Client wird nie vertraut.
 */
public final class TowerUpgradeManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChaosMod.MOD_ID);

    private TowerUpgradeManager() {
    }

    /**
     * Versucht, einen Turm um eine Stufe aufzuwerten.
     *
     * @param player  anfragender Spieler
     * @param towerId Turm-ID aus dem Village Terminal
     * @return true bei erfolgreichem Upgrade
     */
    public static boolean tryUpgrade(ServerPlayerEntity player, UUID towerId) {
        TowerManager towerManager = ChaosMod.getTowerManager();
        if (towerManager == null) {
            return false;
        }

        Tower tower = towerManager.getTowerById(towerId);
        if (tower == null || tower.getType() == null) {
            player.sendMessage(Text.literal("§c[Turm] Turm nicht gefunden (evtl. abgerissen)."), false);
            return false;
        }

        // Berechtigung: Operator, Besitzer oder besitzerloser Turm
        UUID owner = tower.getOwnerUUID();
        boolean allowed = player.hasPermissionLevel(2) || owner == null || owner.equals(player.getUuid());
        if (!allowed) {
            player.sendMessage(Text.literal("§c[Turm] Nur der Besitzer oder der Host darf diesen Turm aufwerten!"), false);
            return false;
        }

        if (tower.isMaxLevel()) {
            player.sendMessage(Text.literal("§e[Turm] " + tower.getType().getDisplayName()
                    + " ist bereits auf Höchststufe " + TowerLevelConfig.MAX_LEVEL + "."), false);
            return false;
        }

        int targetLevel = tower.getLevel() + 1;
        Map<ResourceType, Integer> cost = TowerLevelConfig.getUpgradeCost(tower.getType(), targetLevel);
        ResourceManager resources = ResourceManager.getInstance();

        // Erst alles prüfen, dann abziehen (kein Teil-Abzug bei fehlenden Ressourcen)
        StringBuilder missing = new StringBuilder();
        for (Map.Entry<ResourceType, Integer> entry : cost.entrySet()) {
            int have = resources.getResourceCount(entry.getKey());
            if (have < entry.getValue()) {
                if (missing.length() > 0) missing.append(", ");
                missing.append(entry.getValue() - have).append("x ").append(entry.getKey().getDisplayName());
            }
        }
        if (missing.length() > 0) {
            player.sendMessage(Text.literal("§c[Turm] Nicht genug Ressourcen – es fehlen: " + missing), false);
            return false;
        }

        for (Map.Entry<ResourceType, Integer> entry : cost.entrySet()) {
            resources.consumeResource(entry.getKey(), entry.getValue());
        }
        resources.saveResources();

        tower.setLevel(targetLevel);
        towerManager.save();

        MinecraftServer server = player.getServer();
        if (server != null) {
            playUpgradeEffects(server.getOverworld(), tower.getPosition(), targetLevel);
            server.getPlayerManager().broadcast(Text.literal("§6[Turm] §a" + player.getName().getString()
                    + " hat " + tower.getType().getDisplayName() + " auf §eStufe " + targetLevel
                    + " §aaufgewertet! §7(" + TowerLevelConfig.describeBonus(targetLevel) + ")"), false);
        }

        LOGGER.info("Turm {} ({}) von {} auf Stufe {} aufgewertet",
                tower.getId(), tower.getType().getId(), player.getName().getString(), targetLevel);
        return true;
    }

    /**
     * Partikel + Sounds am Turm beim Upgrade
     */
    private static void playUpgradeEffects(ServerWorld world, BlockPos pos, int level) {
        if (world == null) return;
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 4.0;
        double z = pos.getZ() + 0.5;

        world.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING, x, y, z, 40 * level, 0.8, 1.5, 0.8, 0.3);
        world.spawnParticles(ParticleTypes.HAPPY_VILLAGER, x, y - 2.0, z, 25, 1.0, 2.0, 1.0, 0.05);
        world.spawnParticles(ParticleTypes.END_ROD, x, y + 1.0, z, 15, 0.3, 0.5, 0.3, 0.08);

        world.playSound(null, pos, SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);
        world.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(1.0f), 0.8f + 0.2f * level);
    }
}
