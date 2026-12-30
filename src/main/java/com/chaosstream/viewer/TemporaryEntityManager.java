package com.chaosstream.viewer;

import com.chaosstream.ChaosMod;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.IronGolemEntity;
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
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager für temporäre Entities (Iron Golems mit Timer)
 * Singleton-Pattern
 */
public class TemporaryEntityManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-temp-entity");
    private static TemporaryEntityManager instance;

    // 1 Minecraft-Tag = 24000 Ticks = 20 Minuten real
    private static final int GOLEM_DURATION_TICKS = 24000;

    // Aktive temporäre Entities
    private final Map<UUID, TemporaryEntity> entities = new ConcurrentHashMap<>();

    public static class TemporaryEntity {
        public final UUID entityUuid;
        public final String viewerName;
        public final long despawnTick;

        public TemporaryEntity(UUID entityUuid, String viewerName, long despawnTick) {
            this.entityUuid = entityUuid;
            this.viewerName = viewerName;
            this.despawnTick = despawnTick;
        }
    }

    private TemporaryEntityManager() {}

    public static TemporaryEntityManager getInstance() {
        if (instance == null) {
            instance = new TemporaryEntityManager();
        }
        return instance;
    }

    /**
     * Spawnt einen temporären Iron Golem beim Core
     * @param viewerName Name des Viewers
     * @param server MinecraftServer
     */
    public void spawnTemporaryGolem(String viewerName, MinecraftServer server) {
        ServerWorld world = server.getOverworld();
        if (world == null) {
            LOGGER.warn("Keine Overworld für Golem-Spawn!");
            return;
        }

        // Spawn-Position: Core oder erster Spieler
        BlockPos spawnPos = ChaosMod.getVillageManager().getVillageCorePos();
        if (spawnPos == null) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayerList().isEmpty() ?
                null : server.getPlayerManager().getPlayerList().get(0);
            if (player != null) {
                spawnPos = player.getBlockPos();
            } else {
                LOGGER.warn("Keine Spawn-Position für Golem!");
                return;
            }
        }

        // Spawn Iron Golem
        IronGolemEntity golem = EntityType.IRON_GOLEM.create(world);
        if (golem == null) {
            LOGGER.error("Konnte Iron Golem nicht erstellen!");
            return;
        }

        golem.refreshPositionAndAngles(spawnPos, 0, 0);
        golem.setCustomName(Text.literal("§6" + viewerName + "'s Golem"));
        golem.setCustomNameVisible(true);

        // Player-Created = verteidigt Spieler
        golem.setPlayerCreated(true);

        world.spawnEntity(golem);
        com.chaosstream.NightLogSummary.countOtherSpawn();

        // Registriere für Despawn
        long despawnTick = server.getTicks() + GOLEM_DURATION_TICKS;
        entities.put(golem.getUuid(), new TemporaryEntity(golem.getUuid(), viewerName, despawnTick));

        // Visuelle Effekte: Amboss-Sound + Eisen-Partikel
        world.playSound(null, spawnPos, SoundEvents.BLOCK_ANVIL_PLACE, SoundCategory.NEUTRAL, com.chaosstream.util.SoundMix.v(1.0f), 0.8f);
        world.spawnParticles(ParticleTypes.CRIT,
            spawnPos.getX() + 0.5, spawnPos.getY() + 1.0, spawnPos.getZ() + 0.5,
            30, 0.5, 1.0, 0.5, 0.3);

        // Log Event
        ViewerEventManager.getInstance().logSupport(viewerName);

        // Broadcast
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§b§l[SUPPORT] §r" + viewerName + " §bhat einen §eIron Golem §bgespawnt!"), false);
        }

        LOGGER.info("Temporärer Golem gespawnt: {} (despawn in {} ticks)", viewerName, GOLEM_DURATION_TICKS);
    }

    /**
     * Tick-Methode - prüft auf zu despawnende Entities
     */
    public void tick(MinecraftServer server) {
        long currentTick = server.getTicks();
        Iterator<Map.Entry<UUID, TemporaryEntity>> it = entities.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<UUID, TemporaryEntity> entry = it.next();
            TemporaryEntity temp = entry.getValue();

            if (currentTick >= temp.despawnTick) {
                // Despawn Entity
                despawnEntity(server, temp);
                it.remove();
            }
        }
    }

    /**
     * Despawnt eine temporäre Entity mit Effekten
     */
    private void despawnEntity(MinecraftServer server, TemporaryEntity temp) {
        ServerWorld world = server.getOverworld();
        if (world == null) return;

        // Finde Entity
        var entity = world.getEntity(temp.entityUuid);
        if (entity == null) {
            LOGGER.debug("Entity {} bereits verschwunden", temp.entityUuid);
            return;
        }

        BlockPos pos = entity.getBlockPos();

        // Despawn-Effekte
        world.spawnParticles(ParticleTypes.LARGE_SMOKE,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            20, 0.5, 1.0, 0.5, 0.1);
        world.spawnParticles(ParticleTypes.CRIT,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            15, 0.5, 1.0, 0.5, 0.1);
        world.playSound(null, pos, SoundEvents.ENTITY_IRON_GOLEM_DEATH, SoundCategory.NEUTRAL, com.chaosstream.util.SoundMix.v(0.8f), 1.2f);

        // Entferne Entity
        entity.discard();

        // Broadcast
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§7[" + temp.viewerName + "'s Golem ist verschwunden]"), false);
        }

        LOGGER.info("Temporärer Golem despawnt: {}", temp.viewerName);
    }

    /**
     * Gibt die Anzahl aktiver temporärer Entities zurück
     */
    public int getActiveCount() {
        return entities.size();
    }
}
