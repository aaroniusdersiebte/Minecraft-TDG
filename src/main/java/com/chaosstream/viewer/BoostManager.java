package com.chaosstream.viewer;

import com.chaosstream.ChaosMod;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.util.GlowingTeamManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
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
 * Manager für Push/Boost-Effekte auf NPCs
 * Singleton-Pattern
 */
public class BoostManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-boost");
    private static BoostManager instance;

    // 1 Minecraft-Tag = 24000 Ticks = 20 Minuten real
    private static final int BOOST_DURATION_TICKS = 24000;

    // Modifier UUIDs (eindeutig für diesen Boost)
    private static final UUID DAMAGE_MODIFIER_UUID = UUID.fromString("eeeeeeee-1111-2222-3333-444444444401");
    private static final UUID SPEED_MODIFIER_UUID = UUID.fromString("eeeeeeee-1111-2222-3333-444444444402");

    // Aktive Boosts
    private final Map<UUID, ActiveBoost> activeBoosts = new ConcurrentHashMap<>();

    public static class ActiveBoost {
        public final UUID npcUuid;
        public final String viewerName;
        public final long expireTick;

        public ActiveBoost(UUID npcUuid, String viewerName, long expireTick) {
            this.npcUuid = npcUuid;
            this.viewerName = viewerName;
            this.expireTick = expireTick;
        }
    }

    private BoostManager() {}

    public static BoostManager getInstance() {
        if (instance == null) {
            instance = new BoostManager();
        }
        return instance;
    }

    /**
     * Wendet einen Boost auf einen NPC an
     * @param npcName Name des NPCs
     * @param viewerName Name des Viewers
     * @param server MinecraftServer
     * @return true wenn erfolgreich
     */
    public boolean applyBoost(String npcName, String viewerName, MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();

        // Finde Worker by Name
        WorkerNPC worker = null;
        for (WorkerNPC w : npcManager.getAllWorkers()) {
            if (w.getViewerName().equalsIgnoreCase(npcName)) {
                worker = w;
                break;
            }
        }

        if (worker == null) {
            LOGGER.warn("Boost: NPC {} nicht gefunden", npcName);
            return false;
        }

        // Prüfe ob bereits geboostet
        if (activeBoosts.containsKey(worker.getUuid())) {
            LOGGER.warn("Boost: NPC {} hat bereits einen aktiven Boost", npcName);
            return false;
        }

        // Hole Entity
        LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
        if (entity == null) {
            LOGGER.warn("Boost: Entity für NPC {} nicht gefunden", npcName);
            return false;
        }

        ServerWorld world = (ServerWorld) entity.getWorld();
        BlockPos pos = entity.getBlockPos();

        // Wende Attribute-Modifiers an
        applyAttributeModifiers(entity);

        // Setze Boost-Flag auf WorkerNPC
        worker.setPushBoost(true);

        // Visueller Effekt: Partikel-Aura (kein Glowing wegen X-Ray)
        // Glowing entfernt - stattdessen kontinuierliche Partikel in tick()

        // Partikel
        world.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            30, 0.5, 1.0, 0.5, 0.1);

        // Sound
        world.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 1.0f, 1.5f);

        // Registriere Boost
        long expireTick = server.getTicks() + BOOST_DURATION_TICKS;
        activeBoosts.put(worker.getUuid(), new ActiveBoost(worker.getUuid(), viewerName, expireTick));

        // Log Event
        ViewerEventManager.getInstance().logPush(viewerName, npcName);

        // Broadcast
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§d§l[PUSH] §r" + viewerName + " §dhat §e" + npcName + " §dgeboostet! §7(+50% Stats)"), false);
        }

        LOGGER.info("Boost angewendet: {} -> {} (expires in {} ticks)", viewerName, npcName, BOOST_DURATION_TICKS);
        return true;
    }

    /**
     * Wendet Attribute-Modifiers auf Entity an
     */
    private void applyAttributeModifiers(LivingEntity entity) {
        // +50% Attack Damage
        EntityAttributeInstance damageAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (damageAttr != null) {
            damageAttr.removeModifier(DAMAGE_MODIFIER_UUID);
            damageAttr.addPersistentModifier(new EntityAttributeModifier(
                DAMAGE_MODIFIER_UUID, "Viewer Boost Damage", 0.5, EntityAttributeModifier.Operation.MULTIPLY_TOTAL
            ));
        }

        // +25% Movement Speed
        EntityAttributeInstance speedAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
        if (speedAttr != null) {
            speedAttr.removeModifier(SPEED_MODIFIER_UUID);
            speedAttr.addPersistentModifier(new EntityAttributeModifier(
                SPEED_MODIFIER_UUID, "Viewer Boost Speed", 0.25, EntityAttributeModifier.Operation.MULTIPLY_TOTAL
            ));
        }
    }

    /**
     * Entfernt Attribute-Modifiers von Entity
     */
    private void removeAttributeModifiers(LivingEntity entity) {
        EntityAttributeInstance damageAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (damageAttr != null) {
            damageAttr.removeModifier(DAMAGE_MODIFIER_UUID);
        }

        EntityAttributeInstance speedAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
        if (speedAttr != null) {
            speedAttr.removeModifier(SPEED_MODIFIER_UUID);
        }
    }

    /**
     * Tick-Methode - prüft auf abgelaufene Boosts und spawnt Partikel
     */
    public void tick(MinecraftServer server) {
        long currentTick = server.getTicks();
        Iterator<Map.Entry<UUID, ActiveBoost>> it = activeBoosts.entrySet().iterator();

        NPCManager npcManager = NPCManager.getInstance();

        while (it.hasNext()) {
            Map.Entry<UUID, ActiveBoost> entry = it.next();
            ActiveBoost boost = entry.getValue();

            if (currentTick >= boost.expireTick) {
                // Entferne Boost
                removeBoost(server, npcManager, boost);
                it.remove();
            } else {
                // Kontinuierliche Partikel alle 20 Ticks (1 Sekunde)
                if (currentTick % 20 == 0) {
                    WorkerNPC worker = npcManager.getWorkerByUUID(boost.npcUuid);
                    if (worker != null) {
                        LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
                        if (entity != null) {
                            ServerWorld world = (ServerWorld) entity.getWorld();
                            // Lila Spiral-Partikel um NPC
                            world.spawnParticles(ParticleTypes.WITCH,
                                entity.getX(), entity.getY() + 1.0, entity.getZ(),
                                5, 0.3, 0.5, 0.3, 0.02);
                        }
                    }
                }
            }
        }
    }

    /**
     * Entfernt einen Boost
     */
    private void removeBoost(MinecraftServer server, NPCManager npcManager, ActiveBoost boost) {
        WorkerNPC worker = npcManager.getWorkerByUUID(boost.npcUuid);
        if (worker == null) return;

        // Entferne Flag
        worker.setPushBoost(false);

        // Entferne Attribute-Modifiers
        LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
        if (entity != null) {
            removeAttributeModifiers(entity);

            // Partikel beim Ablauf
            ServerWorld world = (ServerWorld) entity.getWorld();
            world.spawnParticles(ParticleTypes.SMOKE,
                entity.getX(), entity.getY() + 1.0, entity.getZ(),
                15, 0.3, 0.5, 0.3, 0.05);
        }

        // Broadcast
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§7[" + worker.getViewerName() + "'s Boost ist abgelaufen]"), false);
        }

        LOGGER.info("Boost abgelaufen: {}", worker.getViewerName());
    }

    /**
     * Prüft ob ein NPC geboostet ist
     */
    public static boolean hasBoosted(UUID npcUuid) {
        return getInstance().activeBoosts.containsKey(npcUuid);
    }

    /**
     * Gibt die Anzahl aktiver Boosts zurück
     */
    public int getActiveCount() {
        return activeBoosts.size();
    }
}
