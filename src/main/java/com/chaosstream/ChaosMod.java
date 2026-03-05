package com.chaosstream;

import com.chaosstream.network.NetworkHandler;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.WorkplaceManager;
import com.chaosstream.player.PlayerStatsManager;
import com.chaosstream.revival.RevivalManager;
import com.chaosstream.viewer.ViewerEventManager;
import com.chaosstream.viewer.SurpriseEventManager;
import com.chaosstream.viewer.TemporaryEntityManager;
import com.chaosstream.viewer.BoostManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ChaosMod implements ModInitializer {
    public static final String MOD_ID = "chaosstream";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // Server-Referenz für globalen Zugriff
    private static MinecraftServer server;

    private static ChaosManager chaosManager;
    private static VillageManager villageManager;
    private static FileWatcher fileWatcher;
    private static SpawnHandler spawnHandler;
    private static TowerManager towerManager;
    private static TowerAttackLogic towerAttackLogic;
    private static StatsManager statsManager;
    private static ScoreboardManager scoreboardManager;
    private static WallBlueprintManager wallBlueprintManager;

    // Neue Economy-Manager
    private static NPCManager npcManager;
    private static ResourceManager resourceManager;
    private static RevivalManager revivalManager;
    private static WorkplaceManager workplaceManager;
    private static DayNightManager dayNightManager;
    private static ClassChangeManager classChangeManager;

    @Override
    public void onInitialize() {
        LOGGER.info("Chaos Stream Mod initializing...");

        // WICHTIG: Entity-Registrierung VOR allen anderen Initialisierungen!
        com.chaosstream.npc.entity.ModEntities.initialize();

        // Initialize networking
        NetworkHandler.initServer();

        // Initialize managers
        chaosManager = new ChaosManager();
        villageManager = new VillageManager();
        spawnHandler = new SpawnHandler();
        fileWatcher = new FileWatcher(chaosManager, spawnHandler);
        towerManager = new TowerManager();
        towerAttackLogic = new TowerAttackLogic(towerManager);
        statsManager = StatsManager.getInstance(); // Singleton
        scoreboardManager = new ScoreboardManager();
        wallBlueprintManager = WallBlueprintManager.getInstance();

        // Initialize Player-Level-System
        PlayerStatsManager.getInstance().init();

        // Initialize Economy-Systeme
        npcManager = NPCManager.getInstance();
        resourceManager = ResourceManager.getInstance();
        revivalManager = RevivalManager.getInstance();
        workplaceManager = WorkplaceManager.getInstance();
        dayNightManager = new DayNightManager();
        classChangeManager = ClassChangeManager.getInstance();

        // Register tower placement handler
        TowerPlacementHandler placementHandler = new TowerPlacementHandler(towerManager, villageManager);
        placementHandler.register();

        // Register commands
        CommandRegistrationCallback.EVENT.register(CommandHandler::register);

        // Register server lifecycle events
        // Initialisiere Settings + Speed-System beim Mod-Start
        ChaosSettingsManager.getInstance();
        TickRateManager.getInstance().setEnabled(ChaosSettingsManager.getInstance().isSpeedModeEnabled());

        ServerLifecycleEvents.SERVER_STARTED.register(serverInstance -> {
            LOGGER.info("Server started - Starting file watcher...");
            server = serverInstance;  // Speichere Server-Referenz für globalen Zugriff

            // WICHTIG: Reset Singletons für Server-Neustart (lädt NPCs neu aus Datei)
            NPCManager.resetInstance();
            npcManager = NPCManager.getInstance();

            fileWatcher.start();

            // Initialisiere Glowing-Teams für Rüstungs-Effekte
            com.chaosstream.util.GlowingTeamManager.getInstance().initializeTeams(server);

            // Cleanup: Entferne verwaiste Worker-Entities
            ServerWorld overworld = server.getOverworld();
            if (overworld != null) {
                npcManager.cleanupOrphanedWorkers(overworld);
            }

            // Cleanup: Entferne alte Follower-Zuweisungen und BossBars
            com.chaosstream.npc.FollowerManager.getInstance().onServerStart(server);

            // Initialisiere Viewer-Event-System
            ViewerEventManager.getInstance().setServer(server);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(stoppingServer -> {
            LOGGER.info("Server stopping - Stopping file watcher...");
            fileWatcher.stop();
            chaosManager.save();
            villageManager.save();
            towerManager.save();
            wallBlueprintManager.save();

            // Speichere Economy-Daten
            npcManager.saveNPCs();
            resourceManager.saveResources();
            revivalManager.saveQueue();
            workplaceManager.saveWorkplaces();
            classChangeManager.saveCooldowns();

            // CLEANUP: Entferne alle Entities und BossBars für sauberen Neustart
            npcManager.despawnAllWorkers(stoppingServer);
            com.chaosstream.npc.FollowerManager.getInstance().removeAllBossBars(stoppingServer);

            // Server-Referenz zurücksetzen
            server = null;
        });

        // Player-Join: Attribute wiederherstellen + Stats an Client senden
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, joinServer) -> {
            net.minecraft.server.network.ServerPlayerEntity joinPlayer = handler.player;
            // Verzögert ausführen (Spieler muss vollständig geladen sein)
            joinServer.execute(() -> {
                PlayerStatsManager.getInstance().onPlayerJoin(joinPlayer);
                NetworkHandler.sendPlayerStatsToClient(joinPlayer);
            });
        });

        // Register player disconnect event (Follower-System & Full Cleanup)
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, disconnectServer) -> {
            LOGGER.info("Player disconnected: {} - Performing Full Cleanup...", handler.player.getName().getString());
            
            // 1. Speichere aktuellen Stand (Safety)
            npcManager.saveNPCs();
            
            // 2. Entferne Follower-Zuweisungen (Legacy cleanup)
            com.chaosstream.npc.FollowerManager.getInstance().onPlayerDisconnect(handler.player.getUuid());
            
            // 3. Entferne ALLE BossBars (UI Cleanup)
            com.chaosstream.npc.FollowerManager.getInstance().removeAllBossBars(disconnectServer);
            
            // 4. Despawn ALL Workers (Clean Slate für nächsten Stream/Session)
            npcManager.despawnAllWorkers(disconnectServer);
        });

        // Register tick events for monster spawning, tower attacks, scoreboard, and stats
        ServerTickEvents.END_SERVER_TICK.register(tickServer -> {
            spawnHandler.onServerTick(tickServer, chaosManager);

            // Process tower attacks and player door handling for all worlds
            tickServer.getWorlds().forEach(world -> {
                towerAttackLogic.tick(world);
                PlayerDoorHandler.onServerTick(world); // Auto-open iron doors for players
            });

            // Economy-System Ticks
            dayNightManager.tick(tickServer);           // Tag/Nacht-Wechsel
            resourceManager.tick(tickServer);           // Produktions-Ketten
            revivalManager.tick(tickServer);            // Revival-System

            // Viewer-Event-System Tick (verzögerte Events)
            SurpriseEventManager.getInstance().tick(tickServer);
            TemporaryEntityManager.getInstance().tick(tickServer);
            BoostManager.getInstance().tick(tickServer);

            // Follower-System Ticks
            com.chaosstream.npc.FollowerManager followerManager = com.chaosstream.npc.FollowerManager.getInstance();
            followerManager.tickResourceGeneration(tickServer);
            followerManager.tickFollowerMovement(tickServer);  // Direkte Navigation (umgeht Brain-System)

            // BossBar-Update nur jede Sekunde (Performance)
            if (tickServer.getTicks() % 20 == 0) {
                followerManager.updateBossBars(tickServer);
            }

            // Nametag DataTracker Sync (2x pro Sekunde für flüssige HP/Activity Updates)
            if (tickServer.getTicks() % 10 == 0) {
                com.chaosstream.npc.NPCManager.getInstance().tickSyncedData();
            }

            // Update scoreboard
            scoreboardManager.tick(tickServer);

            // NPC Partikel-Effekte
            com.chaosstream.util.ParticleEffectManager.getInstance().tick(tickServer);

            // Player-Level-System Tick (REGEN + Cleanup)
            PlayerStatsManager.getInstance().tick(tickServer);

            // Export stats for OBS
            statsManager.exportStatsToJson(tickServer);

            // Speed-Modus-Update alle 200 Ticks (10s): Effekte erneuern + Level prüfen
            if (tickServer.getTicks() % 200 == 0 && TickRateManager.getInstance().isEnabled()) {
                StreamStatsReader.StreamStats stats = StreamStatsReader.getInstance().readStats();
                if (stats != null) {
                    TickRateManager.getInstance().updateFromChatSpeed(stats.chatMessagesPerMinute, tickServer);
                } else {
                    TickRateManager.getInstance().applyEffects(tickServer);
                }
            }
        });

        // Register NPC Death-Tracking + Player XP/Death-Reset
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            // NPC-Tod
            if (entity instanceof com.chaosstream.npc.entity.CustomWorkerEntity worker) {
                WorkerNPC npc = npcManager.getWorkerByEntityUUID(worker.getUuid());
                if (npc != null) {
                    npcManager.onNPCDeath(worker.getUuid(), (ServerWorld) worker.getWorld());
                }
            }

            // Spieler-Tod → Level-Reset
            if (entity instanceof net.minecraft.server.network.ServerPlayerEntity deadPlayer) {
                PlayerStatsManager.getInstance().resetOnDeath(deadPlayer);
                NetworkHandler.sendPlayerStatsToClient(deadPlayer);
            }

            // Monster-Kill → XP für angreifenden Spieler
            if (entity instanceof HostileEntity && !(entity instanceof net.minecraft.server.network.ServerPlayerEntity)) {
                net.minecraft.entity.Entity attacker = damageSource.getAttacker();
                if (attacker instanceof net.minecraft.server.network.ServerPlayerEntity killer) {
                    int xp = PlayerStatsManager.calcXPFromMaxHealth(((LivingEntity) entity).getMaxHealth());
                    PlayerStatsManager.getInstance().awardXP(killer, xp);
                    NetworkHandler.sendPlayerStatsToClient(killer);
                }
            }
        });

        // TODO: NPC Defense-Stat (Damage-Reduktion)
        // Die modifyDefense() Methode existiert bereits in StatApplicationManager.java
        // Aber Fabric bietet kein passendes Event für Damage-Modifikation vor Anwendung
        // Mögliche Lösungen für die Zukunft:
        // 1. Custom Mixin für LivingEntity.damage()
        // 2. Armor-Attribute erhöhen basierend auf DEFENSE-Stat
        // 3. Regelmäßige passive Heilung als Damage-Mitigation
        // Für jetzt: DEFENSE-Stat wird gespeichert aber nicht angewendet

        LOGGER.info("Chaos Stream Mod initialized!");
    }

    public static ChaosManager getChaosManager() {
        return chaosManager;
    }

    public static VillageManager getVillageManager() {
        return villageManager;
    }

    public static SpawnHandler getSpawnHandler() {
        return spawnHandler;
    }

    public static WallBlueprintManager getWallBlueprintManager() {
        return wallBlueprintManager;
    }

    public static TowerManager getTowerManager() {
        return towerManager;
    }

    public static StatsManager getStatsManager() {
        return statsManager;
    }

    public static ScoreboardManager getScoreboardManager() {
        return scoreboardManager;
    }

    public static WaveManager getWaveManager() {
        return spawnHandler != null ? spawnHandler.getWaveManager() : null;
    }

    public static NPCManager getNPCManager() {
        return npcManager;
    }

    public static ResourceManager getResourceManager() {
        return resourceManager;
    }

    public static RevivalManager getRevivalManager() {
        return revivalManager;
    }

    public static WorkplaceManager getWorkplaceManager() {
        return workplaceManager;
    }

    /**
     * Gibt den MinecraftServer zurück (für globalen Zugriff).
     * Nur verfügbar nachdem der Server gestartet wurde.
     *
     * @return MinecraftServer oder null wenn nicht gestartet
     */
    public static MinecraftServer getServer() {
        return server;
    }
}
