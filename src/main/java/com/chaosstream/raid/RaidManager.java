package com.chaosstream.raid;

import com.chaosstream.GameContext;
import com.chaosstream.SpawnUtils;
import com.chaosstream.cards.CardMobModifiers;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.enemy.WaveTactics;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * MZ9: Zuschauer laufen per !raid als Gegner mit Namensschild in der Welle mit.
 * Ihre Kills (NPCs, Spieler, Golems) zählen auf einem eigenen Leaderboard. Nur Server-Thread.
 */
public final class RaidManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE = "raiders.json";
    /** Command-Tag samt Name: bleibt am Mob gespeichert, Kills zählen auch nach Neustart/Chunk-Reload. */
    private static final String TAG = "chaos_raider:";
    private static final Random RANDOM = new Random();

    private static final class State {
        List<RaidRoster.Score> scores = new ArrayList<>();
    }

    private final RaidRoster roster = new RaidRoster();
    /** Lebende Raider (nur für das Limit raid.max_active) */
    private final Set<UUID> active = new HashSet<>();

    private RaidManager() {
        load();
    }

    public static RaidManager getInstance() {
        return GameContext.get(RaidManager.class, RaidManager::new);
    }

    /** Meldet einen Zuschauer für die nächste (oder laufende) Welle an. */
    public RaidRoster.Join join(String viewer) {
        return roster.join(viewer, BalanceConfig.get().getInt("raid.max_waiting"));
    }

    public int kills(String viewer) {
        return roster.kills(viewer);
    }

    /**
     * Spawnt Wartende an den Spawnstellen der laufenden Welle.
     *
     * @param tracked Wave-Mob-Tracking: Raider verschwinden mit der Welle bei Tagesanbruch
     */
    public void spawnPending(ServerWorld world, List<BlockPos> spawns, int tier, Set<UUID> tracked) {
        active.removeIf(uuid -> {
            Entity entity = world.getEntity(uuid);
            return entity == null || !entity.isAlive();
        });
        if (roster.waitingCount() == 0 || spawns.isEmpty()) return;
        int max = BalanceConfig.get().getInt("raid.max_active");
        boolean spawned = false;
        String name;
        while (active.size() < max && (name = roster.peek()) != null) {
            MobEntity mob = spawn(world, spawns.get(RANDOM.nextInt(spawns.size())), tier);
            if (mob == null) break;
            mob.setCustomName(Text.literal("§c⚔ " + name));
            mob.setCustomNameVisible(true);
            mob.getCommandTags().add(TAG + name);
            WaveTactics.registerHunter(mob, tier);
            roster.started(name);
            active.add(mob.getUuid());
            tracked.add(mob.getUuid());
            EventTicker.add("raid", "⚔", name + " greift als Raider an");
            spawned = true;
        }
        if (spawned) save();
    }

    private MobEntity spawn(ServerWorld world, BlockPos center, int tier) {
        double angle = RANDOM.nextDouble() * Math.PI * 2;
        double distance = 3 + RANDOM.nextDouble() * 5;
        int x = center.getX() + (int) (Math.cos(angle) * distance);
        int z = center.getZ() + (int) (Math.sin(angle) * distance);
        BlockPos pos = new BlockPos(x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        EntityType<?> type = RANDOM.nextBoolean() ? EntityType.ZOMBIE : EntityType.SKELETON;
        MobEntity mob = tier > 1 ? SpawnUtils.spawnEnhancedMob(world, type, pos, tier)
            : SpawnUtils.spawnMob(world, type, pos);
        if (mob instanceof ZombieEntity zombie) zombie.setBaby(false);
        if (mob != null) CardMobModifiers.apply(mob);
        return mob;
    }

    /** Aus AFTER_DEATH: zählt den Kill, wenn ein Raider NPC, Spieler oder Golem erledigt hat. */
    public void onDeath(LivingEntity victim, DamageSource source) {
        active.remove(victim.getUuid());
        if (!(source.getAttacker() instanceof MobEntity killer)) return;
        String name = raiderName(killer);
        if (name == null) return;
        if (!(victim instanceof CustomWorkerEntity || victim instanceof PlayerEntity
                || victim instanceof IronGolemEntity)) return;
        MinecraftServer server = victim.getServer();
        if (server == null) return;

        roster.addKill(name);
        save();
        String text = name + " erledigt " + victim.getName().getString().replaceAll("§.", "")
            + " (Raider-Kills: " + roster.kills(name) + ")";
        EventTicker.add("raid", "☠", text);
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§c⚔ " + text), false);
        }
    }

    private static String raiderName(Entity entity) {
        for (String tag : entity.getCommandTags()) {
            if (tag.startsWith(TAG)) return tag.substring(TAG.length());
        }
        return null;
    }

    /** Welle vorbei (Tagesanbruch/Reset/Game-Over). */
    public void onNightOver() {
        active.clear();
        roster.nightOver();
    }

    public void clearScores() {
        roster.clearScores();
        save();
    }

    public List<RaidRoster.Score> top(int limit) {
        return roster.top(limit);
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("waiting", roster.waitingCount());
        json.addProperty("active", active.size());
        JsonArray top = new JsonArray();
        for (RaidRoster.Score score : roster.top(3)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", score.name);
            entry.addProperty("kills", score.kills);
            entry.addProperty("raids", score.raids);
            top.add(entry);
        }
        json.add("top", top);
        return json;
    }

    public void save() {
        State state = new State();
        state.scores = roster.scores();
        try (Writer writer = DataFiles.atomicWriter(DataFiles.world(FILE))) {
            GSON.toJson(state, writer);
        } catch (IOException e) {
            LOGGER.error("{} konnte nicht gespeichert werden", FILE, e);
        }
    }

    private void load() {
        File file = DataFiles.world(FILE);
        if (!file.exists()) return;
        try (Reader reader = DataFiles.reader(file)) {
            State loaded = GSON.fromJson(reader, State.class);
            if (loaded != null && loaded.scores != null) roster.restore(loaded.scores);
        } catch (Exception e) {
            LOGGER.error("{} konnte nicht gelesen werden", FILE, e);
        }
    }
}
