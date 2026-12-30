package com.chaosstream;

import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.network.NetworkHandler;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.WorkplaceManager;
import com.chaosstream.player.PlayerStatsManager;
import com.chaosstream.revival.RevivalManager;
import com.chaosstream.util.DataFiles;
import com.chaosstream.util.TickProfiler;
import com.chaosstream.viewer.ViewerEventManager;
import com.chaosstream.viewer.SurpriseEventManager;
import com.chaosstream.viewer.TemporaryEntityManager;
import com.chaosstream.viewer.StreamEventRewards;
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

    @Override
    public void onInitialize() {
        LOGGER.info("Chaos Stream Mod initializing...");

        // WICHTIG: Entity-Registrierung VOR allen anderen Initialisierungen!
        com.chaosstream.npc.entity.ModEntities.initialize();

        // Initialize networking
        NetworkHandler.initServer();

        // MP8: Balancing laden, bevor Manager Zahlen lesen; beim Server-Start erneut inkl. ID-Prüfung
        BalanceConfig.reload();
        ServerLifecycleEvents.SERVER_STARTING.register(starting ->
            com.chaosstream.config.BalanceRegistry.validate(BalanceConfig.get())
                .forEach(warning -> LOGGER.warn("Balancing: {}", warning)));

        // Register tower placement handler
        new TowerPlacementHandler().register();

        // Register watchtower placement handler
        new WatchtowerPlacementHandler().register();

        // Register commands
        CommandRegistrationCallback.EVENT.register(CommandHandler::register);
        // MS1–MS7 Stream-Sicherheit: Pause-Puffer, Klemmwerte, Schutzschild, Not-Aus, Selbsttest, Backups
        com.chaosstream.safety.StreamSafety.init((command, data) -> getFileWatcher().replayCommand(command, data));

        // Register server lifecycle events
        // MP9: je Serverlauf ein frischer GameContext (nach dem Balancing-Listener oben)
        ServerLifecycleEvents.SERVER_STARTING.register(starting -> startContext());
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) ->
            StreamEventRewards.getInstance().onEntityLoad(entity, world)); // MZ7

        ServerLifecycleEvents.SERVER_STARTED.register(serverInstance -> {
            LOGGER.info("Server started - Starting file watcher...");
            server = serverInstance;  // Speichere Server-Referenz für globalen Zugriff

            // Initialisiere Glowing-Teams für Rüstungs-Effekte
            com.chaosstream.util.GlowingTeamManager.getInstance().initializeTeams(server);

            // Cleanup: Entferne verwaiste Worker-Entities
            ServerWorld overworld = server.getOverworld();
            if (overworld != null) {
                getNPCManager().cleanupOrphanedWorkers(overworld);
            }

            // Cleanup: Entferne alte Follower-Zuweisungen und BossBars
            com.chaosstream.npc.FollowerManager.getInstance().onServerStart(server);

            // Initialisiere Viewer-Event-System
            ViewerEventManager.getInstance().setServer(server);

            // Commands erst annehmen, wenn alles oben initialisiert ist
            getFileWatcher().start();
            // MP6: WebSocket-Bridge (Dateibrücke bleibt als Fallback aktiv)
            com.chaosstream.bridge.Bridge.start(new java.io.File("."), getFileWatcher()::dispatch);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(stoppingServer -> {
            LOGGER.info("Server stopping - Stopping file watcher...");
            com.chaosstream.bridge.Bridge.stopAccepting();
            getFileWatcher().stop();
            saveAll("Server-Stop");
            com.chaosstream.recap.RecapManager.getInstance().export(); // MO8
            DataFiles.flush(); // MP2: ausstehende Writes vor dem Despawn auf die Platte
            com.chaosstream.bridge.Bridge.stop();

            // CLEANUP: Entferne alle Entities und BossBars für sauberen Neustart
            getNPCManager().despawnAllWorkers(stoppingServer);
            com.chaosstream.npc.FollowerManager.getInstance().removeAllBossBars(stoppingServer);

            // Server-Referenz zurücksetzen
            server = null;
        });

        // MP2: Saves aus dem Despawn-Cleanup ebenfalls abschließen (Welt-Neustart im Singleplayer)
        ServerLifecycleEvents.SERVER_STOPPED.register(stoppedServer -> {
            DataFiles.flush();
            GameContext.reset();
        });

        // Player-Join: Attribute wiederherstellen + Stats an Client senden
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, joinServer) -> {
            net.minecraft.server.network.ServerPlayerEntity joinPlayer = handler.player;
            // Verzögert ausführen (Spieler muss vollständig geladen sein)
            joinServer.execute(() -> {
                PlayerStatsManager.getInstance().onPlayerJoin(joinPlayer);
                NetworkHandler.sendPlayerStatsToClient(joinPlayer);

                // Base-Upgrade: Buffs wiederherstellen + aktuellen Status senden
                getBaseUpgradeManager().applyGeneralBuffsToEntity(joinPlayer);
                NetworkHandler.sendBaseUpgradeDataToAllClients(joinServer);
            });
        });

        // Register player disconnect event (Follower-System & Full Cleanup)
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, disconnectServer) -> {
            LOGGER.info("Player disconnected: {} - Performing Full Cleanup...", handler.player.getName().getString());
            
            // 1. Speichere aktuellen Stand (Safety)
            getNPCManager().saveNPCs();
            
            // 2. Entferne Follower-Zuweisungen (Legacy cleanup)
            com.chaosstream.npc.FollowerManager.getInstance().onPlayerDisconnect(handler.player.getUuid());
            
            // 3. Entferne ALLE BossBars (UI Cleanup)
            com.chaosstream.npc.FollowerManager.getInstance().removeAllBossBars(disconnectServer);
            
            // 4. Despawn ALL Workers (Clean Slate für nächsten Stream/Session)
            getNPCManager().despawnAllWorkers(disconnectServer);
        });

        // MP1: Vanilla-Weltticks messen (enthält Entity-Ticks inkl. NPC-KI, Mobs, Chunks)
        final java.util.Map<ServerWorld, Long> worldTickStart = new java.util.IdentityHashMap<>();
        ServerTickEvents.START_WORLD_TICK.register(world -> worldTickStart.put(world, System.nanoTime()));
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            Long start = worldTickStart.remove(world);
            if (start != null) {
                TickProfiler.record("Welt: " + world.getRegistryKey().getValue().getPath(), System.nanoTime() - start);
            }
        });
        ServerTickEvents.START_SERVER_TICK.register(tickServer -> TickProfiler.beginTick(tickServer.getTicks()));

        // Register tick events for monster spawning, tower attacks, scoreboard, and stats
        // MP1: jeder Bereich läuft über TickProfiler.run → /chaos perf zeigt ms pro Bereich
        ServerTickEvents.END_SERVER_TICK.register(tickServer -> {
            final int ticks = tickServer.getTicks();
            TickProfiler.run("Autosave", () -> autosaveTick(tickServer)); // MB2: zentraler Autosave
            TickProfiler.run("Wellen/Spawns", () -> getSpawnHandler().onServerTick(tickServer, getChaosManager()));
            TickProfiler.run("Gegner-KI", () -> com.chaosstream.enemy.WaveTactics.tick(tickServer)); // Rollen/Sammeln/Anti-Stuck

            // Türme nur in der Dorf-Welt (Overworld): je Welt getickt liefen die Cooldowns mehrfach ab.
            // Türöffner weiterhin in allen Welten.
            TickProfiler.run("Türme + Türen", () -> {
                getTowerAttackLogic().tick(tickServer.getOverworld());
                tickServer.getWorlds().forEach(PlayerDoorHandler::onServerTick); // Auto-open iron doors for players
            });

            // Economy-System Ticks
            TickProfiler.run("Saison", () -> com.chaosstream.season.SeasonManager.getInstance().tick(tickServer)); // MG8, vor dem Chaos-Check
            TickProfiler.run("Tag/Nacht", () -> getDayNightManager().tick(tickServer));           // Tag/Nacht-Wechsel
            TickProfiler.run("Nacht-Regie", () -> NightDirector.getInstance().tick(tickServer)); // MG1/2/3/6/7
            TickProfiler.run("Economy", () -> getResourceManager().tick(tickServer));           // Produktions-Ketten
            TickProfiler.run("Revival", () -> getRevivalManager().tick(tickServer));            // Revival-System

            // Viewer-Event-System Tick (verzögerte Events)
            TickProfiler.run("Viewer-Events", () -> {
                SurpriseEventManager.getInstance().tick(tickServer);
                TemporaryEntityManager.getInstance().tick(tickServer);
                StreamEventRewards.getInstance().tick(tickServer); // MZ7
                BoostManager.getInstance().tick(tickServer);
                com.chaosstream.util.CameraMoment.tick(tickServer);
            });

            // Follower-System Ticks
            // HINWEIS: tickFollowerMovement entfernt - FollowPlayerGoal ist die einzige Steuerung
            TickProfiler.run("Follower", () -> {
                com.chaosstream.npc.FollowerManager followerManager = com.chaosstream.npc.FollowerManager.getInstance();
                followerManager.tickResourceGeneration(tickServer);

                // BossBar-Update + Follower-HUD-Update jede Sekunde (Performance)
                if (ticks % 20 == 0) {
                    followerManager.updateBossBars(tickServer);
                    // HP-Daten für alle Spieler mit Followern aktualisieren
                    for (net.minecraft.server.network.ServerPlayerEntity p : tickServer.getPlayerManager().getPlayerList()) {
                        NPCManager.getInstance().sendFollowerHUD(p);
                    }
                }
            });

            // Nametag DataTracker Sync (2x pro Sekunde für flüssige HP/Activity Updates)
            if (ticks % 10 == 0) {
                TickProfiler.run("NPC-Sync", () -> com.chaosstream.npc.NPCManager.getInstance().tickSyncedData());
            }

            // KI-Watchdog: eingefrorene NPCs erkennen + zurücksetzen (alle 5 s)
            if (ticks % 100 == 50) {
                TickProfiler.run("NPC-KI-Watchdog", () -> NPCManager.getInstance().tickAiWatchdog(tickServer));
            }

            // Periodischer NPC-Save (alle 30s, nur wenn Änderungen vorliegen)
            // Ersetzt den Voll-Save bei jedem XP-Gewinn (Performance-Hotspot)
            if (ticks % 600 == 0) {
                TickProfiler.run("NPC-Save", () -> NPCManager.getInstance().saveIfDirty());
            }

            // Update scoreboard
            if (ticks % 20 == 0) {
                TickProfiler.run("Upgrade-Karten", () -> com.chaosstream.cards.UpgradeCardManager.getInstance().tick(tickServer)); // MG9
                TickProfiler.run("Wetten", () -> com.chaosstream.bet.NightBets.getInstance().tick(tickServer)); // MZ11
                TickProfiler.run("Tagesauftrag", () -> com.chaosstream.quest.DailyQuestManager.getInstance().tick(tickServer)); // MG12
            }

            if (ticks % 10 == 0) {
                TickProfiler.run("Fallen", () -> com.chaosstream.trap.TrapManager.getInstance().tick(tickServer)); // MG11
            }

            TickProfiler.run("Scoreboard", () -> getScoreboardManager().tick(tickServer));

            // NPC Partikel-Effekte
            TickProfiler.run("Partikel", () -> com.chaosstream.util.ParticleEffectManager.getInstance().tick(tickServer));

            // Player-Level-System Tick (REGEN + Cleanup)
            TickProfiler.run("Spieler-Stats", () -> PlayerStatsManager.getInstance().tick(tickServer));

            // Base-Upgrade-System Tick (Mauer-Regen + Pending-Cleanup)
            TickProfiler.run("Base-Upgrades", () -> getBaseUpgradeManager().tick(tickServer));

            // Grabsteine nachholen, sobald ein Village-Core existiert (alle 10s)
            if (ticks % 200 == 0) {
                TickProfiler.run("Grabsteine", () -> getGravestoneManager().flushPendingIfAny(tickServer));
            }

            // Expeditions-System: fällige Expeditionen auflösen (alle 1s, timestamp-basiert)
            if (ticks % 20 == 0) {
                TickProfiler.run("Expeditionen", () ->
                    com.chaosstream.npc.expedition.ExpeditionManager.getInstance().tick(tickServer));
            }

            // Export viewer-npcs.json für !stats / !mynpc (alle 5s, nur bei Änderungen)
            if (ticks % 100 == 0) {
                TickProfiler.run("Export viewer-npcs", () ->
                    com.chaosstream.npc.ViewerNpcExporter.export(NPCManager.getInstance()));
            }

            // Export stats for OBS
            TickProfiler.run("Export Stats (OBS)", () -> getStatsManager().exportStatsToJson(tickServer));

            // MO1: einheitlicher Overlay-Export (overlay-state.json, 1x/s) + MO2 Ticker-Actionbar
            TickProfiler.run("Overlay", () -> {
                if (ticks % 20 == 0) {
                    com.chaosstream.overlay.OverlayStateExporter.export(tickServer);
                }
                com.chaosstream.overlay.EventTicker.tick(tickServer);
            });

            // Speed-Modus-Update alle 200 Ticks (10s): Effekte erneuern + Level prüfen
            if (ticks % 200 == 0 && TickRateManager.getInstance().isEnabled()
                    && !ChaosSettingsManager.getInstance().isPaused()) {
                TickProfiler.run("Speed-Modus", () -> {
                    StreamStatsReader.StreamStats stats = StreamStatsReader.getInstance().readStats();
                    // MS6: veraltete chaos-input.json nicht weiter anwenden (Watchdog setzt auf Normal)
                    if (stats != null && !com.chaosstream.safety.VisualizerWatchdog.isOffline()) {
                        TickRateManager.getInstance().updateFromChatSpeed(stats.chatMessagesPerMinute, tickServer);
                    } else {
                        TickRateManager.getInstance().applyEffects(tickServer);
                    }
                });
            }
        });

        // Register NPC Death-Tracking + Player XP/Death-Reset
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            com.chaosstream.raid.RaidManager.getInstance().onDeath(entity, damageSource); // MZ9, vor dem NPC-Tod

            // NPC-Tod
            if (entity instanceof com.chaosstream.npc.entity.CustomWorkerEntity worker) {
                WorkerNPC npc = getNPCManager().getWorkerByEntityUUID(worker.getUuid());
                if (npc != null) {
                    getNPCManager().onNPCDeath(worker.getUuid(), (ServerWorld) worker.getWorld());
                }
            }

            // NPC erledigt den Boss → Kamera-Moment
            if (com.chaosstream.boss.BossFightManager.getInstance().isActiveBoss(entity.getUuid())
                && damageSource.getAttacker() instanceof com.chaosstream.npc.entity.CustomWorkerEntity slayer) {
                WorkerNPC npc = getNPCManager().getWorkerByEntityUUID(slayer.getUuid());
                if (npc != null) {
                    com.chaosstream.util.CameraMoment.bossKill(slayer, npc.getViewerName(), entity.getName().getString());
                }
            }

            // Spieler-Tod → Level-Reset
            if (entity instanceof net.minecraft.server.network.ServerPlayerEntity deadPlayer) {
                PlayerStatsManager.getInstance().resetOnDeath(deadPlayer);
                NetworkHandler.sendPlayerStatsToClient(deadPlayer);
            }

            if (entity instanceof net.minecraft.entity.mob.Monster) {
                NightLogSummary.countKill();
                com.chaosstream.quest.DailyQuestManager.getInstance().onMonsterKill(); // MG12
            }
            // Monster-Kill → XP für angreifenden Spieler
            if (entity instanceof HostileEntity && !(entity instanceof net.minecraft.server.network.ServerPlayerEntity)) {
                net.minecraft.entity.Entity attacker = damageSource.getAttacker();
                if (attacker instanceof net.minecraft.server.network.ServerPlayerEntity killer) {
                    int xp = PlayerStatsManager.calcXPFromMaxHealth(((LivingEntity) entity).getMaxHealth());
                    PlayerStatsManager.getInstance().awardXP(killer, xp);
                    NetworkHandler.sendPlayerStatsToClient(killer);
                }

                // Elite-Affix-Hook: EXPLOSIVE-Mobs explodieren beim Tod
                MobAffixManager.onMobDeath((LivingEntity) entity);

                // Kommandant-Tod: dramatischer Stream-Moment (Partikel + Sound)
                if (entity instanceof net.minecraft.entity.mob.MobEntity mob
                    && mob.getCommandTags().contains("chaos_commander")
                    && entity.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(net.minecraft.particle.ParticleTypes.ANGRY_VILLAGER,
                        entity.getX(), entity.getY() + 1.0, entity.getZ(), 20, 0.5, 0.5, 0.5, 0.1);
                    serverWorld.playSound(null, entity.getBlockPos(),
                        net.minecraft.sound.SoundEvents.ENTITY_EVOKER_CAST_SPELL,
                        net.minecraft.sound.SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 0.7f);
                }
            }
        });

        // HINWEIS: NPC Defense-Stat wird via GENERIC_ARMOR Attribut angewendet
        // (siehe StatApplicationManager.applyAttributeModifiers - 1 Armor-Punkt pro DEF-Punkt)

        LOGGER.info("Chaos Stream Mod initialized!");
    }

    // ===== MB2: Autosave =====
    private static final int AUTOSAVE_INTERVAL_TICKS = 20 * 60; // alle 60 s
    private static int autosaveCounter = 0;
    private static String lastWavePhase = "INACTIVE";
    private static long lastDay = -1;

    /**
     * Speichert alle Spielstände (läuft auf dem Server-Thread).
     * Schreibt atomar (DataFiles), ein Absturz verliert höchstens die letzten 60 s.
     *
     * @param reason Anlass fürs Log
     */
    public static void saveAll(String reason) {
        long start = System.currentTimeMillis();
        try {
            getChaosManager().save();
            getVillageManager().save();
            getTowerManager().save();
            getWatchtowerManager().save();
            getWallBlueprintManager().save();
            getGravestoneManager().save();
            getBaseUpgradeManager().save();
            com.chaosstream.season.SeasonManager.getInstance().save();
            com.chaosstream.cards.UpgradeCardManager.getInstance().save();
            com.chaosstream.quest.DailyQuestManager.getInstance().save();
            com.chaosstream.trap.TrapManager.getInstance().save();
            com.chaosstream.raid.RaidManager.getInstance().save();
            com.chaosstream.bet.NightBets.getInstance().save();
            com.chaosstream.recap.RecapManager.getInstance().save();

            // Economy-/NPC-Daten
            getNPCManager().saveNPCs();
            getResourceManager().saveResources();
            getRevivalManager().saveQueue();
            getWorkplaceManager().saveWorkplaces();
            ClassChangeManager.getInstance().saveCooldowns();
            PlayerStatsManager.getInstance().saveStats();
            com.chaosstream.npc.expedition.ExpeditionManager.getInstance().saveExpeditions();
        } catch (Exception e) {
            // Autosave darf den Server nie crashen
            LOGGER.error("Speichern ({}) fehlgeschlagen: {}", reason, e.getMessage(), e);
        }
        LOGGER.debug("Gespeichert ({}) in {} ms", reason, System.currentTimeMillis() - start);
    }

    /**
     * Autosave alle 60 s sowie nach jeder Welle (Phasenwechsel) und jedem Tageswechsel.
     */
    private static void autosaveTick(MinecraftServer tickServer) {
        String reason = null;

        if (++autosaveCounter >= AUTOSAVE_INTERVAL_TICKS) {
            reason = "Intervall";
        }

        WaveManager waveManager = getWaveManager();
        if (waveManager != null) {
            String phase = waveManager.getCurrentPhase();
            if (!phase.equals(lastWavePhase)) {
                // Welle vorbei → Cooldown/Finished/Inactive
                if (phase.startsWith("COOLDOWN") || phase.equals("FINISHED") || phase.equals("INACTIVE")) {
                    reason = "Wellen-Ende";
                }
                lastWavePhase = phase;
            }
        }

        ServerWorld overworld = tickServer.getOverworld();
        if (overworld != null) {
            long day = overworld.getTimeOfDay() / 24000L;
            if (lastDay >= 0 && day != lastDay) {
                reason = "Tageswechsel";
            }
            lastDay = day;
        }

        if (reason != null) {
            autosaveCounter = 0;
            saveAll(reason);
        }
    }

    /**
     * MP9: verwirft den alten GameContext und lädt alle Manager in fester Reihenfolge
     * (Abhängigkeiten zuerst). Läuft in SERVER_STARTING, also noch ohne Welten.
     */
    private static void startContext() {
        GameContext.reset();
        resetStaticState();

        getChaosManager();
        getVillageManager();
        // MG9: Karten-Effekte vor allem, was die Kern-HP kappen könnte
        com.chaosstream.cards.UpgradeCardManager.getInstance();
        // MG8: Core-HP-Bonus ebenfalls vor dem Base-Upgrade-Sync, der die HP kappt
        com.chaosstream.season.SeasonManager.getInstance().onServerStart();
        getSpawnHandler();
        getFileWatcher();
        getTowerAttackLogic();
        getWatchtowerManager();
        getStatsManager();
        getScoreboardManager();
        getWallBlueprintManager();
        getGravestoneManager();
        com.chaosstream.bet.NightBets.getInstance(); // MZ11

        // Player-Level-System + Base-Upgrade-System
        PlayerStatsManager.getInstance().init();
        getBaseUpgradeManager().syncVillageManagerBonus();

        // Economy-Systeme
        getNPCManager();
        getResourceManager();
        getRevivalManager();
        getWorkplaceManager();
        getDayNightManager();
        ClassChangeManager.getInstance();

        TickRateManager.getInstance().setEnabled(ChaosSettingsManager.getInstance().isSpeedModeEnabled());
    }

    /** Statische Zustände außerhalb des GameContext; neue hier eintragen. */
    private static void resetStaticState() {
        autosaveCounter = 0;
        lastWavePhase = "INACTIVE";
        lastDay = -1;
        com.chaosstream.cards.CardEffects.reset();
        NightLogSummary.reset();
        PlayerDoorHandler.reset();
        com.chaosstream.combat.AlchemistBuffSystem.reset();
        com.chaosstream.enemy.WaveTactics.reset();
        com.chaosstream.npc.HostileCache.reset();
        com.chaosstream.npc.ViewerLoyalty.reset();
        com.chaosstream.npc.ViewerNpcExporter.reset();
        com.chaosstream.npc.goals.CombatGoals.reset();
        com.chaosstream.overlay.EventTicker.reset();
        com.chaosstream.overlay.NightSummary.reset();
        com.chaosstream.overlay.OverlayStateExporter.reset();
        com.chaosstream.safety.PauseController.reset();
        com.chaosstream.safety.StreamSafety.reset();
        com.chaosstream.util.CameraMoment.reset();
    }

    public static ChaosManager getChaosManager() {
        return GameContext.get(ChaosManager.class, ChaosManager::new);
    }

    public static VillageManager getVillageManager() {
        return GameContext.get(VillageManager.class, VillageManager::new);
    }

    public static SpawnHandler getSpawnHandler() {
        return GameContext.get(SpawnHandler.class, SpawnHandler::new);
    }

    public static TowerManager getTowerManager() {
        return GameContext.get(TowerManager.class, TowerManager::new);
    }

    public static WatchtowerManager getWatchtowerManager() {
        return GameContext.get(WatchtowerManager.class, WatchtowerManager::new);
    }

    public static ScoreboardManager getScoreboardManager() {
        return GameContext.get(ScoreboardManager.class, ScoreboardManager::new);
    }

    public static DayNightManager getDayNightManager() {
        return GameContext.get(DayNightManager.class, DayNightManager::new);
    }

    public static TowerAttackLogic getTowerAttackLogic() {
        return GameContext.get(TowerAttackLogic.class, () -> new TowerAttackLogic(getTowerManager()));
    }

    public static FileWatcher getFileWatcher() {
        return GameContext.get(FileWatcher.class, FileWatcher::new);
    }

    public static WallBlueprintManager getWallBlueprintManager() {
        return WallBlueprintManager.getInstance();
    }

    public static GravestoneManager getGravestoneManager() {
        return GravestoneManager.getInstance();
    }

    public static BaseUpgradeManager getBaseUpgradeManager() {
        return BaseUpgradeManager.getInstance();
    }

    public static StatsManager getStatsManager() {
        return StatsManager.getInstance();
    }

    public static NPCManager getNPCManager() {
        return NPCManager.getInstance();
    }

    public static ResourceManager getResourceManager() {
        return ResourceManager.getInstance();
    }

    public static RevivalManager getRevivalManager() {
        return RevivalManager.getInstance();
    }

    public static WorkplaceManager getWorkplaceManager() {
        return WorkplaceManager.getInstance();
    }

    public static WaveManager getWaveManager() {
        return getSpawnHandler().getWaveManager();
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
