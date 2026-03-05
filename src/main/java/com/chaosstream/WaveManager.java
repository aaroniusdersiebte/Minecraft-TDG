package com.chaosstream;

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

    // Wave configuration
    private static final int SPAWN_LOCATIONS_COUNT = 3;
    private static final int MIN_SPAWN_DISTANCE = 40;
    private static final int MAX_SPAWN_DISTANCE = 60;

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

    // Mob difficulty tiers
    private static final EntityType<?>[] TIER_1_MOBS = {
        EntityType.ZOMBIE, EntityType.SPIDER, EntityType.CAVE_SPIDER
    };

    private static final EntityType<?>[] TIER_2_MOBS = {
        EntityType.SKELETON, EntityType.CREEPER, EntityType.ZOMBIE
    };

    private static final EntityType<?>[] TIER_3_MOBS = {
        EntityType.WITCH, EntityType.ENDERMAN, EntityType.CREEPER, EntityType.SKELETON
    };

    private static final EntityType<?>[] TIER_4_MOBS = {
        EntityType.WITHER_SKELETON, EntityType.BLAZE, EntityType.WITCH, EntityType.ENDERMAN
    };

    // Current wave state
    private WavePhase currentPhase = WavePhase.INACTIVE;
    private long phaseStartTick = 0;
    private List<SpawnLocation> spawnLocations = new ArrayList<>();
    private Map<UUID, CommandBossBar> playerBossBars = new HashMap<>();
    private CommandBossBar coreHPBossBar = null;
    private int coreCheckTimer = 0;

    // Reinforcement system (nerfed: 90s interval, 1-2 mobs)
    private long lastReinforcementTick = 0;
    private static final int REINFORCEMENT_INTERVAL = 1800; // 90 seconds (was 45s)
    private static final int REINFORCEMENT_MIN = 1;  // was 2
    private static final int REINFORCEMENT_MAX = 2;  // was 4

    // Boss tracking (Wave 5)
    private Map<UUID, CommandBossBar> bossMobBars = new HashMap<>();

    // Creeper limit
    private int creepersSpawnedTonight = 0;
    private static final int MAX_CREEPERS_PER_NIGHT = 6;

    // Mob arrays without creepers (for controlled spawning)
    private static final EntityType<?>[] TIER_2_MOBS_NO_CREEPER = {
        EntityType.SKELETON, EntityType.ZOMBIE
    };

    private static final EntityType<?>[] TIER_3_MOBS_NO_CREEPER = {
        EntityType.WITCH, EntityType.ENDERMAN, EntityType.SKELETON
    };

    public void onServerTick(MinecraftServer server, ChaosManager chaosManager) {
        // Waves deaktiviert: aktive Welle zurücksetzen und abbrechen
        if (!ChaosSettingsManager.getInstance().isWavesEnabled()) {
            if (currentPhase != WavePhase.INACTIVE) {
                resetWaves(server);
            }
            return;
        }

        for (ServerWorld world : server.getWorlds()) {
            if (world.getRegistryKey() != ServerWorld.OVERWORLD) continue;

            long timeOfDay = world.getTimeOfDay() % 24000;
            boolean isNight = timeOfDay >= 13000 && timeOfDay <= 23000;

            List<ServerPlayerEntity> players = world.getPlayers();
            if (players.isEmpty()) continue;

            // Update core HP boss bar
            updateCoreHPBossBar(server, players);

            // Check for mobs attacking the core (every 20 ticks = 1 second)
            coreCheckTimer++;
            if (coreCheckTimer >= 20) {
                coreCheckTimer = 0;
                checkCoreAttacks(world, players);
            }

            if (isNight) {
                processNightWaves(world, players, chaosManager, timeOfDay);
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
                if (ticksSincePhaseStart >= 600) { // 30 seconds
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
                updateBossBar(players, "Next wave in...", ticksSincePhaseStart, 1800);
                if (ticksSincePhaseStart >= 1800) { // 90 seconds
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
                updateBossBar(players, "Next wave in...", ticksSincePhaseStart, 1800);
                if (ticksSincePhaseStart >= 1800) {
                    startWave(world, players, 3, chaosLevel);
                    currentPhase = WavePhase.WAVE_3;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_3:
                if (ticksSincePhaseStart >= 100) {
                    if (chaosLevel >= 100) {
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
                updateBossBar(players, "Elite wave incoming...", ticksSincePhaseStart, 1800);
                if (ticksSincePhaseStart >= 1800) {
                    startWave(world, players, 4, chaosLevel);
                    currentPhase = WavePhase.WAVE_4;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_4:
                if (ticksSincePhaseStart >= 100) {
                    if (chaosLevel >= 200) {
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
                updateBossBar(players, "BOSS WAVE INCOMING!", ticksSincePhaseStart, 1800);
                if (ticksSincePhaseStart >= 1800) {
                    startWave(world, players, 5, chaosLevel);
                    currentPhase = WavePhase.WAVE_5;
                    phaseStartTick = currentTick;
                }
                break;

            case WAVE_5:
                // Update Boss-HP-Bars jede Sekunde
                if (currentTick % 20 == 0) {
                    updateBossMobBars(world);
                }
                // Wave 5 endet erst wenn alle Bosse tot sind (oder nach 5 Min Timeout)
                if (bossMobBars.isEmpty() || ticksSincePhaseStart >= 6000) {
                    cleanupBossMobBars();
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
                player.sendMessage(Text.literal("§c§l[TD] Village core destroyed! Use '/chaos resetvillage' to start a new round."), false);
            }
            return;
        }

        BlockPos villageCorePos = villageManager.getVillageCorePos();

        // Create spawn locations around village core (not per player)
        for (int i = 0; i < SPAWN_LOCATIONS_COUNT; i++) {
            BlockPos spawnPos = findRandomSpawnLocation(world, villageCorePos);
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
            player.sendMessage(Text.literal("§e" + SPAWN_LOCATIONS_COUNT + " spawn points marked around the village!"), false);
        }

        // Play warning sound
        SoundEffects.playWarningSound(world, players);
    }

    private void updateWarningPhase(ServerWorld world, List<ServerPlayerEntity> players, long ticks) {
        // Update boss bar
        float progress = 1.0f - (ticks / 600.0f);
        updateBossBar(players, "§c⚠ Wave 1 approaching...", ticks, 600);
    }

    private void startWave(ServerWorld world, List<ServerPlayerEntity> players, int waveNumber, int chaosLevel) {
        String waveName = getWaveName(waveNumber);
        String waveColor = getWaveColor(waveNumber);

        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal(waveColor + "§l⚔ " + waveName + " WAVE SPAWNING! ⚔"), false);
        }

        // Wave 5: Boss-Spawn statt Mob-Schwarm
        if (waveNumber == 5) {
            spawnBossWave(world, players);
            return;
        }

        // Calculate tier based on chaos level and wave number
        int mobTier = calculateMobTier(waveNumber, chaosLevel);

        // Spawn mobs at each location
        int mobsPerLocation = WaveScalingCalculator.getMobCount(waveNumber, chaosLevel);
        EntityType<?>[] mobTypes = getMobTypesNoCreeper(waveNumber);

        for (SpawnLocation loc : spawnLocations) {
            spawnWaveMobs(world, loc.pos, mobTypes, mobsPerLocation, mobTier);

            // Dramatic spawn effects
            createSpawnEffect(world, loc.pos, players);

            // Play wave spawn sound at each location
            SoundEffects.playWaveSpawnSound(world, loc.pos, waveNumber);
        }
    }

    /**
     * Spawnt 1 Boss (CHAOS WARDEN) pro Spawn-Location mit individueller BossBar
     */
    private void spawnBossWave(ServerWorld world, List<ServerPlayerEntity> players) {
        bossMobBars.clear();
        int bossIndex = 0;

        for (SpawnLocation loc : spawnLocations) {
            bossIndex++;
            MobEntity boss = SpawnUtils.spawnBossMob(world, loc.pos);
            if (boss != null) {
                // BossBar für diesen Boss erstellen
                Identifier barId = new Identifier("chaosstream", "boss_" + boss.getUuid().toString().substring(0, 8));
                CommandBossBar bossBar = new CommandBossBar(barId,
                    Text.literal("§4§l⚡ CHAOS WARDEN #" + bossIndex + " ⚡"));
                bossBar.setColor(BossBar.Color.RED);
                bossBar.setStyle(BossBar.Style.PROGRESS);
                bossBar.setPercent(1.0f);

                // Alle Spieler zur BossBar hinzufügen
                for (ServerPlayerEntity player : players) {
                    bossBar.addPlayer(player);
                }

                bossMobBars.put(boss.getUuid(), bossBar);
                ChaosMod.LOGGER.info("Boss CHAOS WARDEN #{} spawned at {} (UUID: {})", bossIndex, loc.pos, boss.getUuid());
            }

            // Dramatischer Spawn-Effekt
            createSpawnEffect(world, loc.pos, players);
            SoundEffects.playWaveSpawnSound(world, loc.pos, 5);
        }

        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal("§4§l⚡ " + bossIndex + " CHAOS WARDENS have appeared! ⚡"), false);
        }
    }

    private void spawnWaveMobs(ServerWorld world, BlockPos center, EntityType<?>[] mobTypes, int count, int tier) {
        // Calculate creeper quota for this spawn batch
        int creeperQuota = Math.min(2, MAX_CREEPERS_PER_NIGHT - creepersSpawnedTonight);
        int creepersThisBatch = 0;

        for (int i = 0; i < count; i++) {
            // Random position around spawn center
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            double distance = 3 + RANDOM.nextDouble() * 5;

            int x = center.getX() + (int)(Math.cos(angle) * distance);
            int z = center.getZ() + (int)(Math.sin(angle) * distance);
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

            BlockPos spawnPos = new BlockPos(x, y, z);
            EntityType<?> mobType = mobTypes[RANDOM.nextInt(mobTypes.length)];

            // Controlled creeper spawning: 15% chance if quota allows
            if (creepersThisBatch < creeperQuota && RANDOM.nextFloat() < 0.15f) {
                mobType = EntityType.CREEPER;
                creepersThisBatch++;
                creepersSpawnedTonight++;
            }

            // Use enhanced spawn for tier > 1
            if (tier > 1) {
                SpawnUtils.spawnEnhancedMob(world, mobType, spawnPos, tier);
            } else {
                SpawnUtils.spawnMob(world, mobType, spawnPos);
            }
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
            if (world.getTime() % 10 == 0) {
                world.spawnParticles(ParticleTypes.PORTAL,
                    loc.pos.getX(), loc.pos.getY() + 1, loc.pos.getZ(),
                    5, 0.5, 1, 0.5, 0.1);
            }

            // Periodic portal ambient sound (every 5 seconds)
            if (world.getTime() % 100 == 0) {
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

    /**
     * Aktualisiert Boss-HP-Bars: Entfernt tote Bosse, aktualisiert HP-Prozent
     */
    private void updateBossMobBars(ServerWorld world) {
        Iterator<Map.Entry<UUID, CommandBossBar>> it = bossMobBars.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, CommandBossBar> entry = it.next();
            UUID bossUuid = entry.getKey();
            CommandBossBar bar = entry.getValue();

            // Finde Boss-Entity in der Welt
            net.minecraft.entity.Entity entity = world.getEntity(bossUuid);
            if (entity instanceof MobEntity boss && boss.isAlive()) {
                // Update HP-Prozent
                float hpPercent = boss.getHealth() / boss.getMaxHealth();
                bar.setPercent(Math.max(0, hpPercent));
            } else {
                // Boss tot oder despawnt - BossBar entfernen
                bar.clearPlayers();
                it.remove();

                // Tod-Effekte
                if (entity != null) {
                    BlockPos deathPos = entity.getBlockPos();
                    world.spawnParticles(ParticleTypes.EXPLOSION_EMITTER,
                        deathPos.getX() + 0.5, deathPos.getY() + 1.0, deathPos.getZ() + 0.5,
                        3, 0.5, 0.5, 0.5, 0);
                    SoundEffects.playLightningSound(world, deathPos);
                }

                ChaosMod.LOGGER.info("Boss CHAOS WARDEN died (UUID: {})", bossUuid);
            }
        }
    }

    /**
     * Räumt alle Boss-BossBars auf (bei Wave-Ende/Reset)
     */
    private void cleanupBossMobBars() {
        for (CommandBossBar bar : bossMobBars.values()) {
            bar.clearPlayers();
        }
        bossMobBars.clear();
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
        cleanupBossMobBars();
        clearBossBars();
        ChaosMod.LOGGER.info("Wave system reset (day time)");
    }

    private BlockPos findRandomSpawnLocation(ServerWorld world, BlockPos centerPos) {
        for (int attempt = 0; attempt < 20; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            double distance = MIN_SPAWN_DISTANCE + RANDOM.nextDouble() * (MAX_SPAWN_DISTANCE - MIN_SPAWN_DISTANCE);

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
        return centerPos.add(MIN_SPAWN_DISTANCE, 0, 0);
    }

    /**
     * Calculate mob tier based on chaos level and wave number (10 tiers)
     */
    private int calculateMobTier(int waveNumber, int chaosLevel) {
        int baseTier = getTierFromChaos(chaosLevel);
        // Wave bonus: +1 tier per 3 waves (REDUCED: was per 2 waves)
        // Wave 1-2: +0, Wave 3-5: +1
        int waveBonus = (waveNumber - 1) / 3;
        return Math.min(10, baseTier + waveBonus);
    }

    /**
     * Get base tier from chaos level (10 tiers)
     * BALANCING UPDATE: Significantly higher thresholds to accommodate higher chaos numbers
     */
    private int getTierFromChaos(int chaos) {
        if (chaos <= 100) return 1;  // Was 30 -> 50 -> 100
        if (chaos <= 200) return 2;  // Was 60 -> 100 -> 200
        if (chaos <= 300) return 3;  // Was 90 -> 150 -> 300
        if (chaos <= 400) return 4;  // Was 120 -> 200 -> 400
        if (chaos <= 500) return 5;  // Was 160 -> 250 -> 500
        if (chaos <= 600) return 6;  // Was 200 -> 300 -> 600
        if (chaos <= 700) return 7;  // Was 250 -> 350 -> 700
        if (chaos <= 800) return 8;  // Was 320 -> 400 -> 800
        if (chaos <= 900) return 9;  // Was 400 -> 450 -> 900
        return 10;
    }

    /**
     * Get mob types WITHOUT creeper (creepers are spawned separately with limit)
     */
    private EntityType<?>[] getMobTypesNoCreeper(int waveNumber) {
        switch (waveNumber) {
            case 1: return TIER_1_MOBS;  // No creepers in tier 1
            case 2: return TIER_2_MOBS_NO_CREEPER;
            case 3: return TIER_3_MOBS_NO_CREEPER;
            case 4:
            case 5: return TIER_4_MOBS;  // No creepers in tier 4
            default: return TIER_1_MOBS;
        }
    }

    // ===== REINFORCEMENT SYSTEM =====

    /**
     * Check if currently in an active wave phase (not cooldown or finished)
     */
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

        if (currentTick - lastReinforcementTick >= REINFORCEMENT_INTERVAL) {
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

        int reinforcementCount = REINFORCEMENT_MIN + RANDOM.nextInt(REINFORCEMENT_MAX - REINFORCEMENT_MIN + 1);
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

    private EntityType<?>[] getMobTypes(int waveNumber) {
        switch (waveNumber) {
            case 1: return TIER_1_MOBS;
            case 2: return TIER_2_MOBS;
            case 3: return TIER_3_MOBS;
            case 4:
            case 5: return TIER_4_MOBS;
            default: return TIER_1_MOBS;
        }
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
        for (int i = 0; i < SPAWN_LOCATIONS_COUNT; i++) {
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
            int damage = getMobCoreDamage(mob.getType());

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

    private int getMobCoreDamage(EntityType<?> mobType) {
        // Different mobs deal different damage to the core
        if (mobType == EntityType.CREEPER) return 10;
        if (mobType == EntityType.RAVAGER) return 8;
        if (mobType == EntityType.WITHER_SKELETON) return 5;
        if (mobType == EntityType.BLAZE) return 5;
        if (mobType == EntityType.WITCH) return 4;
        if (mobType == EntityType.ENDERMAN) return 3;
        if (mobType == EntityType.SKELETON) return 2;
        if (mobType == EntityType.ZOMBIE) return 2;
        if (mobType == EntityType.SPIDER) return 1;
        if (mobType == EntityType.CAVE_SPIDER) return 1;
        return 2; // Default damage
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

        // Broadcast game over message
        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal(""), false);
            player.sendMessage(Text.literal("§4§l═══════════════════════════════"), false);
            player.sendMessage(Text.literal("§c§l         VILLAGE DESTROYED!"), false);
            player.sendMessage(Text.literal("§e    The monsters have won..."), false);
            player.sendMessage(Text.literal("§7  Use §e/chaos resetvillage §7to try again"), false);
            player.sendMessage(Text.literal("§4§l═══════════════════════════════"), false);
            player.sendMessage(Text.literal(""), false);
        }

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

        ChaosMod.LOGGER.info("GAME OVER - Village core destroyed at {}", corePos);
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

        long maxTicks = 1800; // 90 Sekunden Standard
        if (currentPhase == WavePhase.WARNING) {
            maxTicks = 600; // 30 Sekunden
        }

        long elapsed = System.currentTimeMillis() / 50 - phaseStartTick; // Approximation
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
