package com.chaosstream.network;

import com.chaosstream.*;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.TheoreticalFlowCalculator;
import com.chaosstream.economy.WorkplaceManager;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.revival.RevivalManager;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.chaosstream.npc.FollowerManager;
import com.chaosstream.npc.stats.NPCStat;
import net.minecraft.entity.LivingEntity;
import java.util.*;

/** Economy- und Ressourcenfluss-Daten an den Client. */
final class EconomySync {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");

    /**
     * Sendet Economy-Daten an Client (für GUI)
     */
    public static void sendEconomyDataToClient(ServerPlayerEntity player) {
        try {
            ResourceManager resourceManager = ResourceManager.getInstance();
            NPCManager npcManager = NPCManager.getInstance();
            WorkplaceManager wpManager = WorkplaceManager.getInstance();

            // 1. Sammle Ressourcen
            Map<ResourceType, Integer> resources = resourceManager.getAllResources();

            // 2. Sammle Worker-Daten (erweitert für interaktive UI)
            List<EconomyDataPacket.WorkerData> workers = new ArrayList<>();
            FollowerManager followerManager = FollowerManager.getInstance();

            for (WorkerNPC worker : npcManager.getAllWorkers()) {
                // Nur ACTIVE Worker anzeigen
                if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                    continue;
                }

                String name = worker.getViewerName();
                String jobClass = worker.getNpcClass().getDisplayName();

                // Workplace-Position
                BlockPos workplace = wpManager.getWorkplace(worker.getNpcClass());
                String workplaceStr = workplace != null
                    ? workplace.getX() + ", " + workplace.getY() + ", " + workplace.getZ()
                    : "Keiner";

                // Status (dynamisch)
                String status;
                if (worker.isFollowing()) {
                    status = "Following";
                } else if (worker.isInCombat()) {
                    status = "Combat";
                } else {
                    status = "Active";
                }

                // HP aus Entity holen
                int currentHP = 20;
                int maxHP = 20;
                LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
                if (entity != null) {
                    currentHP = (int) entity.getHealth();
                    maxHP = (int) entity.getMaxHealth();
                }

                // Stats aus WorkerNPC
                Map<NPCStat, Integer> stats = new EnumMap<>(NPCStat.class);
                if (worker.getStats() != null) {
                    for (NPCStat stat : NPCStat.values()) {
                        int value = worker.getStats().getStat(stat);
                        if (value > 0) {
                            stats.put(stat, value);
                        }
                    }
                }

                workers.add(new EconomyDataPacket.WorkerData(
                    name, jobClass, workplaceStr, status,
                    worker.getUuid(),
                    worker.getLevel(),
                    worker.getXP(),
                    worker.getXPForNextLevel(),
                    currentHP, maxHP,
                    worker.getKills(),
                    worker.getDamageDealt(),
                    worker.isFollowing(),
                    worker.getFollowerOf(),
                    stats
                ));
            }

            // 3. Berechne Produktionsraten
            Map<ResourceType, Double> productionRates = resourceManager.calculateProductionRates();

            // 4. Erstelle Packet und schreibe in Buffer
            EconomyDataPacket packet = new EconomyDataPacket(resources, workers, productionRates);
            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);

            // 5. Sende an Client
            ServerPlayNetworking.send(player, EconomyDataPacket.ID, packetBuf);

            LOGGER.debug("Economy-Daten gesendet an {} (Resources: {}, Workers: {}, Rates: {})",
                player.getName().getString(), resources.size(), workers.size(), productionRates.size());

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Economy-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Sendet Resource-Flow-Daten an Client (für F1 Overlay)
     */
    public static void sendResourceFlowDataToClient(ServerPlayerEntity player) {
        try {
            ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
            ResourceManager rm = ResourceManager.getInstance();
            NPCManager npcManager = NPCManager.getInstance();
            VillageManager villageManager = ChaosMod.getVillageManager();

            // Sammle Ressourcen-Flow-Daten für alle 9 Ressourcen
            // NEU: Nutze theoretische Rates basierend auf aktiven NPCs (sofort, ohne 2-Min-Verzögerung)
            TheoreticalFlowCalculator flowCalc = TheoreticalFlowCalculator.getInstance();
            Map<ResourceType, Double> theoreticalProdRates = flowCalc.calculateProductionRates();
            Map<ResourceType, Double> theoreticalConsRates = flowCalc.calculateConsumptionRates();

            Map<ResourceType, ResourceFlowDataPacket.ResourceFlowData> resources = new EnumMap<>(ResourceType.class);
            for (ResourceType type : ResourceType.values()) {
                double prodRate = theoreticalProdRates.getOrDefault(type, 0.0);
                double consRate = theoreticalConsRates.getOrDefault(type, 0.0);
                double netRate = prodRate - consRate;

                resources.put(type, new ResourceFlowDataPacket.ResourceFlowData(
                    rm.getResourceCount(type),
                    prodRate,
                    consRate,
                    netRate,
                    flowCalc.getMainProducer(type),
                    flowCalc.getMainConsumer(type)
                ));
            }

            // NPC-Statistiken
            Map<com.chaosstream.npc.NPCClass, Integer> workerCounts = npcManager.getWorkerCountByClass();
            int totalNPCs = npcManager.getAllWorkers().size();
            int healerCount = workerCounts.getOrDefault(com.chaosstream.npc.NPCClass.HEALER, 0);
            // Kämpfer = Alle Klassen außer HEALER, BUILDER, ALCHEMIST
            int fighterCount = totalNPCs - healerCount
                - workerCounts.getOrDefault(com.chaosstream.npc.NPCClass.BUILDER, 0)
                - workerCounts.getOrDefault(com.chaosstream.npc.NPCClass.ALCHEMIST, 0);

            // Struktur-Status
            int coreHP = villageManager.getCoreHP();
            int coreMaxHP = villageManager.getMaxHP();
            int coreHealthPercent = coreMaxHP > 0 ? (coreHP * 100 / coreMaxHP) : 100;

            // Mauer-Status aus Blueprint (Soll- vs. Ist-Blöcke, 5s gecacht)
            WallBlueprintManager.WallStatus wallStatus =
                WallBlueprintManager.getInstance().getWallStatus(player.getServerWorld());
            int wallHealthPercent = wallStatus.healthPercent();
            int wallBlocksMissing = wallStatus.missingBlocks();

            // Tower-Count
            int towerCount = ChaosMod.getTowerManager().getTowerCount();

            // Engpässe erkennen
            List<ResourceFlowDataPacket.BottleneckData> bottlenecks = new ArrayList<>();
            for (ResourceFlowTracker.BottleneckInfo info : tracker.detectBottlenecks()) {
                bottlenecks.add(new ResourceFlowDataPacket.BottleneckData(
                    info.resource,
                    info.cause,
                    info.severity.level,
                    info.recommendation
                ));
            }

            // Revival-Daten sammeln
            RevivalManager revivalManager = RevivalManager.getInstance();
            String currentlyRevivingName = revivalManager.getCurrentlyRevivingName();
            String currentlyRevivingClass = revivalManager.getCurrentlyRevivingClass();
            int revivalRemainingSeconds = revivalManager.getRemainingRevivalSeconds();
            int revivalTotalSeconds = revivalManager.getRevivalIntervalSeconds();
            int revivalQueueSize = revivalManager.getQueue().getQueueSize();

            // Hole nächste 3 NPCs für Warteschlangen-Anzeige (überspringe den ersten, der wird gerade wiederbelebt)
            List<String> revivalQueue = new ArrayList<>();
            List<com.chaosstream.npc.WorkerNPC> nextNPCs = revivalManager.getQueue().getNextRevivals(4);
            for (int i = 1; i < nextNPCs.size() && revivalQueue.size() < 3; i++) {
                revivalQueue.add(nextNPCs.get(i).getViewerName());
            }

            // Erstelle Packet
            ResourceFlowDataPacket packet = new ResourceFlowDataPacket(
                resources, totalNPCs, fighterCount, healerCount,
                wallHealthPercent, coreHealthPercent, wallBlocksMissing, towerCount, bottlenecks,
                currentlyRevivingName, currentlyRevivingClass,
                revivalRemainingSeconds, revivalTotalSeconds, revivalQueue, revivalQueueSize
            );

            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);

            // Sende an Client
            ServerPlayNetworking.send(player, ResourceFlowDataPacket.ID, packetBuf);

            LOGGER.debug("Resource-Flow-Daten gesendet an {} ({} Ressourcen, {} Engpässe)",
                player.getName().getString(), resources.size(), bottlenecks.size());

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Resource-Flow-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Sucht gebratenes Fleisch im Spieler-Inventar
     * @return ItemStack zum Decrementieren oder null
     */
    static net.minecraft.item.ItemStack findCookedMeat(net.minecraft.server.network.ServerPlayerEntity player) {
        var cookedMeats = java.util.Set.of(
                net.minecraft.item.Items.COOKED_BEEF,
                net.minecraft.item.Items.COOKED_PORKCHOP,
                net.minecraft.item.Items.COOKED_CHICKEN,
                net.minecraft.item.Items.COOKED_MUTTON,
                net.minecraft.item.Items.COOKED_RABBIT,
                net.minecraft.item.Items.COOKED_SALMON,
                net.minecraft.item.Items.COOKED_COD
        );

        for (int i = 0; i < player.getInventory().size(); i++) {
            net.minecraft.item.ItemStack stack = player.getInventory().getStack(i);
            if (cookedMeats.contains(stack.getItem())) {
                return stack;
            }
        }
        return null;
    }
}
