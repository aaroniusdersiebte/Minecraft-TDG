package com.chaosstream.viewer;

import com.chaosstream.ChaosMod;
import com.chaosstream.GameContext;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.util.SoundMix;
import com.google.gson.JsonObject;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.WolfEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTask;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * MZ7: eigene Effekte für Stream-Events ({@code stream_event}).
 * Sub = Versorgungskiste, Gift-Sub = Feuerwerk + Dorf-Buff, Raid = verbündete Kämpfer.
 * Zahlen: {@code stream_events.*} in chaos-balance.json. Alles auf dem Server-Thread.
 */
public class StreamEventRewards {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-viewer");
    private static final Random RANDOM = new Random();
    /** Tag der Raid-Verbündeten; Mobs mit Tag, die aus der Welt nachgeladen werden, werden verworfen. */
    public static final String ALLY_TAG = "chaos_raid_ally";

    /** Verbündete → Ablauf-Tick */
    private final Map<UUID, Long> allies = new HashMap<>();
    /** Gerade im Spawn (ENTITY_LOAD darf sie nicht verwerfen). */
    private final Set<UUID> spawning = new HashSet<>();

    private StreamEventRewards() {}

    public static StreamEventRewards getInstance() {
        return GameContext.get(StreamEventRewards.class, StreamEventRewards::new);
    }

    /** @return true bei Sub/Gift-Sub/Raid (alle anderen Events drehen das Glücksrad) */
    public static boolean isTyped(JsonObject data) {
        if (!data.has("event_type") || !data.get("event_type").isJsonPrimitive()) return false;
        return switch (data.get("event_type").getAsString()) {
            case "sub", "gift_sub", "raid" -> true;
            default -> false;
        };
    }

    /** Führt ein typisiertes Event aus (Server-Thread). */
    public void trigger(MinecraftServer server, String type, String viewer, int count, int viewers) {
        ServerWorld world = server.getOverworld();
        BlockPos center = ChaosMod.getVillageManager().getVillageCorePos();
        if (center == null) {
            List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
            if (players.isEmpty()) {
                LOGGER.warn("Stream-Event {} verworfen: kein Dorfkern und kein Spieler", type);
                return;
            }
            world = players.get(0).getServerWorld();
            center = players.get(0).getBlockPos();
        }
        switch (type) {
            case "sub" -> supplyCrate(server, world, center, viewer);
            case "gift_sub" -> giftBomb(server, world, center, viewer, count);
            case "raid" -> raid(server, world, center, viewer, viewers);
            default -> LOGGER.warn("Unbekanntes Stream-Event: {}", type);
        }
    }

    // ==================== Sub: Versorgungskiste ====================

    private void supplyCrate(MinecraftServer server, ServerWorld world, BlockPos center, String viewer) {
        int amount = BalanceConfig.get().getInt("stream_events.supply.resources");
        for (ResourceType type : ResourceType.values()) {
            ResourceManager.getInstance().addResource(type, amount);
        }
        ResourceManager.getInstance().saveResources();

        BlockPos pos = findFreeSpot(world, center, 3, 8);
        if (pos != null) {
            world.setBlockState(pos, Blocks.CHEST.getDefaultState());
            if (world.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                chest.setStack(10, new ItemStack(Items.COOKED_BEEF, 8 + RANDOM.nextInt(9)));
                chest.setStack(12, new ItemStack(Items.ARROW, 32));
                chest.setStack(13, new ItemStack(Items.IRON_INGOT, 4 + RANDOM.nextInt(7)));
                chest.setStack(14, new ItemStack(Items.GOLDEN_APPLE));
                chest.setStack(16, new ItemStack(Items.TORCH, 16));
            }
            world.spawnParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                30, 0.3, 2.0, 0.3, 0.05);
            world.playSound(null, pos, SoundEvents.BLOCK_ENDER_CHEST_OPEN, SoundCategory.BLOCKS, SoundMix.v(1.0f), 1.0f);
        }
        announce(server, "📦", "§a§l[SUB] §r" + viewer + " §abringt eine Versorgungskiste! §7(+" + amount + " je Ressource)",
            viewer + " bringt eine Versorgungskiste");
    }

    // ==================== Gift-Subs: Feuerwerk + Dorf-Buff ====================

    private void giftBomb(MinecraftServer server, ServerWorld world, BlockPos center, String viewer, int count) {
        BalanceConfig cfg = BalanceConfig.get();
        int rockets = Math.min(cfg.getInt("stream_events.gift.max_fireworks"),
            count * cfg.getInt("stream_events.gift.fireworks_per_sub"));
        int seconds = buffSeconds(count, cfg.getInt("stream_events.gift.buff_seconds"),
            cfg.getInt("stream_events.gift.seconds_per_sub"), cfg.getInt("stream_events.gift.max_buff_seconds"));

        for (int i = 0; i < rockets; i++) {
            // Hoch genug starten: Feuerwerks-Explosionen verletzen Entities in der Nähe
            FireworkRocketEntity rocket = new FireworkRocketEntity(world,
                center.getX() + RANDOM.nextInt(17) - 8, center.getY() + 10 + RANDOM.nextInt(5),
                center.getZ() + RANDOM.nextInt(17) - 8, rocketStack());
            world.spawnEntity(rocket);
        }

        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            LivingEntity npc = NPCManager.getInstance().getEntity(worker.getEntityUUID());
            if (npc != null && npc.isAlive()) buff(npc, seconds);
        }
        server.getPlayerManager().getPlayerList().forEach(p -> buff(p, seconds));

        announce(server, "🎆", "§d§l[GIFT] §r" + viewer + " §dverschenkt " + count + " Sub(s): Dorf-Buff für " + seconds + " s!",
            viewer + " verschenkt " + count + " Sub(s): Dorf-Buff");
    }

    static int buffSeconds(int count, int base, int perSub, int max) {
        return Math.min(max, base + Math.max(0, count - 1) * perSub);
    }

    private static void buff(LivingEntity entity, int seconds) {
        for (StatusEffect effect : new StatusEffect[]{StatusEffects.STRENGTH, StatusEffects.RESISTANCE,
                StatusEffects.REGENERATION, StatusEffects.SPEED}) {
            entity.addStatusEffect(new StatusEffectInstance(effect, seconds * 20, 0, false, true, true));
        }
    }

    private static ItemStack rocketStack() {
        NbtCompound explosion = new NbtCompound();
        explosion.putByte("Type", (byte) RANDOM.nextInt(5));
        explosion.putIntArray("Colors", new int[]{RANDOM.nextInt(0x1000000), RANDOM.nextInt(0x1000000)});
        explosion.putBoolean("Flicker", RANDOM.nextBoolean());
        NbtList explosions = new NbtList();
        explosions.add(explosion);
        NbtCompound fireworks = new NbtCompound();
        fireworks.putByte("Flight", (byte) (1 + RANDOM.nextInt(2)));
        fireworks.put("Explosions", explosions);
        ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
        stack.getOrCreateNbt().put("Fireworks", fireworks);
        return stack;
    }

    // ==================== Raid: Verbündete ====================

    private void raid(MinecraftServer server, ServerWorld world, BlockPos center, String raider, int viewers) {
        BalanceConfig cfg = BalanceConfig.get();
        int wanted = allyCount(viewers, cfg.getInt("stream_events.raid.max_allies"), allies.size());
        long expires = server.getTicks() + cfg.getInt("stream_events.raid.duration_seconds") * 20L;
        int spawned = 0;
        for (int i = 0; i < wanted; i++) {
            BlockPos pos = findFreeSpot(world, center, 4, 12);
            WolfEntity wolf = pos == null ? null : EntityType.WOLF.create(world);
            if (wolf == null) continue;
            setupAlly(wolf, pos, center, raider, cfg);
            spawning.add(wolf.getUuid());
            if (world.spawnEntity(wolf)) {
                allies.put(wolf.getUuid(), expires);
                spawned++;
                com.chaosstream.NightLogSummary.countOtherSpawn();
                world.spawnParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    8, 0.3, 0.3, 0.3, 0.02);
            }
            spawning.remove(wolf.getUuid());
        }
        world.playSound(null, center, SoundEvents.EVENT_RAID_HORN.value(), SoundCategory.NEUTRAL, SoundMix.v(1.0f), 1.4f);
        announce(server, "⚔", "§6§l[RAID] §r" + raider + " §6raidet mit " + viewers + " – " + spawned + " Verbündete kämpfen fürs Dorf!",
            "Raid von " + raider + ": " + spawned + " Verbündete");
    }

    /** Raid-Größe, mindestens 1, gedeckelt auf die noch freien Plätze. */
    static int allyCount(int viewers, int max, int alive) {
        return Math.max(0, Math.min(Math.max(1, viewers), max - alive));
    }

    private static void setupAlly(WolfEntity wolf, BlockPos pos, BlockPos home, String raider, BalanceConfig cfg) {
        wolf.refreshPositionAndAngles(pos, RANDOM.nextFloat() * 360, 0);
        wolf.addCommandTag(ALLY_TAG);
        wolf.setCustomName(Text.literal("§6⚔ " + raider));
        wolf.setPositionTarget(home, 24);
        // Frisches, noch nicht gespawntes Mob (keine laufenden Goals): Vanilla-Ziele samt
        // Rache-Ziel raus, damit ein versehentlicher Treffer den Streamer nicht zum Feind macht
        wolf.targetSelector.clear(goal -> true);
        wolf.targetSelector.add(1, new ActiveTargetGoal<>(wolf, LivingEntity.class, 10, true, false,
            target -> target instanceof Monster && !(target instanceof CreeperEntity)));
        setAttribute(wolf, EntityAttributes.GENERIC_MAX_HEALTH, cfg.getInt("stream_events.raid.health"));
        setAttribute(wolf, EntityAttributes.GENERIC_ATTACK_DAMAGE, cfg.getInt("stream_events.raid.damage"));
        wolf.setHealth(wolf.getMaxHealth());
    }

    private static void setAttribute(LivingEntity entity, net.minecraft.entity.attribute.EntityAttribute attribute,
                                     double value) {
        EntityAttributeInstance instance = entity.getAttributeInstance(attribute);
        if (instance != null) instance.setBaseValue(value);
    }

    /**
     * ENTITY_LOAD: Verbündete aus einem früheren Lauf oder nachgeladenen Chunk verwerfen (ihre Ziele und
     * der Ablauf werden nicht gespeichert).
     */
    public void onEntityLoad(Entity entity, ServerWorld world) {
        if (!entity.getCommandTags().contains(ALLY_TAG) || spawning.contains(entity.getUuid())) return;
        // send statt execute: execute liefe auf dem Server-Thread sofort, mitten im Entity-Tracking
        MinecraftServer server = world.getServer();
        server.send(new ServerTask(server.getTicks(), entity::discard));
    }

    /** Entfernt abgelaufene Verbündete. */
    public void tick(MinecraftServer server) {
        if (allies.isEmpty() || server.getTicks() % 20 != 0) return;
        allies.entrySet().removeIf(entry -> {
            Entity entity = null;
            for (ServerWorld world : server.getWorlds()) {
                entity = world.getEntity(entry.getKey());
                if (entity != null) break;
            }
            if (entity == null || !entity.isAlive()) return true;
            if (server.getTicks() < entry.getValue()) return false;
            ((ServerWorld) entity.getWorld()).spawnParticles(ParticleTypes.CLOUD,
                entity.getX(), entity.getY() + 0.5, entity.getZ(), 10, 0.3, 0.3, 0.3, 0.02);
            entity.discard();
            return true;
        });
    }

    // ==================== Gemeinsam ====================

    /** Freier Platz auf festem Boden im Ring um den Mittelpunkt (überschreibt nie Blöcke). */
    private static BlockPos findFreeSpot(ServerWorld world, BlockPos center, int minRadius, int maxRadius) {
        for (int attempt = 0; attempt < 20; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            int radius = minRadius + RANDOM.nextInt(maxRadius - minRadius + 1);
            int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
            BlockPos pos = new BlockPos(x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            // Keine Dächer/Mauerkronen: dort wären Kiste und Verbündete unerreichbar
            if (Math.abs(pos.getY() - center.getY()) <= 6 && world.getBlockState(pos).isAir() && world.getBlockState(pos.up()).isAir()
                    && world.getBlockState(pos.down()).isSolidBlock(world, pos.down())) {
                return pos;
            }
        }
        return null;
    }

    private static void announce(MinecraftServer server, String icon, String chat, String ticker) {
        EventTicker.add("viewer", icon, ticker);
        server.getPlayerManager().getPlayerList().forEach(p -> p.sendMessage(Text.literal(chat), false));
        LOGGER.info("[STREAM EVENT] {}", ticker);
    }
}
