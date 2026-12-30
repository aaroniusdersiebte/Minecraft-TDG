package com.chaosstream;

import com.chaosstream.boss.BossFightManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.config.BalanceRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.CommandBossBar;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.*;

public class WaveManager {
    private static final Random RANDOM = new Random();

    // MP8: Wellen-Zahlen aus chaos-balance.json, für die Dauer einer Nacht festgehalten
    // (/chaos reload während der Wellen wirkt erst ab der nächsten Nacht)
    private BalanceConfig balance = BalanceConfig.get();

    // Sicherheitsnetz-Timeout für die gesamte Wave-5-Boss-Phase (Auswahl-Animation + Kampf).
    // BossFightManager hat einen eigenen, kürzeren internen Kampf-Timeout - dies ist nur die
    // äußere Absicherung falls die Boss-Auswahl/der Kampf nie sauber terminiert.
    private static final long WAVE5_TIMEOUT_TICKS = 12000; // 10 Minuten

    // Wave phases
    private enum WavePhase {
        INACTIVE,
        WARNING,      // Visual markers appear
        WAVE_1,       // Weak mobs
        COOLDOWN_1,
        WAVE_2,       // Medium mobs
        COOLDOWN_2,
        WAVE_3,       // Strong mobs
        COOLDOWN_3,
        WAVE_4,       // Elite mobs (high chaos only)
        COOLDOWN_4,
        WAVE_5,       // Boss wave (very high chaos only)
        FINISHED
    }

    // Current wave state
    private WavePhase currentPhase = WavePhase.INACTIVE;
    private long phaseStartTick = 0;
    private List<SpawnLocation> spawnLocations = new ArrayList<>();
    private Map<UUID, CommandBossBar> playerBossBars = new HashMap<>();
    private CommandBossBar coreHPBossBar = null;
    private int coreCheckTimer = 0;

    // Reinforcement system (nerfed: 90s interval, 1-2 mobs)
    private long lastReinforcementTick = 0;

    // Letzter bekannter World-Tick (für tick-basierte Cooldown-Anzeige in getCooldownSeconds)
    private long lastWorldTick = 0;

    // Creeper limit
    private int creepersSpawnedTonight = 0;

    // Wave-Mob-Tracking: ermöglicht Cleanup bei Reset/Tagesanbruch + globales Mob-Cap
    // (vorher blieben Wave-Mobs nach resetWaves() unbegrenzt in der Welt)
    private final Set<UUID> trackedWaveMobs = new HashSet<>();

    public void onServerTick(MinecraftServer server, ChaosManager chaosManager) {
        // MG4: Game-Over-Show + Peak-Chaos-Tracking (vor Pause/Waves-Check, damit die Show durchläuft)
        GameOverManager.getInstance().tick(server);

        // Waves deaktiviert: aktive Welle zurücksetzen und abbrechen
        if (!ChaosSettingsManager.getInstance().isWavesEnabled()) {
            if (currentPhase != WavePhase.INACTIVE) {
                resetWaves(server);
            }
            return;
        }

        // Pause: Welle einfrieren (kein Reset, keine Tick-Fortschritte)
        if (ChaosSettingsManager.getInstance().isPaused()) {
            return;
        }

        for (ServerWorld world : server.getWorlds()) {
            if (world.getRegistryKey() != ServerWorld.OVERWORLD) continue;

            long timeOfDay = world.getTimeOfDay() % 24000;
            boolean isNight = timeOfDay >= 13000 && timeOfDay <= 23000;
            lastWorldTick = world.getTime();

            List<ServerPlayerEntity> players = world.getPlayers();
            if (players.isEmpty()) continue;

            // Update core HP boss bar
            updateCoreHPBossBar(server, players);

            // Check for mobs attacking the core (every 20 ticks = 1 second)
            coreCheckTimer++;
            if (coreCheckTimer >= 20) {
                coreCheckTimer = 0;
                checkCoreAttacks(world, players);
                checkWatchtowerAttacks(world, players);
            }

            if (isNight) {
                processNightWaves(world, players, chaosManager, timeOfDay);
                if (world.getTime() % 20 == 0 && isActiveWavePhase()) spawnRaiders(world, chaosManager); // MZ9
            } else {
                // Reset during day
                if (currentPhase != WavePhase.INACTIVE) {
                    resetWaves(server);
                }
            }
        }
    }

    private void processNightWaves(ServerWorld world, List<ServerPlayerEntity> players,
                                   ChaosManager chaosManager, long timeOfDay) {
        int chaosLevel = chaosManager.getChaosLevel();
        // Allow waves to start even at chaos 0 (minimum difficulty)
        if (chaosLevel < 0) chaosLevel = 0;

        // MG8: Schwierigkeitsstufe + Finale (Elite- und Boss-Welle garantiert)
        chaosLevel += com.chaosstream.season.SeasonManager.getInstance().chaosBonus();
        boolean finale = com.chaosstream.season.SeasonManager.getInstance().isFinaleNight();

        long currentTick = world.getTime();

        // WICHTIG: Warte auf Chaos-Check-Abschluss bevor Waves starten!
        if (ChaosCheckManager.getInstance().isCheckInProgress()) {
            // Check läuft noch - warte ab
            return;
        }

        // Initialize spawn locations at night start (larger window: 13000-13500 = 25 seconds)
        if (timeOfDay >= 13000 && timeOfDay < 13500 && currentPhase == WavePhase.INACTIVE) {
            startWaveNight(world, players);
            currentPhase = WavePhase.WARNING;
            phaseStartTick = currentTick;
            return;
        }

        // Process wave phases
        long ticksSincePhaseStart = currentTick - phaseStartTick;

        switch (currentPhase) {
            case WARNING:
                updateWarningPhase(world, players, ticksSincePhaseStart);
                if (ticksSincePhaseStart >= warningTicks()) {
                    startWave(world, players, 1, chaosLevel);
                    currentPhase = WavePhase.WAVE_1;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_1:
                if (ticksSincePhaseStart >= 100) { // 5 seconds spawn duration
                    currentPhase = WavePhase.COOLDOWN_1;
                    phaseStartTick = currentTick;
                }
                break;

            case COOLDOWN_1:
                updateBossBar(players, "Next wave in...", ticksSincePhaseStart, cooldownTicks());
                if (ticksSincePhaseStart >= cooldownTicks()) {
                    startWave(world, players, 2, chaosLevel);
                    currentPhase = WavePhase.WAVE_2;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_2:
                if (ticksSincePhaseStart >= 100) {
                    currentPhase = WavePhase.COOLDOWN_2;
                    phaseStartTick = currentTick;
                }
                break;

            case COOLDOWN_2:
                updateBossBar(players, "Next wave in...", ticksSincePhaseStart, cooldownTicks());
                if (ticksSincePhaseStart >= cooldownTicks()) {
                    startWave(world, players, 3, chaosLevel);
                    currentPhase = WavePhase.WAVE_3;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_3:
                if (ticksSincePhaseStart >= 100) {
                    if (finale || chaosLevel >= balance.getInt("waves.elite_wave_chaos")) {
                        currentPhase = WavePhase.COOLDOWN_3;
                    } else {
                        currentPhase = WavePhase.FINISHED;
                        clearBossBars();
                        // Wave-Sequence beendet
                        // HINWEIS: XP-System existiert im neuen Economy-System nicht mehr
                    }
                    phaseStartTick = currentTick;
                }
                break;

            case COOLDOWN_3:
                updateBossBar(players, "Elite wave incoming...", ticksSincePhaseStart, cooldownTicks());
                if (ticksSincePhaseStart >= cooldownTicks()) {
                    startWave(world, players, 4, chaosLevel);
                    currentPhase = WavePhase.WAVE_4;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_4:
                if (ticksSincePhaseStart >= 100) {
                    if (finale || chaosLevel >= balance.getInt("waves.boss_wave_chaos")) {
                        currentPhase = WavePhase.COOLDOWN_4;
                    } else {
                        currentPhase = WavePhase.FINISHED;
                        clearBossBars();
                        // Wave-Sequence beendet
                        // HINWEIS: XP-System existiert im neuen Economy-System nicht mehr
                    }
                    phaseStartTick = currentTick;
                }
                break;

            case COOLDOWN_4:
                updateBossBar(players, "BOSS WAVE INCOMING!", ticksSincePhaseStart, cooldownTicks());
                if (ticksSincePhaseStart >= cooldownTicks()) {
                    startWave(world, players, 5, chaosLevel);
                    currentPhase = WavePhase.WAVE_5;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_5:
                // Boss-Auswahl (Glücksrad) + Kampf laufen komplett in BossFightManager
                BossFightManager.getInstance().tick(world.getServer());
                // Wave 5 endet wenn der Kampf abgeschlossen ist (oder nach Sicherheitsnetz-Timeout)
                if (BossFightManager.getInstance().isFightOver() || ticksSincePhaseStart >= WAVE5_TIMEOUT_TICKS) {
                    BossFightManager.getInstance().forceEndFight(world);
                    currentPhase = WavePhase.FINISHED;
                    clearBossBars();
                    phaseStartTick = currentTick;
                }
                break;
        }

        // Update spawn location effects
        if (currentPhase != WavePhase.INACTIVE && currentPhase != WavePhase.FINISHED) {
            updateSpawnLocationEffects(world);
        }

        // Check for reinforcements during active phases
        checkReinforcements(world, chaosLevel, currentTick);
    }

    private void startWaveNight(ServerWorld world, List<ServerPlayerEntity> players) {
        balance = BalanceConfig.get();
        spawnLocations.clear();
        creepersSpawnedTonight = 0;
        lastReinforcementTick = world.getTime();

        // Check if village core is set
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            // No village core - warn admins but don't spawn
            for (ServerPlayerEntity player : players) {
                if (player.hasPermissionLevel(2)) { // Op level
                    player.sendMessage(Text.literal("§c§l[TD] No village core set! Use '/chaos setvillage' to set spawn target."), false);
                }
            }
            return;
        }

        // Check if game is over
        if (villageManager.isGameOver()) {
            for (ServerPlayerEntity player : players) {
                player.sendMessage(Text.literal("§c§l[TD] Dorfkern zerstört! Nutze '/chaos newvillage' für eine neue Runde."), false);
            }
            return;
        }

        BlockPos villageCorePos = villageManager.getVillageCorePos();

        // Wave-Direktor: schwächsten Verteidigungs-Sektor ermitteln und Spawns dorthin biasen
        WaveDirector.WeakestSector weakest = WaveDirector.findWeakestSector(villageCorePos);

        // Create spawn locations around village core (not per player)
        // 2 von 3 Locations werden auf den schwächsten Sektor gebiast, 1 bleibt frei verteilt (Varianz)
        int locationCount = balance.getInt("waves.spawn_locations");
        for (int i = 0; i < locationCount; i++) {
            // Bei nur einer Spawnstelle geht diese auf den schwächsten Sektor
            BlockPos spawnPos = (i == 0 || i < locationCount - 1)
                ? findRandomSpawnLocation(world, villageCorePos, weakest.angleMinRad(), weakest.angleMaxRad())
                : findRandomSpawnLocation(world, villageCorePos);
            // Use first player's UUID as owner (tower defense is cooperative)
            SpawnLocation location = new SpawnLocation(spawnPos, players.get(0).getUuid());
            spawnLocations.add(location);

            // Create initial visual marker
            createSpawnMarker(world, spawnPos, true);
        }

        // Notify all players
        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal("§c§l⚠ MONSTER WAVE APPROACHING! ⚠"), false);
            player.sendMessage(Text.literal("§e§lDefend the village core at " + villageCorePos.toShortString() + "!"), false);
            player.sendMessage(Text.literal("§e" + locationCount + " spawn points marked around the village!"), false);
            player.sendMessage(Text.literal("§c§l⚡ Hauptangriff aus " + weakest.directionName() + "! §7(schwächste Verteidigung)"), false);
        }

        // Play warning sound
        SoundEffects.playWarningSound(world, players);
    }

    private void updateWarningPhase(ServerWorld world, List<ServerPlayerEntity> players, long ticks) {
        // Update boss bar
        updateBossBar(players, "§c⚠ Wave 1 approaching...", ticks, warningTicks());
    }

    private void startWave(ServerWorld world, List<ServerPlayerEntity> players, int waveNumber, int chaosLevel) {
        String waveName = getWaveName(waveNumber);
        String waveColor = getWaveColor(waveNumber);

        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal(waveColor + "§l⚔ " + waveName + " WAVE SPAWNING! ⚔"), false);
        }

        com.chaosstream.overlay.EventTicker.add("wave", "🌊",
            waveNumber == 5 ? "Welle 5/5 - Boss-Welle!" : "Welle " + waveNumber + "/5 rollt an");

        // Wave 5: Boss-Glücksrad + Einzel-Boss-Kampf statt Mob-Schwarm
        if (waveNumber == 5) {
            spawnBossWave(world, players, chaosLevel);
            return;
        }

        // Calculate tier based on chaos level and wave number
        int mobTier = calculateMobTier(waveNumber, chaosLevel);

        // Spawn mobs at each location
        int mobsPerLocation = withCardMobs(WaveScalingCalculator.getMobCount(balance, waveNumber, chaosLevel));
        EntityType<?>[] mobTypes = getMobTypesNoCreeper(waveNumber);

        for (SpawnLocation loc : spawnLocations) {
            spawnWaveMobs(world, loc.pos, mobTypes, mobsPerLocation, mobTier);

            // Dramatic spawn effects
            createSpawnEffect(world, loc.pos, players);

            // Play wave spawn sound at each location
            SoundEffects.playWaveSpawnSound(world, loc.pos, waveNumber);
        }

        // Neue Gegner-Rollen (ab bestimmten Wellen): Kommandant + Belagerungs-Brute
        maybeSpawnSpecialRoles(world, waveNumber, mobTier);
    }

    /**
     * Ergänzt die normale Wave gelegentlich um einen Kommandanten (ab Wave 3) oder
     * eine Belagerungs-Brute (ab Wave 4) - jeweils an einer zufälligen Spawn-Location,
     * respektiert das globale Wave-Mob-Cap.
     */
    private void maybeSpawnSpecialRoles(ServerWorld world, int waveNumber, int mobTier) {
        if (spawnLocations.isEmpty()) return;
        if (countLivingWaveMobs(world) >= balance.getInt("waves.max_wave_mobs")) return;

        // Wave-Direktor: Zusammensetzung an aktuelle Verteidigungslage anpassen
        // (beschädigte Wand → mehr Brutes, viele Verteidiger → mehr Kommandanten)
        WaveDirector.CompositionBias bias = WaveDirector.assessComposition(world);

        if (waveNumber >= 3 && RANDOM.nextFloat() < balance.getDouble("waves.special_roles.commander_chance") * bias.commanderMultiplier()) {
            BlockPos pos = spawnLocations.get(RANDOM.nextInt(spawnLocations.size())).pos;
            MobEntity commander = SpawnUtils.spawnCommander(world, pos, mobTier);
            com.chaosstream.cards.CardMobModifiers.apply(commander); // MG9
            if (commander != null) {
                trackedWaveMobs.add(commander.getUuid());
                com.chaosstream.enemy.WaveTactics.registerSpecial(commander, mobTier);
            }
        }

        if (waveNumber >= 4 && RANDOM.nextFloat() < balance.getDouble("waves.special_roles.brute_chance") * bias.bruteMultiplier()) {
            BlockPos pos = spawnLocations.get(RANDOM.nextInt(spawnLocations.size())).pos;
            MobEntity brute = SpawnUtils.spawnBrute(world, pos, mobTier);
            com.chaosstream.cards.CardMobModifiers.apply(brute); // MG9
            if (brute != null) {
                trackedWaveMobs.add(brute.getUuid());
                com.chaosstream.enemy.WaveTactics.registerSpecial(brute, mobTier);
            }
        }

        if (waveNumber >= 3 && RANDOM.nextFloat() < balance.getDouble("waves.special_roles.rammbock_chance") * bias.rammbockMultiplier()) {
            BlockPos pos = spawnLocations.get(RANDOM.nextInt(spawnLocations.size())).pos;
            MobEntity rammbock = SpawnUtils.spawnRammbock(world, pos, mobTier);
            com.chaosstream.cards.CardMobModifiers.apply(rammbock); // MG9
            if (rammbock != null) {
                trackedWaveMobs.add(rammbock.getUuid());
                com.chaosstream.enemy.WaveTactics.registerSpecial(rammbock, mobTier);
            }
        }
    }

    /**
     * Startet die Boss-Glücksrad-Auswahl für Wave 5: genau EIN einzigartiger Boss an einem
     * zentralen Spawn-Punkt (statt vormals bis zu 3x dem gleichen CHAOS WARDEN).
     * Der eigentliche Spawn erfolgt verzögert in BossFightManager, nach der Client-Animation.
     */
    private void spawnBossWave(ServerWorld world, List<ServerPlayerEntity> players, int chaosLevel) {
        if (spawnLocations.isEmpty()) return;

        BlockPos pos = spawnLocations.get(0).pos;
        int tier = calculateMobTier(5, chaosLevel);

        BossFightManager.getInstance().startBossSelection(world, players, pos, tier);
        com.chaosstream.season.SeasonManager.getInstance().onBossWave(); // MG8
    }

    /** MG9: Upgrade-Karten verändern die Mob-Zahl (mindestens 1). */
    private static int withCardMobs(int count) {
        return Math.max(1, (int) Math.round(count * com.chaosstream.cards.CardEffects.factor(com.chaosstream.cards.CardEffect.WAVE_MOBS)));
    }

    private void spawnWaveMobs(ServerWorld world, BlockPos center, EntityType<?>[] mobTypes, int count, int tier) {
        // Globales Cap: nie mehr als waves.max_wave_mobs lebende Wave-Mobs gleichzeitig
        int aliveWaveMobs = countLivingWaveMobs(world);
        int maxWaveMobs = balance.getInt("waves.max_wave_mobs");
        count = Math.min(count, maxWaveMobs - aliveWaveMobs);
        if (count <= 0) {
            ChaosMod.LOGGER.debug("Wave-Mob-Cap erreicht ({}), Spawn übersprungen", maxWaveMobs);
            return;
        }

        // Calculate creeper quota for this spawn batch
        int creeperQuota = Math.min(balance.getInt("waves.max_creepers_per_group"),
            balance.getInt("waves.max_creepers_per_night") - creepersSpawnedTonight
                + com.chaosstream.cards.CardEffects.flat(com.chaosstream.cards.CardEffect.CREEPER_QUOTA));
        int creepersThisBatch = 0;

        // Gegner-KI: Gruppe pro Spawnstelle (sammelt sich kurz, dann gemeinsamer Vorstoß)
        int squadId = com.chaosstream.enemy.WaveTactics.newSquad(center, world.getTime());

        for (int i = 0; i < count; i++) {
            // Random position around spawn center
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            double distance = 3 + RANDOM.nextDouble() * 5;

            int x = center.getX() + (int)(Math.cos(angle) * distance);
            int z = center.getZ() + (int)(Math.sin(angle) * distance);
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

            BlockPos spawnPos = new BlockPos(x, y, z);
            EntityType<?> mobType = mobTypes[RANDOM.nextInt(mobTypes.length)];

            // Controlled creeper spawning: waves.creeper_chance if quota allows
            if (creepersThisBatch < creeperQuota && NightDirector.getInstance().allowsCreepers() && RANDOM.nextFloat() < balance.getDouble("waves.creeper_chance")) {
                mobType = EntityType.CREEPER;
                creepersThisBatch++;
                creepersSpawnedTonight++;
            }

            // Use enhanced spawn for tier > 1
            MobEntity spawned = (tier > 1)
                ? SpawnUtils.spawnEnhancedMob(world, mobType, spawnPos, tier)
                : SpawnUtils.spawnMob(world, mobType, spawnPos);

            if (spawned != null) {
                trackedWaveMobs.add(spawned.getUuid());
                NightDirector.getInstance().onWaveMobSpawned(spawned); // MG6: Blutmond-Affix
                com.chaosstream.cards.CardMobModifiers.apply(spawned); // MG9
                com.chaosstream.enemy.WaveTactics.register(spawned, squadId, tier); // Rolle CORE/HUNTER/FLANKER
            }
        }
    }

    /**
     * Zählt lebende Wave-Mobs und entfernt tote/despawnte aus dem Tracking.
     */
    private int countLivingWaveMobs(ServerWorld world) {
        trackedWaveMobs.removeIf(uuid -> {
            net.minecraft.entity.Entity entity = world.getEntity(uuid);
            return entity == null || !entity.isAlive();
        });
        return trackedWaveMobs.size();
    }

    /**
     * Despawnt alle getrackten Wave-Mobs (bei Tagesanbruch/Reset/Game-Over).
     * Verhindert dass Wave-Mobs in den Tag hinein überleben und über lange Sessions akkumulieren.
     */
    private void despawnTrackedWaveMobs(ServerWorld world) {
        int despawned = 0;
        for (UUID uuid : trackedWaveMobs) {
            net.minecraft.entity.Entity entity = world.getEntity(uuid);
            if (entity != null && entity.isAlive()) {
                world.spawnParticles(ParticleTypes.POOF,
                    entity.getX(), entity.getY() + 0.5, entity.getZ(),
                    8, 0.3, 0.3, 0.3, 0.02);
                entity.discard();
                despawned++;
            }
        }
        trackedWaveMobs.clear();

        if (despawned > 0) {
            ChaosMod.LOGGER.info("Wave-Cleanup: {} übrig gebliebene Wave-Mobs despawnt", despawned);
        }
    }

    private void createSpawnMarker(ServerWorld world, BlockPos pos, boolean initial) {
        // Create obsidian portal ring
        if (initial) {
            // Small obsidian circle at spawn point
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                        if (Math.abs(x) + Math.abs(z) <= 3) {
                            BlockPos markerPos = pos.add(x, -1, z);
                            if (world.getBlockState(markerPos).isReplaceable()) {
                                world.setBlockState(markerPos, net.minecraft.block.Blocks.OBSIDIAN.getDefaultState());
                            }
                        }
                    }
                }
            }

            // Add some glowstone for visibility
            BlockPos glowPos = pos.add(0, 0, 0);
            if (world.getBlockState(glowPos).isReplaceable()) {
                world.setBlockState(glowPos, net.minecraft.block.Blocks.GLOWSTONE.getDefaultState());
            }
        }
    }

    private void createSpawnEffect(ServerWorld world, BlockPos pos, List<ServerPlayerEntity> players) {
        // Spawn visual-only lightning strike
        LightningEntity lightning = EntityType.LIGHTNING_BOLT.create(world);
        if (lightning != null) {
            lightning.refreshPositionAfterTeleport(Vec3d.ofBottomCenter(pos));
            lightning.setCosmetic(true); // Visual only - no damage or fire
            world.spawnEntity(lightning);
        }

        // Play lightning sound
        SoundEffects.playLightningSound(world, pos);

        // Dramatic particle effects
        for (int i = 0; i < 50; i++) {
            double offsetX = (RANDOM.nextDouble() - 0.5) * 8;
            double offsetZ = (RANDOM.nextDouble() - 0.5) * 8;
            double offsetY = RANDOM.nextDouble() * 3;

            world.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME,
                pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                1, 0, 0.5, 0, 0.05);
            world.spawnParticles(ParticleTypes.LARGE_SMOKE,
                pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                1, 0, 0.5, 0, 0.02);
        }
    }

    private void updateSpawnLocationEffects(ServerWorld world) {
        for (SpawnLocation loc : spawnLocations) {
            // Periodic particle effects
            // Partikel-Budget (MO5): auf low aus, auf medium halb so oft
            if (com.chaosstream.util.ParticleBudget.ambientEnabled()
                    && world.getTime() % (10L * com.chaosstream.util.ParticleBudget.ambientIntervalMultiplier()) == 0) {
                world.spawnParticles(ParticleTypes.PORTAL,
                    loc.pos.getX(), loc.pos.getY() + 1, loc.pos.getZ(),
                    5, 0.5, 1, 0.5, 0.1);
            }

            // Periodic portal ambient sound (every 5 seconds)
            if (world.getTime() % 100 == 0 && com.chaosstream.util.SoundMix.ambientPortalEnabled()) {
                SoundEffects.playPortalAmbient(world, loc.pos);
            }
        }
    }

    private void updateBossBar(List<ServerPlayerEntity> players, String title, long currentTicks, long maxTicks) {
        float progress = Math.max(0, 1.0f - (currentTicks / (float)maxTicks));

        for (ServerPlayerEntity player : players) {
            CommandBossBar bossBar = playerBossBars.computeIfAbsent(player.getUuid(), uuid -> {
                Identifier id = new Identifier("chaosstream", "wave_" + uuid);
                CommandBossBar bar = new CommandBossBar(id, Text.literal(title));
                bar.setColor(BossBar.Color.RED);
                bar.setStyle(BossBar.Style.NOTCHED_10);
                bar.addPlayer(player);
                return bar;
            });

            bossBar.setName(Text.literal(title));
            bossBar.setPercent(progress);
        }
    }

    private void clearBossBars() {
        for (CommandBossBar bar : playerBossBars.values()) {
            bar.clearPlayers();
        }
        playerBossBars.clear();

        // Also clear core HP boss bar
        if (coreHPBossBar != null) {
            coreHPBossBar.clearPlayers();
            coreHPBossBar = null;
        }
    }

    private void updateCoreHPBossBar(MinecraftServer server, List<ServerPlayerEntity> players) {
        VillageManager villageManager = ChaosMod.getVillageManager();

        // Remove boss bar if no village core
        if (!villageManager.hasVillageCore()) {
            if (coreHPBossBar != null) {
                coreHPBossBar.clearPlayers();
                coreHPBossBar = null;
            }
            return;
        }

        // Create or get existing boss bar
        if (coreHPBossBar == null) {
            Identifier id = new Identifier("chaosstream", "core_hp");
            // Try to get existing bar first (prevents duplicates on reload)
            coreHPBossBar = server.getBossBarManager().get(id);
            if (coreHPBossBar == null) {
                coreHPBossBar = server.getBossBarManager().add(id, Text.literal("Village Core"));
            }
        }

        // Update boss bar
        int currentHP = villageManager.getCoreHP();
        int maxHP = villageManager.getMaxCoreHP();
        float percent = (float) currentHP / (float) maxHP;

        // Color based on HP percentage
        BossBar.Color color;
        if (percent > 0.66f) {
            color = BossBar.Color.GREEN;
        } else if (percent > 0.33f) {
            color = BossBar.Color.YELLOW;
        } else {
            color = BossBar.Color.RED;
        }

        String statusIcon = villageManager.isGameOver() ? "§c✖" : "§a❤";
        coreHPBossBar.setName(Text.literal(statusIcon + " §eVillage Core: §f" + currentHP + "/" + maxHP));
        coreHPBossBar.setPercent(percent);
        coreHPBossBar.setColor(color);

        // Add all players to boss bar
        for (ServerPlayerEntity player : players) {
            coreHPBossBar.addPlayer(player);
        }
    }

    private void resetWaves(MinecraftServer server) {
        currentPhase = WavePhase.INACTIVE;
        spawnLocations.clear();
        clearBossBars();
        com.chaosstream.raid.RaidManager.getInstance().onNightOver(); // MZ9

        // Übrig gebliebene Wave-Mobs despawnen (verhindert Akkumulation über Sessions)
        ServerWorld overworld = server.getOverworld();
        if (overworld != null) {
            despawnTrackedWaveMobs(overworld);
            BossFightManager.getInstance().forceEndFight(overworld);
        }

        ChaosMod.LOGGER.info("Wave system reset (day time)");
    }

    private BlockPos findRandomSpawnLocation(ServerWorld world, BlockPos centerPos) {
        for (int attempt = 0; attempt < 20; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            double distance = randomSpawnDistance();

            int x = centerPos.getX() + (int)(Math.cos(angle) * distance);
            int z = centerPos.getZ() + (int)(Math.sin(angle) * distance);
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

            BlockPos pos = new BlockPos(x, y, z);

            // Check if position is valid (not in water, not in lava)
            if (world.getBlockState(pos.down()).isSolidBlock(world, pos.down())) {
                return pos;
            }
        }

        // Fallback
        return centerPos.add(balance.getInt("waves.min_spawn_distance"), 0, 0);
    }

    /**
     * Wie {@link #findRandomSpawnLocation(ServerWorld, BlockPos)}, aber auf einen Winkelbereich
     * beschränkt (Kompass-Konvention: 0=Nord/-Z, PI/2=Ost/+X - siehe WaveDirector.sectorOf).
     * Wird vom Wave-Direktor genutzt um Spawns auf den schwächsten Verteidigungs-Sektor zu biasen.
     */
    private BlockPos findRandomSpawnLocation(ServerWorld world, BlockPos centerPos, double angleMinRad, double angleMaxRad) {
        for (int attempt = 0; attempt < 20; attempt++) {
            double angle = angleMinRad + RANDOM.nextDouble() * (angleMaxRad - angleMinRad);
            double distance = randomSpawnDistance();

            int x = centerPos.getX() + (int) (Math.sin(angle) * distance);
            int z = centerPos.getZ() - (int) (Math.cos(angle) * distance);
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

            BlockPos pos = new BlockPos(x, y, z);

            if (world.getBlockState(pos.down()).isSolidBlock(world, pos.down())) {
                return pos;
            }
        }

        // Fallback: unbiased
        return findRandomSpawnLocation(world, centerPos);
    }

    /**
     * Calculate mob tier based on chaos level and wave number (10 tiers)
     */
    private int calculateMobTier(int waveNumber, int chaosLevel) {
        int baseTier = getTierFromChaos(balance, chaosLevel);
        // Wave bonus: +1 tier per 3 waves (REDUCED: was per 2 waves)
        // Wave 1-3: +0, Wave 4-5: +1 (Integer-Division)
        int waveBonus = (waveNumber - 1) / 3;
        // MG2/MG3: Aufwärm-Deckel + Comeback-Abzug
        return NightDirector.getInstance().adjustTier(Math.min(10, baseTier + waveBonus));
    }

    /**
     * Basis-Tier (1-10) zum Chaos-Level, Schwellen aus "waves.tier_chaos_thresholds".
     */
    public static int getTierFromChaos(int chaos) {
        return getTierFromChaos(BalanceConfig.get(), chaos);
    }

    private static int getTierFromChaos(BalanceConfig config, int chaos) {
        int tier = 1;
        for (int threshold : config.getInts("waves.tier_chaos_thresholds")) {
            if (chaos > threshold) tier++;
        }
        return tier;
    }

    private int warningTicks() {
        return balance.getInt("waves.warning_ticks");
    }

    private int cooldownTicks() {
        return balance.getInt("waves.cooldown_ticks");
    }

    private double randomSpawnDistance() {
        int min = balance.getInt("waves.min_spawn_distance");
        return min + RANDOM.nextDouble() * (balance.getInt("waves.max_spawn_distance") - min);
    }

    /**
     * Get mob types WITHOUT creeper (creepers are spawned separately with limit)
     */
    private EntityType<?>[] getMobTypesNoCreeper(int waveNumber) {
        EntityType<?>[] themed = NightDirector.getInstance().getThemedMobTypes(waveNumber); // MG6: Nacht-Thema
        if (themed != null) return themed;
        int pool = Math.max(1, Math.min(4, waveNumber));
        return BalanceRegistry.mobPool(balance, "waves.mob_pools.wave" + pool);
    }

    // ===== REINFORCEMENT SYSTEM =====

    /**
     * Check if currently in an active wave phase (not cooldown or finished)
     */
    /** MZ9: angemeldete Zuschauer steigen in die laufende Welle ein. */
    private void spawnRaiders(ServerWorld world, ChaosManager chaosManager) {
        int chaos = Math.max(0, chaosManager.getChaosLevel())
            + com.chaosstream.season.SeasonManager.getInstance().chaosBonus();
        int tier = calculateMobTier(Math.max(1, getCurrentWaveNumber()), chaos);
        com.chaosstream.raid.RaidManager.getInstance()
            .spawnPending(world, getActiveSpawnLocations(), tier, trackedWaveMobs);
    }

    private boolean isActiveWavePhase() {
        return currentPhase == WavePhase.WAVE_1 ||
               currentPhase == WavePhase.WAVE_2 ||
               currentPhase == WavePhase.WAVE_3 ||
               currentPhase == WavePhase.WAVE_4 ||
               currentPhase == WavePhase.WAVE_5 ||
               currentPhase == WavePhase.COOLDOWN_1 ||
               currentPhase == WavePhase.COOLDOWN_2 ||
               currentPhase == WavePhase.COOLDOWN_3 ||
               currentPhase == WavePhase.COOLDOWN_4;
    }

    /**
     * Check and spawn reinforcements during active waves
     */
    private void checkReinforcements(ServerWorld world, int chaosLevel, long currentTick) {
        if (!isActiveWavePhase()) return;
        if (spawnLocations.isEmpty()) return;

        if (currentTick - lastReinforcementTick >= balance.getInt("waves.reinforcement.interval_ticks")) {
            spawnReinforcements(world, chaosLevel);
            lastReinforcementTick = currentTick;
        }
    }

    /**
     * Spawn reinforcement mobs at a random spawn location
     */
    private void spawnReinforcements(ServerWorld world, int chaosLevel) {
        int waveNumber = getCurrentWaveNumber();
        if (waveNumber == 0) waveNumber = 1;

        int min = balance.getInt("waves.reinforcement.min");
        int reinforcementCount = withCardMobs(min + RANDOM.nextInt(balance.getInt("waves.reinforcement.max") - min + 1));
        int tier = calculateMobTier(waveNumber, chaosLevel);
        EntityType<?>[] mobTypes = getMobTypesNoCreeper(waveNumber);

        // Spawn at random location
        SpawnLocation loc = spawnLocations.get(RANDOM.nextInt(spawnLocations.size()));
        spawnWaveMobs(world, loc.pos, mobTypes, reinforcementCount, tier);

        // Subtle spawn effect (less dramatic than main wave)
        world.spawnParticles(ParticleTypes.SMOKE,
            loc.pos.getX(), loc.pos.getY() + 1, loc.pos.getZ(),
            20, 1.0, 0.5, 1.0, 0.02);

        ChaosMod.LOGGER.debug("Spawned {} reinforcements at {} (Tier {})", reinforcementCount, loc.pos, tier);
    }

    private String getWaveName(int waveNumber) {
        switch (waveNumber) {
            case 1: return "FIRST";
            case 2: return "SECOND";
            case 3: return "THIRD";
            case 4: return "ELITE";
            case 5: return "BOSS";
            default: return "WAVE " + waveNumber;
        }
    }

    private String getWaveColor(int waveNumber) {
        switch (waveNumber) {
            case 1: return "§e"; // Yellow
            case 2: return "§6"; // Gold
            case 3: return "§c"; // Red
            case 4: return "§5"; // Purple
            case 5: return "§4§l"; // Dark Red Bold
            default: return "§f";
        }
    }

    public void forceStartWave(ServerWorld world, ServerPlayerEntity player, int chaosLevel) {
        balance = BalanceConfig.get();
        spawnLocations.clear();
        creepersSpawnedTonight = 0;
        lastReinforcementTick = world.getTime();

        // Check if village core is set
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            player.sendMessage(Text.literal("§c§l[TD] No village core set! Use '/chaos setvillage' first."), false);
            return;
        }

        BlockPos villageCorePos = villageManager.getVillageCorePos();

        // Create spawn locations around village core
        for (int i = 0; i < balance.getInt("waves.spawn_locations"); i++) {
            BlockPos spawnPos = findRandomSpawnLocation(world, villageCorePos);
            SpawnLocation location = new SpawnLocation(spawnPos, player.getUuid());
            spawnLocations.add(location);
            createSpawnMarker(world, spawnPos, true);
        }

        // Start wave 1 immediately
        currentPhase = WavePhase.WAVE_1;
        phaseStartTick = world.getTime();
        startWave(world, List.of(player), 1, chaosLevel);
    }

    /**
     * Debug/Test-Trigger: springt direkt zu Wave 5 (Boss-Glücksrad) ohne die Waves 1-4
     * durchlaufen zu müssen. Siehe forceStartWave() für den Vorbild-Ablauf.
     */
    public void forceStartBossWave(ServerWorld world, ServerPlayerEntity player, int chaosLevel) {
        balance = BalanceConfig.get();
        spawnLocations.clear();
        creepersSpawnedTonight = 0;
        lastReinforcementTick = world.getTime();

        VillageManager villageManager = ChaosMod.getVillageManager();
        if (!villageManager.hasVillageCore()) {
            player.sendMessage(Text.literal("§c§l[TD] No village core set! Use '/chaos setvillage' first."), false);
            return;
        }

        BlockPos villageCorePos = villageManager.getVillageCorePos();
        for (int i = 0; i < balance.getInt("waves.spawn_locations"); i++) {
            BlockPos spawnPos = findRandomSpawnLocation(world, villageCorePos);
            spawnLocations.add(new SpawnLocation(spawnPos, player.getUuid()));
            createSpawnMarker(world, spawnPos, true);
        }

        currentPhase = WavePhase.WAVE_5;
        phaseStartTick = world.getTime();
        startWave(world, List.of(player), 5, chaosLevel);
    }

    private void checkCoreAttacks(ServerWorld world, List<ServerPlayerEntity> players) {
        VillageManager villageManager = ChaosMod.getVillageManager();

        // Only check if core exists and game is not over
        if (!villageManager.hasVillageCore() || villageManager.isGameOver()) {
            return;
        }

        BlockPos corePos = villageManager.getVillageCorePos();
        double attackRange = 3.0;

        // Find all hostile mobs near the core (any alive mob in range)
        List<MobEntity> nearbyMobs = world.getEntitiesByClass(
            MobEntity.class,
            new net.minecraft.util.math.Box(corePos).expand(attackRange),
            mob -> mob.isAlive() && mob.getType().getSpawnGroup().isPeaceful() == false
        );

        // Process each mob attacking the core
        for (MobEntity mob : nearbyMobs) {
            // Calculate damage based on mob type
            int damage = BalanceRegistry.coreDamage(balance, mob.getType());

            // Apply damage to core
            villageManager.damageCore(damage);

            // Visual and sound effects
            createCoreHitEffect(world, corePos);

            // Broadcast damage message
            for (ServerPlayerEntity player : players) {
                player.sendMessage(
                    Text.literal("§c§l[!] Core attacked by " + mob.getType().getName().getString() +
                                 "! HP: §e" + villageManager.getCoreHP() + "/" + villageManager.getMaxCoreHP()),
                    false
                );
            }

            // Remove mob after attack
            mob.discard();

            // Check for game over
            if (villageManager.isGameOver()) {
                handleGameOver(world, players);
                return;
            }
        }
    }

    /**
     * Analog checkCoreAttacks: periodischer Proximity-Scan um jeden Wachturm, unabhängig
     * davon welches AI-Goal der jeweilige Mob nutzt (siehe AttackVillageCoreGoal.resolveMoveTarget,
     * das den Wachturm nur als Bewegungsziel wählt - der eigentliche Schaden passiert hier).
     */
    private void checkWatchtowerAttacks(ServerWorld world, List<ServerPlayerEntity> players) {
        WatchtowerManager watchtowerManager = ChaosMod.getWatchtowerManager();
        if (watchtowerManager == null || watchtowerManager.getCount() == 0) {
            return;
        }

        double attackRange = 3.0;
        boolean anyHit = false;

        for (Watchtower watchtower : watchtowerManager.getAll()) {
            List<MobEntity> nearbyMobs = world.getEntitiesByClass(
                MobEntity.class,
                new net.minecraft.util.math.Box(watchtower.getPosition()).expand(attackRange),
                mob -> mob.isAlive() && mob.getType().getSpawnGroup().isPeaceful() == false
            );

            for (MobEntity mob : nearbyMobs) {
                anyHit = true;
                int damage = BalanceRegistry.coreDamage(balance, mob.getType());
                boolean destroyed = watchtower.damage(damage);

                createWatchtowerHitEffect(world, watchtower.getPosition());
                mob.discard();

                if (destroyed) {
                    destroyWatchtower(world, watchtower, players);
                    break; // Watchtower ist weg, restliche nearbyMobs auf ihm weiterlaufen lassen
                }
            }
        }

        if (anyHit) {
            watchtowerManager.save();
        }
    }

    private void destroyWatchtower(ServerWorld world, Watchtower watchtower, List<ServerPlayerEntity> players) {
        BlockPos pos = watchtower.getPosition();
        for (int i = 0; i <= 3; i++) {
            world.setBlockState(pos.up(i), net.minecraft.block.Blocks.AIR.getDefaultState());
        }

        ChaosMod.getWatchtowerManager().removeWatchtower(watchtower.getId());

        world.spawnParticles(
            ParticleTypes.EXPLOSION_EMITTER,
            pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
            1, 0, 0, 0, 0
        );
        world.spawnParticles(
            ParticleTypes.SMOKE,
            pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
            15, 0.5, 1.0, 0.5, 0.05
        );
        world.playSound(null, pos, net.minecraft.sound.SoundEvents.ENTITY_GENERIC_EXPLODE,
            net.minecraft.sound.SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal("§c§l[!] Wachturm zerstört bei " + pos.toShortString()), false);
        }
    }

    private void createWatchtowerHitEffect(ServerWorld world, BlockPos pos) {
        world.spawnParticles(
            ParticleTypes.CRIT,
            pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
            8, 0.3, 0.3, 0.3, 0.1
        );
        SoundEffects.playCoreHitSound(world, pos);
    }

    private void createCoreHitEffect(ServerWorld world, BlockPos corePos) {
        // Explosion particles
        world.spawnParticles(
            ParticleTypes.EXPLOSION,
            corePos.getX() + 0.5,
            corePos.getY() + 1.0,
            corePos.getZ() + 0.5,
            5, 0.5, 0.5, 0.5, 0.1
        );

        // Soul fire flames
        world.spawnParticles(
            ParticleTypes.SOUL_FIRE_FLAME,
            corePos.getX() + 0.5,
            corePos.getY() + 1.0,
            corePos.getZ() + 0.5,
            10, 0.3, 0.3, 0.3, 0.05
        );

        // Damage sound
        SoundEffects.playCoreHitSound(world, corePos);
    }

    private void handleGameOver(ServerWorld world, List<ServerPlayerEntity> players) {
        // Clear all wave state
        currentPhase = WavePhase.INACTIVE;
        spawnLocations.clear();
        clearBossBars();
        despawnTrackedWaveMobs(world);
        com.chaosstream.raid.RaidManager.getInstance().onNightOver(); // MZ9
        BossFightManager.getInstance().forceEndFight(world);

        // Massive explosion effect at core
        VillageManager villageManager = ChaosMod.getVillageManager();
        BlockPos corePos = villageManager.getVillageCorePos();

        world.spawnParticles(
            ParticleTypes.EXPLOSION_EMITTER,
            corePos.getX() + 0.5,
            corePos.getY() + 1.0,
            corePos.getZ() + 0.5,
            3, 0, 0, 0, 0
        );

        // Game over sound
        SoundEffects.playGameOverSound(world, corePos);

        // MG4: Game-Over-Show (Zeitlupe, Titel, Statistik, Rangliste, Knopf "[Neues Dorf]")
        GameOverManager.getInstance().startShow(world, corePos);

        ChaosMod.LOGGER.info("GAME OVER - Village core destroyed at {}", corePos);
    }

    /**
     * MG4: Setzt den Wellenzustand für ein neues Dorf zurück (INACTIVE, Bossbars weg,
     * Wave-Mobs + Boss-Kampf beendet). Aufgerufen von GameOverManager.startNewVillage.
     *
     * @param server Minecraft-Server
     */
    public void resetForNewVillage(MinecraftServer server) {
        resetWaves(server);
        creepersSpawnedTonight = 0;
    }

    /**
     * Gibt aktive Spawn-Locations für Map-Rendering zurück.
     * Wird von NetworkHandler verwendet für DefenderSyncPacket.
     */
    public List<BlockPos> getActiveSpawnLocations() {
        List<BlockPos> positions = new ArrayList<>();
        for (SpawnLocation loc : spawnLocations) {
            positions.add(loc.pos);
        }
        return positions;
    }

    // ===== GUI Getter-Methoden =====

    /**
     * Prüft ob aktuell eine Wave aktiv ist
     */
    public boolean isWaveActive() {
        return currentPhase != WavePhase.INACTIVE && currentPhase != WavePhase.FINISHED;
    }

    /**
     * Gibt die aktuelle Wave-Phase als String zurück
     */
    public String getCurrentPhase() {
        return currentPhase.name();
    }

    /**
     * Gibt die aktuelle Wave-Nummer zurück (1-5, oder 0 wenn nicht in Wave)
     */
    public int getCurrentWaveNumber() {
        switch (currentPhase) {
            case WAVE_1: return 1;
            case WAVE_2: return 2;
            case WAVE_3: return 3;
            case WAVE_4: return 4;
            case WAVE_5: return 5;
            default: return 0;
        }
    }

    /**
     * Berechnet verbleibende Cooldown-Sekunden bis zur nächsten Wave
     */
    public long getCooldownSeconds() {
        if (!isCooldownPhase()) {
            return 0;
        }

        long maxTicks = currentPhase == WavePhase.WARNING ? warningTicks() : cooldownTicks();

        // Rein tick-basiert (vorher: fehlerhafter Mix aus Wall-Clock und World-Ticks)
        long elapsed = lastWorldTick - phaseStartTick;
        long remaining = maxTicks - elapsed;
        return Math.max(0, remaining / 20); // Ticks zu Sekunden
    }

    /**
     * Prüft ob aktuell in Cooldown-Phase
     */
    private boolean isCooldownPhase() {
        return currentPhase == WavePhase.WARNING ||
               currentPhase == WavePhase.COOLDOWN_1 ||
               currentPhase == WavePhase.COOLDOWN_2 ||
               currentPhase == WavePhase.COOLDOWN_3 ||
               currentPhase == WavePhase.COOLDOWN_4;
    }

    /**
     * Zählt lebende Monster in der Welt (für GUI)
     */
    public int getMonstersAlive(ServerWorld world) {
        int count = 0;
        for (net.minecraft.entity.Entity entity : world.iterateEntities()) {
            if (entity instanceof net.minecraft.entity.mob.HostileEntity) {
                count++;
            }
        }
        return count;
    }

    private static class SpawnLocation {
        final BlockPos pos;
        final UUID playerUuid;

        SpawnLocation(BlockPos pos, UUID playerUuid) {
            this.pos = pos;
            this.playerUuid = playerUuid;
        }
    }
}
