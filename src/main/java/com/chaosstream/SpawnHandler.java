package com.chaosstream;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.*;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.LootTable;
import net.minecraft.loot.LootTables;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.loot.context.LootContextTypes;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

public class SpawnHandler {
    private static final int SPAWN_RADIUS = 20;
    private static final int SPAWN_CHECK_INTERVAL = 200; // Every 10 seconds (200 ticks)
    private static final int MAX_COMMANDS_PER_TICK = 5; // Max. Spawn-Commands pro Server-Tick
    private static final Random RANDOM = new Random();

    private int tickCounter = 0;
    private final ConcurrentLinkedQueue<SpawnCommand> spawnQueue = new ConcurrentLinkedQueue<>();
    private final WaveManager waveManager = new WaveManager();

    // Mob types for chaos spawning
    private static final EntityType<?>[] CHAOS_MOBS = {
        EntityType.ZOMBIE,
        EntityType.SKELETON,
        EntityType.SPIDER,
        EntityType.CREEPER,
        EntityType.ENDERMAN,
        EntityType.WITCH
    };

    public void onServerTick(MinecraftServer server, ChaosManager chaosManager) {
        tickCounter++;

        // Process spawn queue every tick
        processSpawnQueue(server);

        // Process wave-based spawning
        waveManager.onServerTick(server, chaosManager);

        // Reset tick counter periodically (Legacy - Chaos-Decay wurde entfernt)
        if (tickCounter >= SPAWN_CHECK_INTERVAL) {
            tickCounter = 0;
            // NOTE: Chaos-Decay entfernt - Chaos wird nun pro Nacht via ChaosCheckManager berechnet
        }
    }

    public WaveManager getWaveManager() {
        return waveManager;
    }

    /**
     * Process queued spawn commands
     */
    private void processSpawnQueue(MinecraftServer server) {
        // Max. MAX_COMMANDS_PER_TICK pro Tick, Rest folgt in den nächsten Ticks (verhindert Lag-Spikes)
        SpawnCommand command;
        int processed = 0;
        while (processed < MAX_COMMANDS_PER_TICK && (command = spawnQueue.poll()) != null) {
            processed++;
            try {
                command.execute(server);
            } catch (Exception e) {
                ChaosMod.LOGGER.error("Error executing spawn command", e);
            }
        }
    }


    /**
     * Queue a creeper spawn
     */
    public void queueCreeperSpawn(String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = findSafeSpawnPosition(world, player.getBlockPos(), 5);

                // Spawn visual-only lightning
                LightningEntity lightning = EntityType.LIGHTNING_BOLT.create(world);
                if (lightning != null) {
                    lightning.refreshPositionAfterTeleport(Vec3d.ofBottomCenter(pos));
                    lightning.setCosmetic(true);
                    world.spawnEntity(lightning);
                }

                // Play creeper spawn sound
                SoundEffects.playCreeperSpawnSound(world, pos);

                // Spawn dramatic particles
                for (int i = 0; i < 30; i++) {
                    double offsetX = (RANDOM.nextDouble() - 0.5) * 3;
                    double offsetZ = (RANDOM.nextDouble() - 0.5) * 3;
                    double offsetY = RANDOM.nextDouble() * 2;

                    world.spawnParticles(ParticleTypes.EXPLOSION,
                        pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                        1, 0, 0, 0, 0);
                    world.spawnParticles(ParticleTypes.LARGE_SMOKE,
                        pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                        1, 0, 0.3, 0, 0.05);
                }

                CreeperEntity creeper = EntityType.CREEPER.create(world);
                if (creeper != null) {
                    creeper.refreshPositionAndAngles(pos, 0, 0);
                    creeper.initialize(world, world.getLocalDifficulty(pos), SpawnReason.COMMAND, null, null);
                    world.spawnEntity(creeper);
                    NightLogSummary.countSpawn();

                    player.sendMessage(Text.literal("§c§lA Creeper has been spawned by the chaos!"), false);
                    ChaosMod.LOGGER.debug("Spawned creeper near player {}", player.getName().getString());
                }
            }
        });
    }

    /**
     * Queue a lootbox spawn
     */
    public void queueLootboxSpawn(String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = findSafeSpawnPosition(world, player.getBlockPos(), 3);

                // Zeitlupe für alle Spieler beim Chaos-Drop
                com.chaosstream.util.SlowMotionEffect.trigger(server);

                // Play lootbox spawn sound
                SoundEffects.playLootboxSpawnSound(world, pos);

                // Spawn golden sparkle particles
                for (int i = 0; i < 50; i++) {
                    double offsetX = (RANDOM.nextDouble() - 0.5) * 2;
                    double offsetZ = (RANDOM.nextDouble() - 0.5) * 2;
                    double offsetY = RANDOM.nextDouble() * 3;

                    world.spawnParticles(ParticleTypes.END_ROD,
                        pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                        1, 0, 0.5, 0, 0.1);
                    world.spawnParticles(ParticleTypes.ENCHANT,
                        pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                        1, 0, 0.5, 0, 0.1);
                }

                // Firework explosion particles
                world.spawnParticles(ParticleTypes.FIREWORK,
                    pos.getX(), pos.getY() + 1, pos.getZ(),
                    20, 0.5, 0.5, 0.5, 0.15);

                // Spawn a chest with loot
                world.setBlockState(pos, net.minecraft.block.Blocks.CHEST.getDefaultState());

                // Add random loot
                if (world.getBlockEntity(pos) instanceof net.minecraft.block.entity.ChestBlockEntity chest) {
                    addRandomLoot(chest, world);
                }

                player.sendMessage(Text.literal("§e§lA Lootbox has appeared!"), false);
                ChaosMod.LOGGER.debug("Spawned lootbox for player {}", player.getName().getString());
            }
        });
    }

    /**
     * Queue a villager spawn with custom name
     */
    public void queueVillagerSpawn(String villagerName, String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = findSafeSpawnPosition(world, player.getBlockPos(), 3);

                // Play villager spawn sound
                SoundEffects.playVillagerSpawnSound(world, pos);

                // Spawn totem and happy villager particles
                for (int i = 0; i < 40; i++) {
                    double offsetX = (RANDOM.nextDouble() - 0.5) * 2;
                    double offsetZ = (RANDOM.nextDouble() - 0.5) * 2;
                    double offsetY = RANDOM.nextDouble() * 2;

                    world.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING,
                        pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                        1, 0, 0.5, 0, 0.1);
                    world.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
                        pos.getX() + offsetX, pos.getY() + offsetY, pos.getZ() + offsetZ,
                        1, 0, 0.3, 0, 0.05);
                }

                VillagerEntity villager = EntityType.VILLAGER.create(world);
                if (villager != null) {
                    villager.refreshPositionAndAngles(pos, 0, 0);
                    villager.initialize(world, world.getLocalDifficulty(pos), SpawnReason.COMMAND, null, null);
                    villager.setCustomName(Text.literal("§b" + villagerName));
                    villager.setCustomNameVisible(true);
                    world.spawnEntity(villager);
                    NightLogSummary.countOtherSpawn();

                    player.sendMessage(Text.literal("§b§l" + villagerName + " has joined as a villager!"), false);
                    ChaosMod.LOGGER.debug("Spawned villager '{}' for player {}", villagerName, player.getName().getString());
                }
            }
        });
    }

    /**
     * Queue a worker NPC spawn (new economy system)
     */
    public void queueWorkerSpawn(String viewerName, String className, String playerName) {
        queueWorkerSpawn(viewerName, className, playerName, null);
    }

    /**
     * Worker-Spawn mit Command-ID für Chat-Rückmeldung (MZ1, CommandResultManager).
     * @param commandId ID aus der Command-Datei (null = keine Rückmeldung)
     */
    public void queueWorkerSpawn(String viewerName, String className, String playerName, String commandId) {
        spawnQueue.add(workerSpawnCommand(viewerName, className, playerName, commandId, false));
    }

    /**
     * Lässt bei Tagesanbruch wartende Viewer nachrücken, solange Slots frei sind (MZ6).
     * Muss auf dem Server-Thread laufen.
     */
    public void spawnWaitingWorkers(MinecraftServer server) {
        com.chaosstream.npc.WorkerSpawnQueue waiting = com.chaosstream.npc.WorkerSpawnQueue.getInstance();
        int cap = ChaosSettingsManager.getInstance().getMaxActiveNpcs();
        while (!waiting.isEmpty() && com.chaosstream.npc.WorkerSpawnQueue.countOccupiedSlots(
                com.chaosstream.npc.NPCManager.getInstance().getAllWorkers()) < cap) {
            // Ohne Spieler kann nicht gespawnt werden → Schlange behalten
            if (server.getPlayerManager().getPlayerList().isEmpty()) return;
            com.chaosstream.npc.WorkerSpawnQueue.Entry entry = waiting.poll();
            workerSpawnCommand(entry.viewerName(), entry.className(), entry.playerName(), entry.commandId(), true).execute(server);
        }
    }

    private void announceQueuePosition(ServerPlayerEntity player, String viewerName, int position, String commandId) {
        String message = "Platz " + position + " – dein NPC kommt bei Tagesanbruch, sobald ein Slot frei ist.";
        com.chaosstream.viewer.CommandResultManager.getInstance()
            .queued(commandId, "spawn_worker", viewerName, message);
        player.sendMessage(Text.literal("§e⏳ " + viewerName + ": " + message), false);
        ChaosMod.LOGGER.debug("Viewer {} wartet auf Platz {}", viewerName, position);
    }

    private void reportSpawnFailure(String commandId, String viewerName, String reason, String message) {
        com.chaosstream.viewer.CommandResultManager.getInstance()
            .fail(commandId, "spawn_worker", viewerName, reason, message);
    }

    private SpawnCommand workerSpawnCommand(String viewerName, String className, String playerName,
                                            String commandId, boolean fromWaitingQueue) {
        return new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) {
                    ChaosMod.LOGGER.error("Worker spawn FAILED: No player found (playerName: '{}', viewerName: '{}')", playerName, viewerName);
                    reportSpawnFailure(commandId, viewerName, "no_player", "Gerade kein Spieler online - versuch es später.");
                    return;
                }

                ServerWorld world = player.getServerWorld();

                // Parse NPC-Klasse
                com.chaosstream.npc.NPCClass npcClass = com.chaosstream.npc.NPCClass.parseRole(className);

                if (npcClass == null) {
                    ChaosMod.LOGGER.warn("Ungültige NPC-Klasse: {}", className);
                    player.sendMessage(Text.literal("§c✗ Ungültige NPC-Klasse: " + className), false);
                    reportSpawnFailure(commandId, viewerName, "invalid_class", "Ungültige NPC-Klasse: " + className);
                    return;
                }

                // ⭐ Neue State-basierte Checks
                com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();

                // Check 1: Hat Viewer schon gejoint diesen Stream? (Permadeath)
                if (npcManager.hasJoinedThisStream(viewerName)) {
                    player.sendMessage(Text.literal("§c✗ " + viewerName + " hat bereits gejoint diesen Stream!"), false);
                    ChaosMod.LOGGER.debug("Viewer {} hat bereits gejoint diesen Stream (Permadeath), spawn rejected", viewerName);
                    reportSpawnFailure(commandId, viewerName, "already_joined", "Du bist diesen Stream schon beigetreten.");
                    return;
                }

                // Check 2: Ist Worker tot (DEAD)?
                com.chaosstream.npc.WorkerNPC existingWorker = npcManager.getWorkerByViewerName(viewerName);
                if (existingWorker != null && existingWorker.getState() == com.chaosstream.npc.WorkerNPC.WorkerState.DEAD) {
                    player.sendMessage(Text.literal("§c💀 " + viewerName + " ist gestorben! Muss warten bis nächster Stream."), false);
                    ChaosMod.LOGGER.debug("Viewer {} ist tot (DEAD), spawn rejected", viewerName);
                    reportSpawnFailure(commandId, viewerName, "npc_dead", "Dein NPC ist gestorben - nächster Stream!");
                    return;
                }

                // Check 3: Max. 1 aktiver NPC pro Viewer (auch wenn er auf Wiederbelebung wartet)
                if (existingWorker != null && existingWorker.getState() != com.chaosstream.npc.WorkerNPC.WorkerState.INACTIVE) {
                    player.sendMessage(Text.literal("§c✗ " + viewerName + " hat bereits einen NPC!"), false);
                    reportSpawnFailure(commandId, viewerName, "has_npc", "Du hast bereits einen NPC.");
                    return;
                }

                // Check 4: Gesamt-Cap erreicht (oder andere warten schon) → Warteschlange
                com.chaosstream.npc.WorkerSpawnQueue waiting = com.chaosstream.npc.WorkerSpawnQueue.getInstance();
                int cap = ChaosSettingsManager.getInstance().getMaxActiveNpcs();
                if (!fromWaitingQueue && (!waiting.isEmpty()
                        || com.chaosstream.npc.WorkerSpawnQueue.countOccupiedSlots(npcManager.getAllWorkers()) >= cap)) {
                    int position = waiting.enqueue(viewerName, className, playerName, commandId);
                    announceQueuePosition(player, viewerName, position, commandId);
                    return;
                }

                // ✅ Entweder neu oder INACTIVE → spawnWorker() handled beide Cases

                // Hole Village Core Position oder spawne beim Spieler
                VillageManager villageManager = ChaosMod.getVillageManager();
                BlockPos spawnPos;

                if (villageManager.hasVillageCore()) {
                    // Spawne in Core-Nähe (5-10 Blöcke entfernt)
                    BlockPos corePos = villageManager.getVillageCorePos();
                    int offsetX = RANDOM.nextInt(10) - 5;
                    int offsetZ = RANDOM.nextInt(10) - 5;
                    spawnPos = findSafeSpawnPosition(world, corePos.add(offsetX, 0, offsetZ), 3);
                    ChaosMod.LOGGER.debug("Worker spawn: Using Village Core position (Core: {}, Spawn: {})", corePos, spawnPos);
                } else {
                    // Kein Core - spawne beim Spieler
                    spawnPos = findSafeSpawnPosition(world, player.getBlockPos(), 3);
                    ChaosMod.LOGGER.warn("Worker spawn: No Village Core found! Spawning near player {} at {}", player.getName().getString(), spawnPos);
                }

                // Spawne Worker via NPCManager
                com.chaosstream.npc.WorkerNPC worker = npcManager.spawnWorker(world, spawnPos, viewerName, npcClass);

                if (worker != null) {
                    NightLogSummary.countOtherSpawn();
                    // Nachricht an Spieler
                    String message = String.format("§b✦ %s ist als %s%s §bangekommen! ✦",
                        viewerName,
                        npcClass.getColorCode(),
                        npcClass.getDisplayName());
                    player.sendMessage(Text.literal(message), false);
                    com.chaosstream.overlay.EventTicker.add("viewer", "👋",
                        viewerName + " ist als " + npcClass.getDisplayName() + " beigetreten");
                    com.chaosstream.viewer.CommandResultManager.getInstance().success(commandId, "spawn_worker",
                        viewerName, "Dein NPC ist als " + npcClass.getDisplayName() + " angekommen!");

                    ChaosMod.LOGGER.debug("Spawned worker '{}' (Class: {}) for viewer {} at {}",
                        viewerName, npcClass.getDisplayName(), viewerName, spawnPos);
                } else {
                    player.sendMessage(Text.literal("§c✗ Fehler beim Spawnen von " + viewerName + "!"), false);
                    ChaosMod.LOGGER.error("Failed to spawn worker for viewer {}", viewerName);
                    reportSpawnFailure(commandId, viewerName, "spawn_failed", "Dein NPC konnte nicht gespawnt werden.");
                }
            }
        };
    }

    /**
     * Queue TNT spawn
     */
    public void queueTNTSpawn(String playerName, int count, int fuseTicks) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                // MS2: max_tnt_count 0 = TNT aus (gilt auch fürs Glücksrad, das ohne FileWatcher spawnt)
                int maxTnt = com.chaosstream.safety.StreamSafetyConfig.get().maxTntCount;
                if (maxTnt <= 0) return;

                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                // MS3: Schutzschild – Bosskampf / niedrige HP zum Ausführungszeitpunkt
                String blocked = com.chaosstream.safety.StreamerShield.tntBlockReason(player);
                if (blocked != null) {
                    player.sendMessage(Text.literal("§7[Schutz] TNT abgefangen: " + blocked), true);
                    return;
                }

                ServerWorld world = player.getServerWorld();
                BlockPos playerPos = player.getBlockPos();

                // Play TNT sound
                SoundEffects.playTNTSound(world, playerPos);

                // Spawn TNT entities
                // MS2: Obergrenze aus chaos-safety.json (FileWatcher klemmt bereits, hier zur Sicherheit)
                int actualCount = Math.max(1, Math.min(count, maxTnt));
                for (int i = 0; i < actualCount; i++) {
                    BlockPos pos = findSafeSpawnPosition(world, playerPos.up(5), 2);

                    net.minecraft.entity.TntEntity tnt = new net.minecraft.entity.TntEntity(world,
                        pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, player);
                    tnt.setFuse(fuseTicks);
                    tnt.addCommandTag(com.chaosstream.safety.StreamerShield.VIEWER_TNT_TAG); // MS3
                    world.spawnEntity(tnt);
                    NightLogSummary.countOtherSpawn();

                    // Smoke particles
                    world.spawnParticles(ParticleTypes.SMOKE,
                        pos.getX(), pos.getY(), pos.getZ(),
                        10, 0.5, 0.5, 0.5, 0.02);
                }

                player.sendMessage(Text.literal("§c§lTNT incoming from the chaos!"), false);
                ChaosMod.LOGGER.debug("Spawned {} TNT near player {}", actualCount, player.getName().getString());
            }
        });
    }

    /**
     * Queue random teleport
     */
    public void queueRandomTeleport(String playerName, int radius) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos currentPos = player.getBlockPos();

                // MS3: sichere Zielsuche (kein Lava/Wasser/Ozean/Luft, Weltgrenze, kein Netherdach)
                int safeRadius = Math.max(com.chaosstream.safety.StreamSafetyConfig.get().minTeleportRadius,
                    Math.min(radius, com.chaosstream.safety.StreamSafetyConfig.get().maxTeleportRadius));
                BlockPos newPos = com.chaosstream.safety.StreamerShield.findSafeTeleportTarget(world, currentPos, safeRadius);
                if (newPos == null) {
                    player.sendMessage(Text.literal("§7[Schutz] Teleport abgebrochen - kein sicherer Zielort gefunden."), true);
                    return;
                }

                // Play teleport sound at old position
                SoundEffects.playTeleportSound(world, currentPos);

                // Teleport player
                player.teleport(world, newPos.getX() + 0.5, newPos.getY(), newPos.getZ() + 0.5,
                    player.getYaw(), player.getPitch());
                player.fallDistance = 0;
                com.chaosstream.safety.StreamerShield.activate(player); // MS3: 3 s Schutz am Ziel

                // Play teleport sound at new position
                SoundEffects.playTeleportSound(world, newPos);

                // Particle effects at both locations
                world.spawnParticles(ParticleTypes.PORTAL,
                    currentPos.getX(), currentPos.getY() + 1, currentPos.getZ(),
                    50, 0.5, 1, 0.5, 0.5);
                world.spawnParticles(ParticleTypes.PORTAL,
                    newPos.getX(), newPos.getY() + 1, newPos.getZ(),
                    50, 0.5, 1, 0.5, 0.5);

                player.sendMessage(Text.literal("§5§lYou've been teleported by the chaos!"), false);
                ChaosMod.LOGGER.debug("Teleported player {} to {}", player.getName().getString(), newPos);
            }
        });
    }

    /**
     * Queue weather change
     */
    public void queueWeatherChange(String weatherType) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                for (ServerWorld world : server.getWorlds()) {
                    if (world.getRegistryKey() != ServerWorld.OVERWORLD) continue;

                    List<ServerPlayerEntity> players = world.getPlayers();
                    if (players.isEmpty()) continue;

                    // Play weather change sound
                    SoundEffects.playWeatherChangeSound(world, players);

                    switch (weatherType.toLowerCase()) {
                        case "clear":
                            world.setWeather(6000, 0, false, false);
                            for (ServerPlayerEntity player : players) {
                                player.sendMessage(Text.literal("§e§lThe chaos has cleared the skies!"), false);
                            }
                            break;
                        case "rain":
                            world.setWeather(0, 6000, true, false);
                            for (ServerPlayerEntity player : players) {
                                player.sendMessage(Text.literal("§9§lThe chaos brings rain!"), false);
                            }
                            break;
                        case "thunder":
                            world.setWeather(0, 6000, true, true);
                            for (ServerPlayerEntity player : players) {
                                player.sendMessage(Text.literal("§c§lThe chaos summons a thunderstorm!"), false);
                            }
                            break;
                    }

                    ChaosMod.LOGGER.debug("Weather changed to: {}", weatherType);
                }
            }
        });
    }

    /**
     * Queue lightning strike at player position
     */
    public void queueLightningStrike(String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = player.getBlockPos();

                // Spawn visual-only lightning
                LightningEntity lightning = EntityType.LIGHTNING_BOLT.create(world);
                if (lightning != null) {
                    lightning.refreshPositionAfterTeleport(Vec3d.ofBottomCenter(pos));
                    lightning.setCosmetic(true);
                    world.spawnEntity(lightning);
                }

                // Play lightning sound
                SoundEffects.playLightningSound(world, pos);

                // Explosion particles
                world.spawnParticles(ParticleTypes.EXPLOSION_EMITTER,
                    pos.getX(), pos.getY(), pos.getZ(),
                    1, 0, 0, 0, 0);

                player.sendMessage(Text.literal("§e§lThe chaos strikes with lightning!"), false);
                ChaosMod.LOGGER.debug("Lightning struck at player {}", player.getName().getString());
            }
        });
    }

    /**
     * Queue helper mob spawn (Iron Golem or Wolf)
     */
    public void queueHelperSpawn(String helperType, String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = findSafeSpawnPosition(world, player.getBlockPos(), 3);

                // Play helper spawn sound
                SoundEffects.playHelperSpawnSound(world, pos);

                // Spawn helper based on type
                EntityType<?> helperEntityType = helperType.equalsIgnoreCase("wolf") ?
                    EntityType.WOLF : EntityType.IRON_GOLEM;

                var helper = helperEntityType.create(world);
                if (helper != null) {
                    helper.refreshPositionAndAngles(pos, 0, 0);

                    // Make wolf tamed if it's a wolf
                    if (helper instanceof net.minecraft.entity.passive.WolfEntity wolf) {
                        wolf.setOwner(player);
                        wolf.setTamed(true);
                    }

                    world.spawnEntity(helper);
                    NightLogSummary.countOtherSpawn();

                    // Friendly particles
                    world.spawnParticles(ParticleTypes.HEART,
                        pos.getX(), pos.getY() + 1, pos.getZ(),
                        15, 0.5, 0.5, 0.5, 0.1);
                    world.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
                        pos.getX(), pos.getY() + 1, pos.getZ(),
                        20, 0.5, 0.5, 0.5, 0.05);

                    player.sendMessage(Text.literal("§a§lA " + helperType + " has come to help!"), false);
                    ChaosMod.LOGGER.debug("Spawned {} helper for player {}", helperType, player.getName().getString());
                }
            }
        });
    }

    /**
     * Queue buff effect
     */
    public void queueBuffEffect(String effectType, String playerName, int duration, int amplifier) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = player.getBlockPos();

                // Play buff sound
                SoundEffects.playBuffSound(world, pos);

                // Apply effect
                net.minecraft.entity.effect.StatusEffect effect = null;
                String effectName = "";

                switch (effectType.toLowerCase()) {
                    case "speed":
                        effect = net.minecraft.entity.effect.StatusEffects.SPEED;
                        effectName = "Speed";
                        break;
                    case "regeneration":
                        effect = net.minecraft.entity.effect.StatusEffects.REGENERATION;
                        effectName = "Regeneration";
                        break;
                    case "resistance":
                        effect = net.minecraft.entity.effect.StatusEffects.RESISTANCE;
                        effectName = "Resistance";
                        break;
                    case "strength":
                        effect = net.minecraft.entity.effect.StatusEffects.STRENGTH;
                        effectName = "Strength";
                        break;
                    case "jump":
                        effect = net.minecraft.entity.effect.StatusEffects.JUMP_BOOST;
                        effectName = "Jump Boost";
                        break;
                }

                if (effect != null) {
                    player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
                        effect, duration * 20, amplifier));

                    // Magical particles
                    world.spawnParticles(ParticleTypes.ENCHANT,
                        pos.getX(), pos.getY() + 1, pos.getZ(),
                        30, 0.5, 1, 0.5, 0.5);
                    world.spawnParticles(ParticleTypes.END_ROD,
                        pos.getX(), pos.getY() + 1, pos.getZ(),
                        15, 0.5, 1, 0.5, 0.1);

                    player.sendMessage(Text.literal("§a§l" + effectName + " granted by the chaos!"), false);
                    ChaosMod.LOGGER.debug("Applied {} buff to player {}", effectName, player.getName().getString());
                }
            }
        });
    }

    /**
     * Queue food spawn
     */
    public void queueFoodSpawn(String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = player.getBlockPos();

                // Random food items
                ItemStack[] foods = {
                    new ItemStack(Items.COOKED_BEEF, 5 + RANDOM.nextInt(5)),
                    new ItemStack(Items.GOLDEN_CARROT, 3 + RANDOM.nextInt(3)),
                    new ItemStack(Items.COOKED_PORKCHOP, 5 + RANDOM.nextInt(5)),
                    new ItemStack(Items.BREAD, 8 + RANDOM.nextInt(8))
                };

                ItemStack selectedFood = foods[RANDOM.nextInt(foods.length)];
                player.giveItemStack(selectedFood);

                // Sparkle particles
                world.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
                    pos.getX(), pos.getY() + 1, pos.getZ(),
                    20, 0.5, 0.5, 0.5, 0.1);

                player.sendMessage(Text.literal("§a§lFood has appeared in your inventory!"), false);
                ChaosMod.LOGGER.debug("Gave food to player {}", player.getName().getString());
            }
        });
    }

    /**
     * Queue player heal
     */
    public void queueHealPlayer(String playerName) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                ServerPlayerEntity player = getPlayer(server, playerName);
                if (player == null) return;

                ServerWorld world = player.getServerWorld();
                BlockPos pos = player.getBlockPos();

                // Play heal sound
                SoundEffects.playHealSound(world, pos);

                // Heal player
                player.setHealth(player.getMaxHealth());
                player.getHungerManager().setFoodLevel(20);

                // Healing particles
                world.spawnParticles(ParticleTypes.HEART,
                    pos.getX(), pos.getY() + 1, pos.getZ(),
                    30, 0.5, 1, 0.5, 0.1);
                world.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING,
                    pos.getX(), pos.getY() + 1, pos.getZ(),
                    20, 0.5, 1, 0.5, 0.2);

                player.sendMessage(Text.literal("§a§lYou've been healed by the chaos!"), false);
                ChaosMod.LOGGER.debug("Healed player {}", player.getName().getString());
            }
        });
    }

    /**
     * Find a safe spawn position near the target position
     */
    private BlockPos findSafeSpawnPosition(ServerWorld world, BlockPos target, int radius) {
        for (int attempt = 0; attempt < 10; attempt++) {
            int x = target.getX() + RANDOM.nextInt(radius * 2) - radius;
            int z = target.getZ() + RANDOM.nextInt(radius * 2) - radius;
            int y = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

            BlockPos pos = new BlockPos(x, y, z);
            if (world.getBlockState(pos).isAir() || world.getBlockState(pos).isReplaceable()) {
                return pos;
            }
        }
        return target.up();
    }

    /**
     * Get a player by name, or return first player if name is null
     */
    private ServerPlayerEntity getPlayer(MinecraftServer server, String playerName) {
        if (playerName != null && !playerName.isEmpty()) {
            return server.getPlayerManager().getPlayer(playerName);
        }

        // Get first available player
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        return players.isEmpty() ? null : players.get(0);
    }

    /**
     * Add random loot to a chest
     */
    private void addRandomLoot(net.minecraft.block.entity.ChestBlockEntity chest, ServerWorld world) {
        // Simple random loot (you can make this more sophisticated)
        List<ItemStack> loot = Arrays.asList(
            new ItemStack(Items.DIAMOND, 1 + RANDOM.nextInt(3)),
            new ItemStack(Items.EMERALD, 1 + RANDOM.nextInt(5)),
            new ItemStack(Items.GOLDEN_APPLE, 1 + RANDOM.nextInt(2)),
            new ItemStack(Items.ENCHANTED_BOOK, 1),
            new ItemStack(Items.ENDER_PEARL, 1 + RANDOM.nextInt(4))
        );

        // Shuffle and add 2-4 items
        Collections.shuffle(loot);
        int itemCount = 2 + RANDOM.nextInt(3);

        for (int i = 0; i < Math.min(itemCount, loot.size()); i++) {
            chest.setStack(RANDOM.nextInt(27), loot.get(i));
        }
    }

    // ===== VIEWER EVENT COMMANDS =====

    /**
     * Queue Viewer-Surprise: Glücksrad-Event
     * @param viewerName Name des Viewers der das Event ausgelöst hat
     */
    public void queueSurpriseEvent(String viewerName) {
        queueSurpriseEvent(viewerName, null);
    }

    /** Glücksrad mit Rückmeldung (MZ1) */
    public void queueSurpriseEvent(String viewerName, String commandId) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                com.chaosstream.viewer.SurpriseEventManager.getInstance().triggerSurprise(viewerName, server);
                com.chaosstream.viewer.CommandResultManager.getInstance().success(commandId, "viewer_surprise", viewerName, "Das Gluecksrad dreht sich!");
            }
        });
    }

    /**
     * Queue Viewer-Support: Temporärer Iron Golem
     * @param viewerName Name des Viewers der das Event ausgelöst hat
     */
    public void queueSupportGolem(String viewerName) {
        queueSupportGolem(viewerName, null);
    }

    /** Support-Golem mit Rückmeldung (MZ1) */
    public void queueSupportGolem(String viewerName, String commandId) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                if (server.getPlayerManager().getPlayerList().isEmpty()) {
                    com.chaosstream.viewer.CommandResultManager.getInstance().fail(commandId, "viewer_support", viewerName, "no_player", "Kein Spieler online - Golem nicht gespawnt.");
                    return;
                }
                com.chaosstream.viewer.TemporaryEntityManager.getInstance().spawnTemporaryGolem(viewerName, server);
                com.chaosstream.viewer.CommandResultManager.getInstance().success(commandId, "viewer_support", viewerName, "Dein Eisengolem ist unterwegs!");
            }
        });
    }

    /**
     * Queue Viewer-Push: Stat-Boost für einen NPC
     * @param viewerName Name des Viewers der das Event ausgelöst hat
     * @param npcName Name des NPCs der geboostet werden soll
     */
    public void queuePushBoost(String viewerName, String npcName) {
        queuePushBoost(viewerName, npcName, null);
    }

    /** Push-Boost mit Rückmeldung (MZ1) */
    public void queuePushBoost(String viewerName, String npcName, String commandId) {
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                boolean success = com.chaosstream.viewer.BoostManager.getInstance().applyBoost(npcName, viewerName, server);
                if (success) {
                    com.chaosstream.viewer.CommandResultManager.getInstance().success(commandId, "viewer_push", viewerName, npcName + " wurde geboostet!");
                } else {
                    com.chaosstream.viewer.CommandResultManager.getInstance().fail(commandId, "viewer_push", viewerName, "push_failed",
                        "NPC " + npcName + " nicht gefunden oder bereits geboostet.");
                    // Broadcast Error
                    for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                        player.sendMessage(Text.literal("§c[Push] NPC " + npcName + " nicht gefunden oder bereits geboostet!"), false);
                    }
                }
            }
        });
    }

    /**
     * Queue Expedition-Volunteer: Trägt den Viewer für die heutige Expedition in den Freiwilligen-Pool ein
     * @param viewerName Name des Viewers der sich per !expedition gemeldet hat
     */
    public void queueExpeditionVolunteer(String viewerName) {
        queueExpeditionVolunteer(viewerName, null);
    }

    /** Expedition-Volunteer mit Rückmeldung (MZ1) */
    public void queueExpeditionVolunteer(String viewerName, String commandId) {
        final com.chaosstream.viewer.CommandResultManager results = com.chaosstream.viewer.CommandResultManager.getInstance();
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                com.chaosstream.npc.WorkerNPC worker =
                    com.chaosstream.npc.NPCManager.getInstance().getWorkerByViewerName(viewerName);

                if (worker == null) {
                    ChaosMod.LOGGER.warn("Expedition-Volunteer: kein aktiver NPC für Viewer {}", viewerName);
                    results.fail(commandId, "expedition_volunteer", viewerName, "no_npc", "Du hast keinen NPC - erst !spawn.");
                    return;
                }

                boolean added = com.chaosstream.npc.expedition.ExpeditionManager.getInstance()
                    .addVolunteer(worker.getViewerName(), worker.getUuid(),
                        worker.getState() == com.chaosstream.npc.WorkerNPC.WorkerState.ACTIVE);

                if (added) {
                    ChaosMod.LOGGER.debug("{} ist jetzt Expeditions-Freiwilliger", viewerName);
                    results.success(commandId, "expedition_volunteer", viewerName,
                        "Du bist als Freiwilliger fuer die heutige Expedition eingetragen!");
                } else {
                    results.fail(commandId, "expedition_volunteer", viewerName, "not_added",
                        "Anmeldung nicht moeglich (schon eingetragen oder Expedition laeuft).");
                }
            }
        });
    }

    /**
     * Queue Viewer-Revive: Sofort-Wiederbelebung eines NPCs
     * @param viewerName Name des Viewers der das Event ausgelöst hat
     * @param npcName Name des NPCs der wiederbelebt werden soll
     */
    public void queueViewerRevive(String viewerName, String npcName) {
        queueViewerRevive(viewerName, npcName, null);
    }

    /** Viewer-Revive mit Rückmeldung (MZ1) */
    public void queueViewerRevive(String viewerName, String npcName, String commandId) {
        final com.chaosstream.viewer.CommandResultManager results = com.chaosstream.viewer.CommandResultManager.getInstance();
        spawnQueue.add(new SpawnCommand() {
            @Override
            public void execute(MinecraftServer server) {
                com.chaosstream.revival.RevivalManager revivalManager = com.chaosstream.revival.RevivalManager.getInstance();

                // Prüfe ob NPC in Queue
                if (!revivalManager.isInQueue(npcName)) {
                    ChaosMod.LOGGER.warn("Viewer Revive: NPC {} nicht in Revival-Queue", npcName);
                    // Broadcast Error
                    for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                        player.sendMessage(Text.literal("§c[Revive] NPC " + npcName + " nicht gefunden!"), false);
                    }
                    results.fail(commandId, "viewer_revive", viewerName, "not_in_queue",
                        "NPC " + npcName + " wartet nicht auf Wiederbelebung.");
                    return;
                }

                // Führe Instant-Revive aus
                boolean success = revivalManager.instantRevive(npcName, server);

                if (success) {
                    // Log Event für UI
                    com.chaosstream.viewer.ViewerEventManager.getInstance().logRevive(viewerName, npcName);
                    results.success(commandId, "viewer_revive", viewerName, npcName + " wurde wiederbelebt!");

                    // Broadcast Erfolg
                    for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                        player.sendMessage(Text.literal("§a§l[REVIVE] §r" + viewerName + " §ahat §e" + npcName + " §awiederbelebt!"), false);
                    }
                } else {
                    ChaosMod.LOGGER.error("Viewer Revive: Instant-Revive fehlgeschlagen für {}", npcName);
                    results.fail(commandId, "viewer_revive", viewerName, "revive_failed", "Wiederbelebung fehlgeschlagen.");
                }
            }
        });
    }

    /**
     * Interface for queued spawn commands
     */
    private interface SpawnCommand {
        void execute(MinecraftServer server);
    }
}
