package com.chaosstream.viewer;

import com.chaosstream.GameContext;
import com.chaosstream.ChaosMod;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.SurpriseAnimationPacket;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.*;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Manager für Überraschungs-Events (Glücksrad)
 */
public class SurpriseEventManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-surprise");
    private static final Random RANDOM = new Random();

    // Animation-Dauer in Ticks (3 Sekunden)
    private static final int ANIMATION_DURATION_TICKS = 60;

    // Pending Events (warten auf Animation-Ende)
    private final Map<String, PendingSurprise> pendingEvents = new HashMap<>();

    public enum SurpriseType {
        // Positive
        RESOURCES(30, "Ressourcen", 0xFF44FF44),      // Grün
        LOOTBOX(15, "Lootbox", 0xFFFFDD00),           // Gold
        // Neutral/Spektakulär
        LIGHTNING(10, "Blitzschlag!", 0xFF00FFFF),    // Cyan
        TELEPORT(10, "Teleport!", 0xFF9900FF),        // Lila
        // Negativ
        MOB_WAVE(15, "Monster-Welle", 0xFFFF4444),    // Rot
        TNT(8, "TNT!", 0xFFFF8800),                   // Orange
        SLOWNESS(6, "Verlangsamung", 0xFF666666),     // Grau
        BLINDNESS(6, "Blindheit", 0xFF111111);        // Dunkel

        public final int weight;
        public final String displayName;
        public final int color;

        SurpriseType(int weight, String displayName, int color) {
            this.weight = weight;
            this.displayName = displayName;
            this.color = color;
        }
    }

    private static class PendingSurprise {
        final String viewerName;
        final SurpriseType result;
        final long executeAtTick;

        PendingSurprise(String viewerName, SurpriseType result, long executeAtTick) {
            this.viewerName = viewerName;
            this.result = result;
            this.executeAtTick = executeAtTick;
        }
    }

    private SurpriseEventManager() {}

    public static SurpriseEventManager getInstance() {
        return GameContext.get(SurpriseEventManager.class, SurpriseEventManager::new);
    }

    /**
     * Startet ein Überraschungs-Event
     * @param viewerName Name des Viewers
     * @param server MinecraftServer
     */
    public void triggerSurprise(String viewerName, MinecraftServer server) {
        // Würfle Ergebnis
        SurpriseType result = rollSurprise();
        long seed = RANDOM.nextLong();

        LOGGER.info("Surprise Event: {} -> {} (Seed: {})", viewerName, result.name(), seed);

        // Sende Animation-Packet an alle Clients
        SurpriseAnimationPacket packet = new SurpriseAnimationPacket(viewerName, result.ordinal(), seed);
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = new PacketByteBuf(io.netty.buffer.Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, SurpriseAnimationPacket.ID, buf);
        }

        // Registriere für verzögerte Ausführung (nach Animation)
        long executeAt = server.getTicks() + ANIMATION_DURATION_TICKS;
        pendingEvents.put(viewerName + "_" + System.currentTimeMillis(), new PendingSurprise(viewerName, result, executeAt));
    }

    /**
     * Tick-Methode - prüft auf auszuführende Events
     */
    public void tick(MinecraftServer server) {
        long currentTick = server.getTicks();
        Iterator<Map.Entry<String, PendingSurprise>> it = pendingEvents.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<String, PendingSurprise> entry = it.next();
            PendingSurprise pending = entry.getValue();

            if (currentTick >= pending.executeAtTick) {
                // Execute Event
                executeSurprise(pending.viewerName, pending.result, server);
                it.remove();
            }
        }
    }

    /**
     * Würfelt ein Überraschungs-Ergebnis (gewichtet)
     */
    private SurpriseType rollSurprise() {
        int totalWeight = 0;
        for (SurpriseType type : SurpriseType.values()) {
            totalWeight += type.weight;
        }

        int roll = RANDOM.nextInt(totalWeight);
        int cumulative = 0;

        for (SurpriseType type : SurpriseType.values()) {
            cumulative += type.weight;
            if (roll < cumulative) {
                return type;
            }
        }

        return SurpriseType.RESOURCES; // Fallback
    }

    /**
     * Führt das Überraschungs-Event aus
     */
    private void executeSurprise(String viewerName, SurpriseType type, MinecraftServer server) {
        ServerPlayerEntity player = getFirstPlayer(server);
        if (player == null) {
            LOGGER.warn("Kein Spieler online für Surprise-Event!");
            return;
        }

        ServerWorld world = player.getServerWorld();
        BlockPos playerPos = player.getBlockPos();

        String extraInfo = "";
        switch (type) {
            case RESOURCES -> extraInfo = executeResources(viewerName, world, playerPos, server);
            case MOB_WAVE -> executeMobWave(viewerName, world, playerPos, server);
            case TNT -> executeTNT(viewerName, world, playerPos, server);
            case LOOTBOX -> executeLootbox(viewerName, world, playerPos, server);
            case LIGHTNING -> executeLightning(viewerName, world, playerPos, server, player);
            case TELEPORT -> extraInfo = executeTeleport(viewerName, world, playerPos, server, player);
            case SLOWNESS -> executeSlowness(viewerName, server, player);
            case BLINDNESS -> executeBlindness(viewerName, server, player);
        }

        // Log Event
        ViewerEventManager.getInstance().logSurprise(viewerName, type.displayName);

        // Broadcast mit Details
        String message = "§6§l[ÜBERRASCHUNG] §r" + viewerName + " §6-> §e" + type.displayName;
        if (!extraInfo.isEmpty()) {
            message += " §7(" + extraInfo + ")";
        }
        message += "§6!";

        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            p.sendMessage(Text.literal(message), false);
        }
    }

    /**
     * Event: Ressourcen (+50 zufällige)
     * @return Info-String für Chat-Nachricht
     */
    private String executeResources(String viewerName, ServerWorld world, BlockPos pos, MinecraftServer server) {
        ResourceType[] types = ResourceType.values();
        ResourceType randomType = types[RANDOM.nextInt(types.length)];
        int amount = 50;

        ResourceManager.getInstance().addResource(randomType, amount);

        // Partikel
        world.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            30, 1.0, 1.0, 1.0, 0.1);

        // Sound
        world.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        LOGGER.info("Surprise Resources: +{} {}", amount, randomType.name());

        return "+" + amount + " " + randomType.getDisplayName();
    }

    /**
     * Event: Mini-Mob-Wave (5-10 Mobs)
     */
    private void executeMobWave(String viewerName, ServerWorld world, BlockPos playerPos, MinecraftServer server) {
        int mobCount = 5 + RANDOM.nextInt(6); // 5-10

        EntityType<?>[] mobTypes = {
            EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.CREEPER
        };

        for (int i = 0; i < mobCount; i++) {
            EntityType<?> mobType = mobTypes[RANDOM.nextInt(mobTypes.length)];
            BlockPos spawnPos = findSpawnPos(world, playerPos, 10, 20);

            try {
                var mob = mobType.create(world);
                if (mob instanceof HostileEntity hostile) {
                    hostile.refreshPositionAndAngles(spawnPos, RANDOM.nextFloat() * 360, 0);
                    hostile.initialize(world, world.getLocalDifficulty(spawnPos), SpawnReason.COMMAND, null, null);

                    // TD-Goals: greifen Worker/Spieler an (vorher: reine Vanilla-KI die NPCs ignorierte)
                    com.chaosstream.SpawnUtils.addTowerDefenseGoals(hostile);

                    world.spawnEntity(hostile);
                    com.chaosstream.NightLogSummary.countSpawn();

                    // Spawn-Partikel
                    world.spawnParticles(ParticleTypes.SMOKE,
                        spawnPos.getX() + 0.5, spawnPos.getY() + 0.5, spawnPos.getZ() + 0.5,
                        10, 0.3, 0.5, 0.3, 0.05);
                }
            } catch (Exception e) {
                LOGGER.error("Fehler beim Spawnen von Mob", e);
            }
        }

        // Sound: Raid-Horn
        world.playSound(null, playerPos, SoundEvents.EVENT_RAID_HORN.value(), SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(1.0f), 1.2f);

        LOGGER.info("Surprise Mob-Wave: {} Mobs gespawnt", mobCount);
    }

    /**
     * Event: TNT bei Spieler
     */
    private void executeTNT(String viewerName, ServerWorld world, BlockPos playerPos, MinecraftServer server) {
        // TNT 3 Blöcke über dem Spieler
        BlockPos tntPos = playerPos.up(3);

        TntEntity tnt = new TntEntity(world, tntPos.getX() + 0.5, tntPos.getY(), tntPos.getZ() + 0.5, null);
        tnt.setFuse(60); // 3 Sekunden
        world.spawnEntity(tnt);

        // Partikel + Sound
        world.spawnParticles(ParticleTypes.FLAME,
            tntPos.getX() + 0.5, tntPos.getY() + 0.5, tntPos.getZ() + 0.5,
            20, 0.5, 0.5, 0.5, 0.1);
        world.playSound(null, tntPos, SoundEvents.ENTITY_TNT_PRIMED, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        LOGGER.info("Surprise TNT gespawnt bei {}", tntPos);
    }

    /**
     * Event: Lootbox bei Spieler
     */
    private void executeLootbox(String viewerName, ServerWorld world, BlockPos playerPos, MinecraftServer server) {
        // Finde sichere Position
        BlockPos chestPos = playerPos.offset(world.getRandom().nextBetween(0, 1) == 0 ?
            net.minecraft.util.math.Direction.NORTH : net.minecraft.util.math.Direction.SOUTH, 2);

        // Platziere Truhe
        world.setBlockState(chestPos, Blocks.CHEST.getDefaultState());

        // Fülle mit Loot
        if (world.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            // Zufälliger Loot
            List<ItemStack> loot = generateLoot();
            for (int i = 0; i < loot.size(); i++) {
                chest.setStack(RANDOM.nextInt(27), loot.get(i));
            }
        }

        // Partikel + Sound
        world.spawnParticles(ParticleTypes.END_ROD,
            chestPos.getX() + 0.5, chestPos.getY() + 1.0, chestPos.getZ() + 0.5,
            30, 0.5, 1.0, 0.5, 0.1);
        world.playSound(null, chestPos, SoundEvents.BLOCK_ENDER_CHEST_OPEN, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        LOGGER.info("Surprise Lootbox gespawnt bei {}", chestPos);
    }

    /**
     * Generiert zufälligen Loot für Lootbox
     */
    private List<ItemStack> generateLoot() {
        List<ItemStack> loot = new ArrayList<>();

        // Garantierter Loot
        loot.add(new ItemStack(Items.DIAMOND, 1 + RANDOM.nextInt(3)));
        loot.add(new ItemStack(Items.GOLD_INGOT, 3 + RANDOM.nextInt(5)));
        loot.add(new ItemStack(Items.IRON_INGOT, 5 + RANDOM.nextInt(10)));

        // Bonus-Loot (50% Chance)
        if (RANDOM.nextBoolean()) {
            loot.add(new ItemStack(Items.EMERALD, 2 + RANDOM.nextInt(4)));
        }
        if (RANDOM.nextBoolean()) {
            loot.add(new ItemStack(Items.ENDER_PEARL, 1 + RANDOM.nextInt(3)));
        }
        if (RANDOM.nextBoolean()) {
            loot.add(new ItemStack(Items.GOLDEN_APPLE, 1));
        }

        return loot;
    }

    /**
     * Findet eine Spawn-Position im Umkreis
     */
    private BlockPos findSpawnPos(ServerWorld world, BlockPos center, int minRadius, int maxRadius) {
        for (int attempts = 0; attempts < 10; attempts++) {
            int radius = minRadius + RANDOM.nextInt(maxRadius - minRadius + 1);
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            int x = center.getX() + (int)(Math.cos(angle) * radius);
            int z = center.getZ() + (int)(Math.sin(angle) * radius);
            int y = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);

            BlockPos pos = new BlockPos(x, y, z);
            if (world.getBlockState(pos.down()).isSolidBlock(world, pos.down())) {
                return pos;
            }
        }
        return center;
    }

    /**
     * Gibt ersten Spieler zurück
     */
    private ServerPlayerEntity getFirstPlayer(MinecraftServer server) {
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        return players.isEmpty() ? null : players.get(0);
    }

    /**
     * Event: Blitzschlag (spektakulär, kein Schaden)
     */
    private void executeLightning(String viewerName, ServerWorld world, BlockPos playerPos, MinecraftServer server, ServerPlayerEntity player) {
        // 3-5 Blitze um den Spieler herum
        int lightningCount = 3 + RANDOM.nextInt(3);

        for (int i = 0; i < lightningCount; i++) {
            BlockPos strikePos = findSpawnPos(world, playerPos, 3, 8);

            // Spawn Lightning Entity (cosmetic = true → kein Schaden)
            var lightning = EntityType.LIGHTNING_BOLT.create(world);
            if (lightning != null) {
                lightning.refreshPositionAfterTeleport(strikePos.getX() + 0.5, strikePos.getY(), strikePos.getZ() + 0.5);
                lightning.setCosmetic(true); // Kein Schaden!
                world.spawnEntity(lightning);
            }
        }

        // Extra Partikel für Dramatik
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,
            playerPos.getX() + 0.5, playerPos.getY() + 2.0, playerPos.getZ() + 0.5,
            50, 3.0, 2.0, 3.0, 0.1);

        LOGGER.info("Surprise Lightning: {} Blitze bei {}", lightningCount, playerPos);
    }

    /**
     * Event: Zufälliger Teleport (10-30 Blöcke)
     * @return Info-String mit neuer Position
     */
    private String executeTeleport(String viewerName, ServerWorld world, BlockPos playerPos, MinecraftServer server, ServerPlayerEntity player) {
        // Zufällige Richtung und Distanz
        int distance = 10 + RANDOM.nextInt(21); // 10-30 Blöcke
        double angle = RANDOM.nextDouble() * Math.PI * 2;

        int newX = playerPos.getX() + (int)(Math.cos(angle) * distance);
        int newZ = playerPos.getZ() + (int)(Math.sin(angle) * distance);
        int newY = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, newX, newZ);

        // Partikel am alten Standort
        world.spawnParticles(ParticleTypes.PORTAL,
            playerPos.getX() + 0.5, playerPos.getY() + 1.0, playerPos.getZ() + 0.5,
            50, 0.5, 1.0, 0.5, 0.5);

        // Sound
        world.playSound(null, playerPos, SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        // Teleport
        player.teleport(newX + 0.5, newY, newZ + 0.5);

        // Partikel am neuen Standort
        world.spawnParticles(ParticleTypes.REVERSE_PORTAL,
            newX + 0.5, newY + 1.0, newZ + 0.5,
            50, 0.5, 1.0, 0.5, 0.5);

        // Sound am neuen Standort
        world.playSound(null, new BlockPos(newX, newY, newZ), SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 1.2f);

        LOGGER.info("Surprise Teleport: {} Blöcke zu {},{},{}", distance, newX, newY, newZ);

        return distance + " Blöcke";
    }

    /**
     * Event: Slowness-Effekt (10 Sekunden)
     */
    private void executeSlowness(String viewerName, MinecraftServer server, ServerPlayerEntity player) {
        // Slowness II für 10 Sekunden (200 Ticks)
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 200, 1, false, true, true));

        // Partikel
        ServerWorld world = player.getServerWorld();
        world.spawnParticles(ParticleTypes.SMOKE,
            player.getX(), player.getY() + 1.0, player.getZ(),
            30, 0.5, 1.0, 0.5, 0.05);

        // Sound
        world.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE, SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(0.5f), 0.5f);

        LOGGER.info("Surprise Slowness: 10s Slowness II auf Spieler");
    }

    /**
     * Event: Blindness-Effekt (5 Sekunden)
     */
    private void executeBlindness(String viewerName, MinecraftServer server, ServerPlayerEntity player) {
        // Blindness für 5 Sekunden (100 Ticks)
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 100, 0, false, true, true));

        // Partikel (dunkle Wolke)
        ServerWorld world = player.getServerWorld();
        world.spawnParticles(ParticleTypes.LARGE_SMOKE,
            player.getX(), player.getY() + 1.5, player.getZ(),
            40, 0.8, 0.5, 0.8, 0.02);

        // Sound (unheimlich)
        world.playSound(null, player.getBlockPos(), SoundEvents.AMBIENT_CAVE.value(), SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 0.5f);

        LOGGER.info("Surprise Blindness: 5s Blindness auf Spieler");
    }
}
