package com.chaosstream.network;

import com.chaosstream.*;
import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.baseupgrade.BaseUpgradeOption;
import com.chaosstream.baseupgrade.PendingBaseUpgrade;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.TheoreticalFlowCalculator;
import com.chaosstream.economy.WorkplaceManager;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.player.PendingPlayerLevelUp;
import com.chaosstream.player.PlayerLevelUpOption;
import com.chaosstream.player.PlayerStat;
import com.chaosstream.player.PlayerStatContainer;
import com.chaosstream.player.PlayerStatsManager;
import com.chaosstream.revival.RevivalManager;
import com.chaosstream.revival.RevivalQueue;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.chaosstream.npc.FollowerManager;
import com.chaosstream.npc.stats.NPCStat;
import net.minecraft.entity.LivingEntity;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Server-Side Networking Handler
 * Registriert Packets und verarbeitet eingehende Commands
 *
 * Minecraft 1.20.1 Version
 */
public class NetworkHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");
    public static final Identifier TOGGLE_FOLLOWER_MODE_PACKET_ID = new Identifier("chaosstream", "toggle_follower_mode");
    public static final Identifier TRIGGER_SLOWMO_PACKET_ID = new Identifier("chaosstream", "trigger_slowmo");

    // Packet IDs für HUD-Features
    public static final Identifier CHAOS_FACTOR_PACKET_ID = ChaosFactorPacket.ID;
    public static final Identifier FOLLOWER_MODE_PACKET_ID = FollowerModePacket.ID;

    /**
     * Initialisiert Server-Side Networking
     * Wird in ChaosMod.onInitialize() aufgerufen
     */
    public static void initServer() {
        // Request-Handler registrieren (Client fordert Economy-Daten an)
        ServerPlayNetworking.registerGlobalReceiver(
            RequestEconomyDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> sendEconomyDataToClient(player));
            }
        );

        // Request-Handler für Chaos-Daten
        ServerPlayNetworking.registerGlobalReceiver(
            RequestChaosDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> sendChaosDataToClient(player));
            }
        );

        // Request-Handler für Village-Daten
        ServerPlayNetworking.registerGlobalReceiver(
            RequestVillageDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> sendVillageDataToClient(player));
            }
        );

        // Request-Handler für Map-Daten (MAP-Tab im Village Terminal)
        ServerPlayNetworking.registerGlobalReceiver(
            RequestMapDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> sendMapDataToClient(player));
            }
        );

        // Handler für Patrol-Command aus dem MAP-Tab (Klick auf Zielpunkt)
        ServerPlayNetworking.registerGlobalReceiver(
                PatrolCommandPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    PatrolCommandPacket packet = PatrolCommandPacket.read(buf);
                    server.execute(() -> handlePatrolCommand(player, packet));
                }
        );

        // Handler für Turm-Upgrade aus dem TÜRME-Tab (MG5) - Validierung komplett server-seitig
        ServerPlayNetworking.registerGlobalReceiver(
                TowerUpgradePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    TowerUpgradePacket packet = TowerUpgradePacket.read(buf);
                    server.execute(() -> {
                        TowerUpgradeManager.tryUpgrade(player, packet.towerId);
                        sendVillageDataToClient(player);
                        sendEconomyDataToClient(player);
                    });
                }
        );

        // Request-Handler für Expeditions-Daten (EXPEDITION-Tab im Village Terminal)
        ServerPlayNetworking.registerGlobalReceiver(
            RequestExpeditionDataPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                server.execute(() -> sendExpeditionDataToClient(player));
            }
        );

        // Handler für Expeditions-Start aus dem EXPEDITION-Tab
        ServerPlayNetworking.registerGlobalReceiver(
            SendExpeditionPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                SendExpeditionPacket packet = SendExpeditionPacket.read(buf);
                server.execute(() -> handleSendExpedition(player, packet));
            }
        );

        // Handler für Follower-Modus-Umschaltung
        ServerPlayNetworking.registerGlobalReceiver(
                TOGGLE_FOLLOWER_MODE_PACKET_ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> {
                        NPCManager.getInstance().toggleFollowerMode(player);
                    });
                }
        );

        // Handler für Follow/Unfollow NPC aus GUI
        ServerPlayNetworking.registerGlobalReceiver(
                FollowNPCPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    FollowNPCPacket packet = FollowNPCPacket.read(buf);
                    server.execute(() -> handleFollowNPCPacket(player, packet));
                }
        );

        // Request-Handler für Resource-Flow-Daten (F1 Overlay)
        ServerPlayNetworking.registerGlobalReceiver(
                RequestResourceFlowPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> sendResourceFlowDataToClient(player));
                }
        );

        // Handler für NPC-Aktionen aus Detail-Screen (Follow, Unfollow, Reset, ClassChange)
        ServerPlayNetworking.registerGlobalReceiver(
                NPCActionPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    NPCActionPacket packet = NPCActionPacket.read(buf);
                    server.execute(() -> handleNPCActionPacket(player, packet));
                }
        );

        // Handler für NPC-Detail-Request aus VillageTerminalScreen NPC-Liste
        ServerPlayNetworking.registerGlobalReceiver(
                RequestNPCDetailPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    RequestNPCDetailPacket packet = RequestNPCDetailPacket.read(buf);
                    server.execute(() -> {
                        WorkerNPC worker = NPCManager.getInstance().getWorkerByUUID(packet.workerUUID);
                        if (worker != null) {
                            sendOpenNPCScreenPacket(player, worker);
                        }
                    });
                }
        );

        // Handler für Spieler-Upgrade-Choice (C2S)
        ServerPlayNetworking.registerGlobalReceiver(
                PlayerUpgradeChoicePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    PlayerUpgradeChoicePacket packet = PlayerUpgradeChoicePacket.read(buf);
                    server.execute(() -> {
                        boolean success = PlayerStatsManager.getInstance().processLevelUpChoice(player, packet.choice);
                        if (success) {
                            sendPlayerStatsToClient(player);
                        }
                    });
                }
        );

        // Handler für Base-Upgrade-Choice (C2S) - nur Operatoren dürfen wählen
        ServerPlayNetworking.registerGlobalReceiver(
                BaseUpgradeChoicePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    BaseUpgradeChoicePacket packet = BaseUpgradeChoicePacket.read(buf);
                    server.execute(() -> {
                        if (!player.hasPermissionLevel(2)) {
                            player.sendMessage(net.minecraft.text.Text.literal(
                                "§cNur der Host/Streamer (Operator) darf Base-Upgrades wählen!"), false);
                            return;
                        }
                        boolean success = BaseUpgradeManager.getInstance().processChoice(packet.choice);
                        if (success) {
                            sendBaseUpgradeDataToAllClients(server);
                        }
                    });
                }
        );

        // Handler für Mauer-Erfassung (C2S) - nur Operatoren dürfen erfassen (ersetzt /chaos setwall)
        ServerPlayNetworking.registerGlobalReceiver(
                WallCaptureRequestPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    WallCaptureRequestPacket packet = WallCaptureRequestPacket.read(buf);
                    server.execute(() -> {
                        if (!player.hasPermissionLevel(2)) {
                            player.sendMessage(net.minecraft.text.Text.literal(
                                "§cNur der Host/Streamer (Operator) darf die Mauer erfassen!"), false);
                            return;
                        }

                        int radius = Math.max(5, Math.min(128, packet.radius));
                        VillageManager villageManager = ChaosMod.getVillageManager();
                        BlockPos center = villageManager.hasVillageCore()
                            ? villageManager.getVillageCorePos()
                            : player.getBlockPos();

                        WallBlueprintManager.getInstance().setBlueprintFromWorld(player.getServerWorld(), center, radius);
                        int count = WallBlueprintManager.getInstance().getBlueprintSize();

                        player.sendMessage(net.minecraft.text.Text.literal(
                            "§a[TD] Mauer erfasst: " + count + " Blöcke (Radius " + radius
                                + ", Center " + center.toShortString() + ")"), false);
                    });
                }
        );

        // Handler für Zeitlupe-Trigger (Fenster-Öffnen im Client)
        ServerPlayNetworking.registerGlobalReceiver(
                TRIGGER_SLOWMO_PACKET_ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> com.chaosstream.util.SlowMotionEffect.trigger(server));
                }
        );

        // Request-Handler für Command-State (COMMANDS-Tab im Village Terminal)
        ServerPlayNetworking.registerGlobalReceiver(
                RequestCommandStatePacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    server.execute(() -> sendCommandStateToClient(player));
                }
        );

        // Handler für Command-Ausführung aus dem COMMANDS-Tab
        ServerPlayNetworking.registerGlobalReceiver(
                ExecuteChaosCommandPacket.ID,
                (server, player, handler, buf, responseSender) -> {
                    ExecuteChaosCommandPacket packet = ExecuteChaosCommandPacket.read(buf);
                    server.execute(() -> handleExecuteChaosCommand(server, player, packet));
                }
        );

        LOGGER.info("Server-Side Networking initialisiert!");
    }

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
     * Verarbeitet Patrol-Command aus dem MAP-Tab (Klick auf Zielpunkt)
     */
    private static void handlePatrolCommand(ServerPlayerEntity player, PatrolCommandPacket packet) {
        try {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByUUID(packet.workerUUID);
            if (worker == null || worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                return;
            }
            worker.setPatrolTarget(packet.target);
            LOGGER.debug("Patrol-Ziel gesetzt für {}: {}", worker.getViewerName(), packet.target);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Verarbeiten des Patrol-Commands von {}", player.getName().getString(), e);
        }
    }

    /**
     * Sendet Freiwilligen-Pool + aktive Expeditionen an Client (EXPEDITION-Tab)
     * Ungültige/veraltete Freiwillige (kein aktiver NPC, bereits unterwegs) werden hier gefiltert.
     */
    public static void sendExpeditionDataToClient(ServerPlayerEntity player) {
        try {
            com.chaosstream.npc.expedition.ExpeditionManager expeditionManager =
                com.chaosstream.npc.expedition.ExpeditionManager.getInstance();
            NPCManager npcManager = NPCManager.getInstance();

            List<ExpeditionDataPacket.VolunteerEntry> volunteers = new ArrayList<>();
            for (com.chaosstream.npc.expedition.ExpeditionVolunteer volunteer : expeditionManager.getVolunteers()) {
                WorkerNPC worker = npcManager.getWorkerByUUID(volunteer.workerUuid());
                if (worker == null || worker.getState() != WorkerNPC.WorkerState.ACTIVE || worker.isOnExpedition()) {
                    continue;
                }
                volunteers.add(new ExpeditionDataPacket.VolunteerEntry(
                    worker.getUuid(),
                    worker.getViewerName(),
                    worker.getNpcClass().getDisplayName(),
                    worker.getLevel(),
                    worker.getStats().getStat(NPCStat.STRENGTH),
                    worker.getStats().getStat(NPCStat.DEFENSE),
                    worker.getStats().getStat(NPCStat.VITALITY)
                ));
            }

            long now = System.currentTimeMillis();
            List<ExpeditionDataPacket.ActiveEntry> active = new ArrayList<>();
            for (com.chaosstream.npc.expedition.ActiveExpedition expedition : expeditionManager.getActiveExpeditions()) {
                List<String> memberNames = new ArrayList<>();
                for (UUID memberUuid : expedition.getMemberUuids()) {
                    WorkerNPC member = npcManager.getWorkerByUUID(memberUuid);
                    memberNames.add(member != null ? member.getViewerName() : "?");
                }
                int remainingSeconds = (int) Math.max(0, (expedition.getEndsAt() - now) / 1000);
                active.add(new ExpeditionDataPacket.ActiveEntry(
                    expedition.getId(), expedition.getQuest().name(), memberNames, remainingSeconds));
            }

            ExpeditionDataPacket packet = new ExpeditionDataPacket(volunteers, active);
            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);
            ServerPlayNetworking.send(player, ExpeditionDataPacket.ID, packetBuf);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Expeditions-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Verarbeitet Expeditions-Start aus dem EXPEDITION-Tab. Server validiert erneut (spec.md
     * Abschnitt 3) über {@link com.chaosstream.npc.expedition.ExpeditionManager#startExpedition}.
     */
    private static void handleSendExpedition(ServerPlayerEntity player, SendExpeditionPacket packet) {
        try {
            NPCManager npcManager = NPCManager.getInstance();
            List<WorkerNPC> members = new ArrayList<>();
            for (UUID uuid : packet.workerUuids) {
                WorkerNPC worker = npcManager.getWorkerByUUID(uuid);
                if (worker != null) {
                    members.add(worker);
                }
            }

            com.chaosstream.npc.expedition.ExpeditionQuest quest;
            try {
                quest = com.chaosstream.npc.expedition.ExpeditionQuest.valueOf(packet.questName);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("Unbekannte Expeditions-Quest von {}: {}", player.getName().getString(), packet.questName);
                return;
            }

            Optional<com.chaosstream.npc.expedition.ActiveExpedition> started =
                com.chaosstream.npc.expedition.ExpeditionManager.getInstance()
                    .startExpedition(members, quest, System.currentTimeMillis());

            if (started.isPresent()) {
                player.sendMessage(net.minecraft.text.Text.literal(
                    "§a✓ Expedition gestartet: " + quest.getDisplayName() + " (" + started.get().getPartySize() + " Mitglieder)"), false);
            } else {
                player.sendMessage(net.minecraft.text.Text.literal(
                    "§cExpedition konnte nicht gestartet werden (NPCs nicht verfügbar)"), false);
            }

            sendExpeditionDataToClient(player);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Verarbeiten des Expeditions-Starts von {}", player.getName().getString(), e);
        }
    }

    /**
     * Sendet alle GUI-Daten an Client (Economy, Chaos, Village)
     * Wird beim Öffnen des GUIs aufgerufen
     */
    public static void sendAllGuiDataToClient(ServerPlayerEntity player) {
        sendEconomyDataToClient(player);
        sendChaosDataToClient(player);
        sendVillageDataToClient(player);
    }

    /**
     * Verarbeitet Follow/Unfollow-Request aus GUI
     */
    private static void handleFollowNPCPacket(ServerPlayerEntity player, FollowNPCPacket packet) {
        try {
            NPCManager npcManager = NPCManager.getInstance();
            FollowerManager followerManager = FollowerManager.getInstance();

            // Worker finden
            WorkerNPC worker = npcManager.getWorkerByUUID(packet.workerUUID);
            if (worker == null) {
                LOGGER.warn("Follow-Request für unbekannten Worker: {}", packet.workerUUID);
                return;
            }

            if (packet.follow) {
                // Follow-Request
                boolean success = followerManager.assignFollower(player, worker.getUuid());
                if (success) {
                    LOGGER.info("Follower zugewiesen via GUI: {} → {}",
                        worker.getViewerName(), player.getName().getString());
                }
            } else {
                // Unfollow-Request
                followerManager.unassignFollower(worker.getUuid(), true);
                LOGGER.info("Follower entfernt via GUI: {} → {}",
                    worker.getViewerName(), player.getName().getString());
            }

            // Economy-Daten aktualisieren (UI refresh)
            sendEconomyDataToClient(player);

        } catch (Exception e) {
            LOGGER.error("Fehler bei Follow-Request für Worker {}", packet.workerUUID, e);
        }
    }

    // ===== RESOURCE-FLOW OVERLAY =====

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

    // ===== HUD-FEATURE PACKETS =====

    /**
     * Sendet Speed-Modus-Status an alle Spieler (für SpeedMeterOverlay)
     */
    public static void sendSpeedModeToAllClients(net.minecraft.server.MinecraftServer server,
                                                  boolean enabled, int level, double chatSpeed, double baseline) {
        SpeedModePacket packet = new SpeedModePacket(enabled, level, chatSpeed, baseline);
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, SpeedModePacket.ID, buf);
        }
    }

    /**
     * Sendet Chaos-Faktor an alle Spieler (für Shopping List Display)
     */
    public static void sendChaosFactorToAllClients(net.minecraft.server.MinecraftServer server, ChaosFactorPacket packet) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, CHAOS_FACTOR_PACKET_ID, buf);
        }
    }

    /**
     * Sendet Follower-Modus + Follower-Liste an einen Spieler (für HUD)
     */
    public static void sendFollowerModeToClient(ServerPlayerEntity player, boolean isAggressive, List<FollowerModePacket.FollowerInfo> followers) {
        FollowerModePacket packet = new FollowerModePacket(isAggressive, followers);
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);

        ServerPlayNetworking.send(player, FOLLOWER_MODE_PACKET_ID, buf);
        LOGGER.debug("Follower-Modus gesendet an {}: {} ({} Follower)",
            player.getName().getString(), isAggressive ? "AGGRESSIVE" : "DEFENSIVE", followers.size());
    }

    // ===== NPC DETAIL SCREEN =====

    /**
     * Sendet NPC-Detail-Screen-Daten an Client
     * Wird aufgerufen wenn Spieler auf NPC rechtsklickt
     */
    public static void sendOpenNPCScreenPacket(ServerPlayerEntity player, WorkerNPC worker) {
        try {
            NPCManager npcManager = NPCManager.getInstance();

            // HP aus Entity holen
            int currentHP = 20;
            int maxHP = 20;
            LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity != null) {
                currentHP = (int) entity.getHealth();
                maxHP = (int) entity.getMaxHealth();
            }

            // Stats sammeln
            Map<NPCStat, Integer> stats = new EnumMap<>(NPCStat.class);
            if (worker.getStats() != null) {
                for (NPCStat stat : NPCStat.values()) {
                    stats.put(stat, worker.getStats().getStat(stat));
                }
            }

            // Inventar (nur bei Follower befüllt)
            Map<ResourceType, Integer> inventory = new EnumMap<>(ResourceType.class);
            if (worker.isFollowing() && worker.getFollowerInventory() != null) {
                inventory.putAll(worker.getFollowerInventory());
            }

            // Cooldown-Ende berechnen
            long cooldownEndMs = 0;
            ClassChangeManager ccm = ClassChangeManager.getInstance();
            if (!ccm.canChangeClass(worker.getViewerName())) {
                // Holen wir das Cooldown-Ende direkt aus der Map (leider nicht public, daher Workaround)
                // Für jetzt: 0 = kein Cooldown sichtbar (kann später verbessert werden)
                cooldownEndMs = System.currentTimeMillis() + 10 * 60 * 1000; // 10 Minuten Cooldown
            }

            // Packet erstellen
            OpenNPCScreenPacket packet = new OpenNPCScreenPacket(
                    worker.getUuid(),
                    worker.getViewerName(),
                    worker.getNpcClass().name(),
                    worker.getLevel(),
                    worker.getXP(),
                    worker.getXPForNextLevel(),
                    currentHP,
                    maxHP,
                    worker.getKills(),
                    worker.getDamageDealt(),
                    worker.isFollowing(),
                    worker.getFollowerOf(),
                    stats,
                    inventory,
                    cooldownEndMs
            );

            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, OpenNPCScreenPacket.ID, buf);

            LOGGER.debug("NPC-Detail-Screen gesendet an {} für Worker {}",
                    player.getName().getString(), worker.getViewerName());

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden des NPC-Detail-Screens", e);
        }
    }

    /**
     * Verarbeitet NPC-Aktionen aus dem Detail-Screen
     */
    private static void handleNPCActionPacket(ServerPlayerEntity player, NPCActionPacket packet) {
        try {
            NPCManager npcManager = NPCManager.getInstance();
            FollowerManager followerManager = FollowerManager.getInstance();

            WorkerNPC worker = npcManager.getWorkerByUUID(packet.workerUUID);
            if (worker == null) {
                LOGGER.warn("NPC-Action für unbekannten Worker: {}", packet.workerUUID);
                return;
            }

            switch (packet.action) {
                case FOLLOW -> {
                    boolean success = followerManager.assignFollower(player, worker.getUuid());
                    if (success) {
                        LOGGER.info("Follower zugewiesen via NPC-Screen: {} → {}",
                                worker.getViewerName(), player.getName().getString());
                    }
                }

                case UNFOLLOW -> {
                    followerManager.unassignFollower(worker.getUuid(), true);
                    LOGGER.info("Follower entfernt via NPC-Screen: {}",
                            worker.getViewerName());
                }

                case RESET_AI -> {
                    com.chaosstream.npc.entity.CustomWorkerEntity entity =
                            npcManager.getEntityByWorkerUUID(worker.getUuid());
                    if (entity != null) {
                        npcManager.safeResetAI(entity, worker.getNpcClass());
                        player.sendMessage(net.minecraft.text.Text.literal(
                                "§aAI zurückgesetzt für " + worker.getViewerName()), false);
                        LOGGER.info("AI Reset via NPC-Screen: {}", worker.getViewerName());
                    }
                }

                case CHANGE_CLASS -> {
                    if (packet.targetClass == null) {
                        LOGGER.warn("CHANGE_CLASS ohne targetClass!");
                        return;
                    }

                    // KEIN Cooldown für Admin-Aktionen via GUI
                    boolean success = npcManager.changeNPCClass(worker.getViewerName(), packet.targetClass);
                    if (success) {
                        player.sendMessage(net.minecraft.text.Text.literal(
                                "§aKlasse gewechselt zu " + packet.targetClass), false);
                    } else {
                        player.sendMessage(net.minecraft.text.Text.literal(
                                "§cKlassenwechsel fehlgeschlagen!"), false);
                    }
                }

                case HEAL_NPC -> {
                    // Hole Entity
                    var entity = npcManager.getEntityByWorkerUUID(worker.getUuid());
                    if (entity == null || !entity.isAlive()) {
                        player.sendMessage(net.minecraft.text.Text.literal("§cNPC nicht gefunden!"), false);
                        return;
                    }

                    // Prüfe ob NPC Heilung braucht
                    if (entity.getHealth() >= entity.getMaxHealth()) {
                        player.sendMessage(net.minecraft.text.Text.literal("§eNPC hat volle HP!"), false);
                        return;
                    }

                    // Suche gebratenes Fleisch im Spieler-Inventar
                    net.minecraft.item.ItemStack cookedMeat = findCookedMeat(player);
                    if (cookedMeat == null || cookedMeat.isEmpty()) {
                        player.sendMessage(net.minecraft.text.Text.literal("§cKein gebratenes Fleisch im Inventar!"), false);
                        return;
                    }

                    // Heile NPC um 4 HP
                    float newHealth = Math.min(entity.getHealth() + 4.0f, entity.getMaxHealth());
                    entity.setHealth(newHealth);

                    // Entferne 1 Fleisch
                    cookedMeat.decrement(1);

                    // Feedback
                    player.sendMessage(net.minecraft.text.Text.literal(
                            "§a" + worker.getViewerName() + " wurde geheilt! (+4 HP)"), false);
                    LOGGER.info("NPC {} geheilt via GUI (HP: {}/{})",
                            worker.getViewerName(), (int) newHealth, (int) entity.getMaxHealth());
                }
            }

            // Aktualisiertes Packet senden (UI refresh)
            worker = npcManager.getWorkerByUUID(packet.workerUUID);  // Neu laden
            if (worker != null) {
                sendOpenNPCScreenPacket(player, worker);
            }

        } catch (Exception e) {
            LOGGER.error("Fehler bei NPC-Action für Worker {}", packet.workerUUID, e);
        }
    }

    // ===== PLAYER STATS =====

    /**
     * Sendet Spieler-Stats (XP, Level, Stats, PendingLevelUp) an Client
     */
    public static void sendPlayerStatsToClient(ServerPlayerEntity player) {
        try {
            PlayerStatsManager manager = PlayerStatsManager.getInstance();
            PlayerStatsManager.PlayerData data = manager.getPlayerData(player.getUuid());

            int xp = 0;
            int xpForNextLevel = PlayerStatsManager.getXPForNextLevel(1);
            int level = 1;
            Map<PlayerStat, Integer> stats = new EnumMap<>(PlayerStat.class);

            if (data != null) {
                xp = data.xp;
                level = data.level;
                xpForNextLevel = PlayerStatsManager.getXPForNextLevel(level);
                stats = data.stats.getAllStats();
            }

            boolean hasPending = manager.hasPendingLevelUp(player.getUuid());
            List<PlayerStatsPacket.PlayerLevelUpOptionData> optionData = new ArrayList<>();

            if (hasPending) {
                PendingPlayerLevelUp pending = manager.getPendingLevelUp(player.getUuid());
                if (pending != null) {
                    for (PlayerLevelUpOption opt : pending.getOptions()) {
                        optionData.add(new PlayerStatsPacket.PlayerLevelUpOptionData(
                            opt.getOptionId(),
                            opt.getStat().getDisplayName(),
                            opt.getRarity().name(),
                            opt.getRarity().getColorCode(),
                            opt.getValue(),
                            opt.getDisplayString()
                        ));
                    }
                }
            }

            PlayerStatsPacket packet = new PlayerStatsPacket(xp, xpForNextLevel, level, stats, hasPending, optionData);
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, PlayerStatsPacket.ID, buf);

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Player-Stats an {}", player.getName().getString(), e);
        }
    }

    // ===== BASE-UPGRADE =====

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

    // ===== COMMANDS-TAB (Village Terminal) =====

    /**
     * Sendet aktuellen Toggle-/Baseline-Status für das COMMANDS-Tab an Client
     */
    public static void sendCommandStateToClient(ServerPlayerEntity player) {
        try {
            ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
            ScoreboardManager scoreboardManager = ChaosMod.getScoreboardManager();

            ChaosCommandStatePacket packet = new ChaosCommandStatePacket(
                settings.isWavesEnabled(),
                settings.isSpeedModeEnabled(),
                settings.getSpeedBaseline(),
                settings.isAutoDropEnabled(),
                scoreboardManager.isEnabled(),
                settings.isPaused(),
                ChaosMod.getChaosManager() != null ? ChaosMod.getChaosManager().getChaosLevel() : 0,
                ChaosMod.getWaveManager() != null ? ChaosMod.getWaveManager().getCurrentPhase() : "INACTIVE",
                ChaosMod.getWaveManager() != null ? ChaosMod.getWaveManager().getCurrentWaveNumber() : 0,
                TickRateManager.getInstance().getCurrentLevel()
            );

            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, ChaosCommandStatePacket.ID, buf);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden des Command-States an {}", player.getName().getString(), e);
        }
    }

    /**
     * Führt einen /chaos-Subcommand aus, der über das COMMANDS-Tab ausgelöst wurde.
     * Läuft über den bestehenden Brigadier-Dispatcher (CommandHandler.register),
     * damit alle Argument-Validierungen und Berechtigungen unverändert greifen -
     * keine duplizierte Command-Logik.
     */
    private static void handleExecuteChaosCommand(net.minecraft.server.MinecraftServer server,
                                                    ServerPlayerEntity player, ExecuteChaosCommandPacket packet) {
        try {
            String fullCommand = "chaos " + packet.argsString;
            server.getCommandManager().executeWithPrefix(player.getCommandSource(), fullCommand);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Ausführen des Chaos-Commands '{}' für {}",
                packet.argsString, player.getName().getString(), e);
            player.sendMessage(net.minecraft.text.Text.literal("§cFehler beim Ausführen: " + e.getMessage()), false);
        }

        // UI-Refresh: betroffene Tabs sofort aktualisieren
        sendCommandStateToClient(player);
        sendEconomyDataToClient(player);
        sendResourceFlowDataToClient(player);
    }

    /**
     * Sucht gebratenes Fleisch im Spieler-Inventar
     * @return ItemStack zum Decrementieren oder null
     */
    private static net.minecraft.item.ItemStack findCookedMeat(net.minecraft.server.network.ServerPlayerEntity player) {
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
