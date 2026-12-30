package com.chaosstream.network;

import com.chaosstream.*;
import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.baseupgrade.BaseUpgradeOption;
import com.chaosstream.baseupgrade.PendingBaseUpgrade;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.revival.RevivalManager;
import com.chaosstream.revival.RevivalQueue;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.minecraft.entity.LivingEntity;
import java.util.*;
import java.util.stream.Collectors;

/** Chaos-, Village-, Map- und Base-Upgrade-Daten an den Client. */
final class VillageSync {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");

    /**
     * Sendet Chaos-Daten an Client (für GUI)
     */
    public static void sendChaosDataToClient(ServerPlayerEntity player) {
        try {
            ChaosManager chaosManager = ChaosMod.getChaosManager();
            WaveManager waveManager = ChaosMod.getWaveManager();

            // Chaos-Daten sammeln
            int chaosLevel = chaosManager.getChaosLevel();
            int totalChaos = chaosManager.getTotalChaos();
            double spawnMultiplier = chaosManager.getSpawnMultiplier();
            int mobSpawnCount = chaosManager.getMobSpawnCount();

            // Wave-Status (mit Fallback wenn WaveManager null ist)
            boolean isWaveActive = false;
            String wavePhase = "INACTIVE";
            int currentWaveNumber = 0;
            long waveCooldownSeconds = 0;
            int monstersAlive = 0;

            if (waveManager != null) {
                isWaveActive = waveManager.isWaveActive();
                wavePhase = waveManager.getCurrentPhase();
                currentWaveNumber = waveManager.getCurrentWaveNumber();
                waveCooldownSeconds = waveManager.getCooldownSeconds();
                monstersAlive = waveManager.getMonstersAlive(player.getServerWorld());
            }

            // Erstelle Packet
            ChaosDataPacket packet = new ChaosDataPacket(
                chaosLevel, totalChaos, spawnMultiplier, mobSpawnCount,
                isWaveActive, wavePhase, currentWaveNumber, waveCooldownSeconds, monstersAlive
            );

            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);

            // Sende an Client
            ServerPlayNetworking.send(player, ChaosDataPacket.ID, packetBuf);

            LOGGER.debug("Chaos-Daten gesendet an {} (Chaos: {}, Wave: {})",
                player.getName().getString(), chaosLevel, wavePhase);

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Chaos-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Sendet Village-Daten an Client (für GUI)
     */
    public static void sendVillageDataToClient(ServerPlayerEntity player) {
        try {
            VillageManager villageManager = ChaosMod.getVillageManager();
            TowerManager towerManager = ChaosMod.getTowerManager();
            RevivalManager revivalManager = RevivalManager.getInstance();

            // Village Core Daten
            // Ohne Core ist die Position null -> ORIGIN (sonst NPE beim Serialisieren)
            BlockPos corePos = villageManager.getCorePosition() != null ? villageManager.getCorePosition() : BlockPos.ORIGIN;
            int coreHP = villageManager.getCoreHP();
            int coreMaxHP = villageManager.getMaxHP();

            // Tower-Daten sammeln
            List<VillageDataPacket.TowerData> towers = new ArrayList<>();
            ResourceManager towerResources = ResourceManager.getInstance();
            for (Tower tower : towerManager.getAllTowers()) {
                if (tower.getType() == null) continue;
                // Kosten der nächsten Stufe (leer bei Max-Stufe) + Bezahlbarkeit
                Map<String, Integer> cost = new LinkedHashMap<>();
                boolean canAfford = !tower.isMaxLevel();
                for (Map.Entry<ResourceType, Integer> entry
                        : TowerLevelConfig.getUpgradeCost(tower.getType(), tower.getLevel() + 1).entrySet()) {
                    cost.put(entry.getKey().name(), entry.getValue());
                    if (towerResources.getResourceCount(entry.getKey()) < entry.getValue()) {
                        canAfford = false;
                    }
                }
                UUID owner = tower.getOwnerUUID();
                boolean mayUpgrade = player.hasPermissionLevel(2) || owner == null || owner.equals(player.getUuid());
                towers.add(new VillageDataPacket.TowerData(
                    tower.getId(),
                    tower.getPosition(),
                    tower.getType().toString(),
                    tower.getType().getDisplayName(),
                    tower.getLevel(),
                    TowerLevelConfig.MAX_LEVEL,
                    cost,
                    canAfford,
                    mayUpgrade
                ));
            }

            // Revival-Queue Daten
            RevivalQueue queue = revivalManager.getQueue();
            int revivalQueueSize = queue.getQueueSize();
            List<String> nextRevivals = queue.getNextRevivals(5).stream()
                .map(npc -> npc.getViewerName())
                .collect(Collectors.toList());

            // Erstelle Packet
            VillageDataPacket packet = new VillageDataPacket(
                corePos, coreHP, coreMaxHP, towers, revivalQueueSize, nextRevivals
            );

            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);

            // Sende an Client
            ServerPlayNetworking.send(player, VillageDataPacket.ID, packetBuf);

            LOGGER.debug("Village-Daten gesendet an {} (Core HP: {}/{}, Towers: {}, Queue: {})",
                player.getName().getString(), coreHP, coreMaxHP, towers.size(), revivalQueueSize);

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Village-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Sendet Live-Positionen an Client (für MAP-Tab: Core, Spieler, NPCs)
     */
    public static void sendMapDataToClient(ServerPlayerEntity player) {
        try {
            VillageManager villageManager = ChaosMod.getVillageManager();
            boolean hasCore = villageManager.hasVillageCore();
            BlockPos corePos = hasCore ? villageManager.getVillageCorePos() : BlockPos.ORIGIN;

            // Spieler in derselben Dimension wie der anfragende Spieler
            List<MapDataPacket.PlayerEntry> players = new ArrayList<>();
            for (ServerPlayerEntity other : player.getServer().getPlayerManager().getPlayerList()) {
                if (other.getServerWorld() != player.getServerWorld()) {
                    continue;
                }
                players.add(new MapDataPacket.PlayerEntry(
                    other.getUuid(), other.getName().getString(), other.getBlockPos()
                ));
            }

            // Aktive Worker-NPCs mit Live-Position
            NPCManager npcManager = NPCManager.getInstance();
            List<MapDataPacket.NpcEntry> npcs = new ArrayList<>();
            for (WorkerNPC worker : npcManager.getAllWorkers()) {
                if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                    continue;
                }
                LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
                if (entity == null || !entity.isAlive()) {
                    continue;
                }
                npcs.add(new MapDataPacket.NpcEntry(
                    worker.getUuid(),
                    worker.getViewerName(),
                    worker.getNpcClass().getDisplayName(),
                    entity.getBlockPos(),
                    (int) entity.getHealth(),
                    (int) entity.getMaxHealth()
                ));
            }

            MapDataPacket packet = new MapDataPacket(hasCore, corePos, players, npcs);
            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);
            ServerPlayNetworking.send(player, MapDataPacket.ID, packetBuf);

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Map-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Sendet den aktuellen Base-Upgrade-Status an alle verbundenen Spieler.
     * State ist global (nicht pro Spieler), daher immer Broadcast statt Einzelversand.
     */
    public static void sendBaseUpgradeDataToAllClients(net.minecraft.server.MinecraftServer server) {
        try {
            BaseUpgradeManager manager = BaseUpgradeManager.getInstance();

            boolean hasPending = manager.hasPendingUpgrade();
            List<BaseUpgradeDataPacket.BaseUpgradeOptionData> optionData = new ArrayList<>();

            if (hasPending) {
                PendingBaseUpgrade pending = manager.getPendingUpgrade();
                if (pending != null) {
                    for (BaseUpgradeOption opt : pending.getOptions()) {
                        optionData.add(new BaseUpgradeDataPacket.BaseUpgradeOptionData(
                            opt.getOptionId(),
                            opt.getType().name(),
                            opt.getGeneralBuffType() != null ? opt.getGeneralBuffType().name() : "",
                            opt.getRarity().name(),
                            opt.getRarity().getColorCode(),
                            opt.getMagnitude(),
                            opt.getDisplayString()
                        ));
                    }
                }
            }

            BaseUpgradeDataPacket packet = new BaseUpgradeDataPacket(
                manager.getLevel(), manager.getXP(), manager.getXpForNextLevel(),
                manager.getWallTierIndex(), manager.getMaxTowerSlots(), manager.getWallHPBonus(),
                manager.getDamageBoostPercent(), manager.getResourceYieldBonusPercent(), manager.getWallRegenPerInterval(),
                hasPending, optionData
            );

            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
                packet.write(buf);
                ServerPlayNetworking.send(player, BaseUpgradeDataPacket.ID, buf);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Base-Upgrade-Daten", e);
        }
    }
}
