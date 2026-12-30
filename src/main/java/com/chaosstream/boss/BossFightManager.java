package com.chaosstream.boss;

import com.chaosstream.GameContext;
import com.chaosstream.SoundEffects;
import com.chaosstream.network.BossAnimationPacket;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.CommandBossBar;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Singleton: besitzt den kompletten Lebenszyklus eines Wave-5-Boss-Kampfs -
 * Glücksrad-Auswahl (verzögerter Spawn nach Client-Animation), aktive Kampf-Phase
 * (BossBar, Phasen-Tracking, Lakaien-Bereinigung), Sieg/Timeout.
 *
 * Immer genau EIN Kampf gleichzeitig (WaveManager spawnt nur einen Boss pro Wave 5),
 * daher reiner Feld-State statt einer Map wie bei den mehrfachen Wardens früher.
 */
public class BossFightManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-boss");
    private static final Random RANDOM = new Random();

    // Dauer der Client-Auswahl-Animation (Spin 3s + Ergebnis 2s, siehe SurpriseWheelOverlay)
    private static final int SELECTION_ANIMATION_TICKS = 100;
    private static final int FIGHT_TIMEOUT_TICKS = 9600; // 8 Minuten
    private static final int BAR_UPDATE_INTERVAL = 20;

    private enum State { IDLE, SELECTING, FIGHTING, DONE }

    private State state = State.IDLE;

    // Pending Selection
    private BossType pendingType;
    private BlockPos pendingPos;
    private int pendingTier;
    private long pendingExecuteAtTick;

    // Aktiver Kampf
    private UUID bossUuid;
    private BossType activeType;
    private int currentPhase = 1;
    private CommandBossBar bossBar;
    private long fightStartTick;
    private BlockPos lastKnownPos;
    private final Set<UUID> minionUuids = new HashSet<>();

    private BossFightManager() {}

    public static BossFightManager getInstance() {
        return GameContext.get(BossFightManager.class, BossFightManager::new);
    }

    public boolean isActiveBoss(UUID uuid) {
        return state == State.FIGHTING && uuid.equals(bossUuid);
    }

    public boolean isFightOver() {
        return state == State.IDLE || state == State.DONE;
    }

    public int getCurrentPhase() {
        return currentPhase;
    }

    /**
     * Startet die Glücksrad-Auswahl: würfelt den Boss sofort serverseitig, sendet die
     * Animation an alle Clients und spawnt den Boss erst nach Ablauf der Animationsdauer.
     */
    public void startBossSelection(ServerWorld world, List<ServerPlayerEntity> players, BlockPos pos, int tier) {
        BossType result = rollBossType();
        long seed = RANDOM.nextLong();

        BossAnimationPacket packet = new BossAnimationPacket(result.ordinal(), seed);
        for (ServerPlayerEntity player : players) {
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, BossAnimationPacket.ID, buf);
        }

        this.pendingType = result;
        this.pendingPos = pos;
        this.pendingTier = tier;
        this.pendingExecuteAtTick = world.getServer().getTicks() + SELECTION_ANIMATION_TICKS;
        this.state = State.SELECTING;

        LOGGER.info("Boss-Auswahl gestartet: {} (Seed: {}, Tier: {})", result, seed, tier);
    }

    /**
     * Muss jeden Server-Tick aufgerufen werden, solange WaveManager in WAVE_5 ist.
     */
    public void tick(MinecraftServer server) {
        if (state == State.IDLE || state == State.DONE) return;

        ServerWorld world = server.getOverworld();
        if (world == null) return;

        if (state == State.SELECTING && server.getTicks() >= pendingExecuteAtTick) {
            spawnChosenBoss(world, server);
        }

        if (state == State.FIGHTING) {
            updateFight(world, server);
        }
    }

    private BossType rollBossType() {
        int totalWeight = 0;
        for (BossType type : BossType.values()) totalWeight += type.weight;

        int roll = RANDOM.nextInt(totalWeight);
        int cumulative = 0;
        for (BossType type : BossType.values()) {
            cumulative += type.weight;
            if (roll < cumulative) return type;
        }
        return BossType.FIRE; // Fallback
    }

    private void spawnChosenBoss(ServerWorld world, MinecraftServer server) {
        BossType type = pendingType;
        BlockPos pos = pendingPos;
        int tier = pendingTier;

        MobEntity boss = BossSpawnUtils.spawnBoss(world, pos, type, tier);
        if (boss == null) {
            LOGGER.warn("Boss-Spawn fehlgeschlagen für Typ {}", type);
            state = State.DONE;
            return;
        }

        this.bossUuid = boss.getUuid();
        this.activeType = type;
        this.currentPhase = 1;
        this.fightStartTick = server.getTicks();
        this.lastKnownPos = pos;
        this.minionUuids.clear();

        BossDefinition def = BossDefinition.of(type);
        Identifier barId = new Identifier("chaosstream", "boss_fight_" + boss.getUuid().toString().substring(0, 8));
        bossBar = new CommandBossBar(barId, Text.literal(def.coloredName()));
        bossBar.setColor(def.barColor());
        bossBar.setStyle(BossBar.Style.PROGRESS);
        bossBar.setPercent(1.0f);
        for (ServerPlayerEntity player : world.getPlayers()) {
            bossBar.addPlayer(player);
        }

        // Initiale Lakaien (2-3)
        int initialMinions = 2 + RANDOM.nextInt(2);
        for (int i = 0; i < initialMinions; i++) {
            MobEntity minion = BossSpawnUtils.spawnMinion(world, pos, type, tier);
            if (minion != null) minionUuids.add(minion.getUuid());
        }

        for (ServerPlayerEntity player : world.getPlayers()) {
            player.sendMessage(Text.literal(def.coloredName() + " §7ist erschienen!"), false);
        }
        SoundEffects.playBossSelectionRevealSound(world, pos);
        spawnRevealEffect(world, pos, type);

        state = State.FIGHTING;
        LOGGER.info("Boss {} gespawnt an {} (Tier {}, UUID: {})", type, pos, tier, bossUuid);
    }

    private void updateFight(ServerWorld world, MinecraftServer server) {
        Entity entity = world.getEntity(bossUuid);
        boolean bossAlive = entity instanceof MobEntity boss && boss.isAlive();

        if (bossAlive) {
            MobEntity boss = (MobEntity) entity;
            lastKnownPos = boss.getBlockPos();
            if (server.getTicks() % BAR_UPDATE_INTERVAL == 0) {
                bossBar.setPercent(Math.max(0, boss.getHealth() / boss.getMaxHealth()));
            }
        }

        long elapsed = server.getTicks() - fightStartTick;
        boolean timedOut = elapsed >= FIGHT_TIMEOUT_TICKS;

        if (!bossAlive) {
            endFight(world, true);
        } else if (timedOut) {
            endFight(world, false);
        }
    }

    /**
     * Wird von BossPhaseGoal aufgerufen (throttled), prüft HP-Schwellen für Phasenwechsel.
     */
    public void checkPhaseTransition(ServerWorld world, MobEntity boss, float hpPercent) {
        if (state != State.FIGHTING || !boss.getUuid().equals(bossUuid)) return;

        int newPhase = currentPhase;
        if (hpPercent <= 0.33f) newPhase = 3;
        else if (hpPercent <= 0.66f) newPhase = 2;

        if (newPhase > currentPhase) {
            currentPhase = newPhase;
            announcePhaseTransition(world, boss);
        }
    }

    /**
     * Wird von BossMinionSummonGoal aufgerufen, um nachbeschworene Lakaien für die
     * spätere Bereinigung (Sieg/Timeout) zu registrieren.
     */
    public void trackMinion(UUID uuid) {
        if (state == State.FIGHTING) minionUuids.add(uuid);
    }

    private void announcePhaseTransition(ServerWorld world, MobEntity boss) {
        BossDefinition def = BossDefinition.of(activeType);
        bossBar.setName(Text.literal(def.coloredName() + " §7(Phase " + currentPhase + ")"));

        for (ServerPlayerEntity player : world.getPlayers()) {
            player.sendMessage(Text.literal(def.coloredName() + " §7betritt Phase " + currentPhase + "!"), false);
        }

        world.spawnParticles(ParticleTypes.EXPLOSION,
            boss.getX(), boss.getY() + 1.0, boss.getZ(), 15, 0.8, 0.8, 0.8, 0.1);
        SoundEffects.playBossPhaseTransitionSound(world, boss.getBlockPos(), currentPhase);
    }

    private void endFight(ServerWorld world, boolean victory) {
        if (bossBar != null) {
            bossBar.clearPlayers();
            bossBar = null;
        }
        cleanupMinions(world);

        if (victory) {
            BossDefinition def = BossDefinition.of(activeType);
            for (ServerPlayerEntity player : world.getPlayers()) {
                player.sendMessage(Text.literal("§6§l[BOSS BESIEGT] §r" + def.coloredName() + " §6wurde besiegt!"), false);
            }
            BossRewardManager.getInstance().grantReward(activeType, world, world.getPlayers(), lastKnownPos);
        } else {
            for (ServerPlayerEntity player : world.getPlayers()) {
                player.sendMessage(Text.literal("§7Der Boss-Kampf wurde durch Zeitüberschreitung beendet."), false);
            }
        }

        state = State.DONE;
    }

    /**
     * Hartes Abbrechen eines laufenden Kampfs (Tagesanbruch, Core zerstört, Waves deaktiviert).
     * Idempotent - sicher auch aufrufbar wenn kein Kampf aktiv ist.
     */
    public void forceEndFight(ServerWorld world) {
        if (state == State.IDLE) return;

        if (bossBar != null) {
            bossBar.clearPlayers();
            bossBar = null;
        }

        Entity boss = bossUuid != null ? world.getEntity(bossUuid) : null;
        if (boss != null && boss.isAlive()) {
            boss.discard();
        }
        cleanupMinions(world);

        state = State.IDLE;
        bossUuid = null;
        activeType = null;
        currentPhase = 1;
    }

    private void cleanupMinions(ServerWorld world) {
        for (UUID uuid : minionUuids) {
            Entity entity = world.getEntity(uuid);
            if (entity != null && entity.isAlive()) {
                world.spawnParticles(ParticleTypes.POOF,
                    entity.getX(), entity.getY() + 0.5, entity.getZ(), 8, 0.3, 0.3, 0.3, 0.02);
                entity.discard();
            }
        }
        minionUuids.clear();
    }

    private void spawnRevealEffect(ServerWorld world, BlockPos pos, BossType type) {
        LightningEntity lightning = EntityType.LIGHTNING_BOLT.create(world);
        if (lightning != null) {
            lightning.refreshPositionAfterTeleport(Vec3d.ofBottomCenter(pos));
            lightning.setCosmetic(true);
            world.spawnEntity(lightning);
        }

        switch (type) {
            case FIRE -> world.spawnParticles(ParticleTypes.FLAME,
                pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 80, 2.0, 1.5, 2.0, 0.05);
            case ICE -> world.spawnParticles(ParticleTypes.SNOWFLAKE,
                pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 80, 2.0, 1.5, 2.0, 0.05);
            case POISON -> world.spawnParticles(ParticleTypes.WITCH,
                pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 80, 2.0, 1.5, 2.0, 0.05);
            case LIGHTNING -> world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,
                pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 80, 2.0, 1.5, 2.0, 0.05);
        }
        world.spawnParticles(ParticleTypes.EXPLOSION_EMITTER,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 2, 0.5, 0.5, 0.5, 0);
    }
}
