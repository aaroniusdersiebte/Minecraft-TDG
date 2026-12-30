package com.chaosstream.npc;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.economy.TheoreticalFlowCalculator;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.npc.entity.ModEntities;
import com.chaosstream.npc.goals.GoToPointGoal;
import com.chaosstream.npc.stats.StatApplicationManager;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** Tod, Expedition, Respawn, Klassenwechsel und Teleport zur Arbeit. */
final class NpcLifecycle {
    private static final Logger LOGGER = LoggerFactory.getLogger("NPCManager");

    private final NPCManager manager;

    NpcLifecycle(NPCManager manager) {
        this.manager = manager;
    }

    /**
     * Wird aufgerufen wenn ein NPC stirbt
     * Fügt ihn zur Revival-Queue hinzu (kann tagsüber wiederbelebt werden)
     */
    void onNPCDeath(UUID entityUUID, ServerWorld world) {
        WorkerNPC worker = manager.getWorkerByEntityUUID(entityUUID);
        if (worker == null) return;

        LOGGER.info("NPC gestorben: {} - wird zur Revival-Queue hinzugefügt", worker.getViewerName());
        com.chaosstream.NightLogSummary.countNpcDeath(); // MG1/MG3: Nacht-NPC-Tode
        com.chaosstream.quest.DailyQuestManager.getInstance().onNpcDeath(); // MG12
        com.chaosstream.recap.RecapManager.getInstance().recordDeath(worker.getViewerName(), false); // MO8

        // Follower-Cleanup (muss VOR State-Änderung passieren)
        if (worker.isFollowing()) {
            FollowerManager.getInstance().onFollowerDeath(worker.getUuid());
        }

        // MZ14: letzter Spruch, sichtbar während der Todes-Animation
        com.chaosstream.speech.SpeechManager.getInstance().event(manager.entities.get(entityUUID),
            com.chaosstream.speech.SpeechManager.Line.DEATH);

        // Setze State auf PENDING_REVIVAL (wartet auf Wiederbelebung)
        worker.setState(WorkerNPC.WorkerState.PENDING_REVIVAL);
        worker.resetTransientBuffs();

        // Entferne NUR Entity-Mapping (Worker bleibt in workers Map!)
        com.chaosstream.util.CameraMoment.death(manager.entities.remove(entityUUID), worker.getViewerName());
        manager.entityToWorkerUUID.remove(entityUUID);
        worker.setEntityUUID(null);

        // Speichere letzte Position für späteren Respawn
        BlockPos deathPos = worker.getLastPosition();
        if (deathPos == null) {
            // Fallback: Core-Position
            VillageManager villageManager = ChaosMod.getVillageManager();
            deathPos = villageManager.hasVillageCore() ? villageManager.getVillageCorePos() : BlockPos.ORIGIN;
        }

        // Füge zur Revival-Queue hinzu
        long deathTime = world.getServer().getTicks();
        com.chaosstream.revival.RevivalManager.getInstance().addToQueue(worker, deathTime, deathPos);

        manager.saveNPCs();
    }

    /**
     * Wird aufgerufen wenn ein NPC während einer Expedition stirbt (spec.md Abschnitt 7).
     * Analog {@link #onNPCDeath}, aber ohne lebende Entity (bereits beim Expeditions-Start
     * entfernt) - landet wie ein Nacht-Tod in der Revival-Queue.
     */
    void onExpeditionDeath(WorkerNPC worker, ServerWorld world) {
        if (worker == null) return;

        LOGGER.info("NPC auf Expedition gestorben: {} - wird zur Revival-Queue hinzugefügt", worker.getViewerName());
        com.chaosstream.quest.DailyQuestManager.getInstance().onNpcDeath(); // MG12
        com.chaosstream.recap.RecapManager.getInstance().recordDeath(worker.getViewerName(), true); // MO8

        worker.setOnExpedition(false);
        com.chaosstream.util.CameraMoment.death(null, worker.getViewerName());

        if (worker.isFollowing()) {
            FollowerManager.getInstance().onFollowerDeath(worker.getUuid());
        }

        worker.setState(WorkerNPC.WorkerState.PENDING_REVIVAL);
        worker.resetTransientBuffs();

        UUID entityUUID = worker.getEntityUUID();
        if (entityUUID != null) {
            CustomWorkerEntity entity = manager.entities.remove(entityUUID);
            manager.entityToWorkerUUID.remove(entityUUID);
            if (entity != null && entity.isAlive()) {
                entity.discard();
            }
            worker.setEntityUUID(null);
        }

        BlockPos deathPos = worker.getLastPosition();
        if (deathPos == null) {
            VillageManager villageManager = ChaosMod.getVillageManager();
            deathPos = villageManager.hasVillageCore() ? villageManager.getVillageCorePos() : BlockPos.ORIGIN;
        }

        long deathTime = world.getServer().getTicks();
        com.chaosstream.revival.RevivalManager.getInstance().addToQueue(worker, deathTime, deathPos);

        manager.saveNPCs();
    }

    /**
     * Wird aufgerufen wenn ein NPC eine Expedition überlebt (Erfolg oder Verletzt, spec.md
     * Abschnitt 7). Respawnt die Entity am Marker, falls sie beim Aufbruch despawnt wurde,
     * inkl. je nach Ausgang unterschiedlichem Partikel-/Sound-Feedback.
     */
    void onExpeditionReturn(WorkerNPC worker, ServerWorld world, BlockPos returnPos, boolean successful) {
        if (worker == null) return;

        worker.setOnExpedition(false);

        UUID entityUUID = worker.getEntityUUID();
        CustomWorkerEntity entity = entityUUID != null ? manager.entities.get(entityUUID) : null;
        if (entity == null || !entity.isAlive()) {
            respawnNPC(world, returnPos, worker);
        } else {
            worker.setLastPosition(returnPos);
        }

        if (successful) {
            world.spawnParticles(net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER,
                returnPos.getX() + 0.5, returnPos.getY() + 1.0, returnPos.getZ() + 0.5,
                25, 0.5, 0.5, 0.5, 0.1);
            world.playSound(null, returnPos.getX(), returnPos.getY(), returnPos.getZ(),
                net.minecraft.sound.SoundEvents.ENTITY_PLAYER_LEVELUP,
                net.minecraft.sound.SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 1.2f, 0L);
        } else {
            world.spawnParticles(net.minecraft.particle.ParticleTypes.SMOKE,
                returnPos.getX() + 0.5, returnPos.getY() + 1.0, returnPos.getZ() + 0.5,
                20, 0.5, 0.5, 0.5, 0.05);
            world.playSound(null, returnPos.getX(), returnPos.getY(), returnPos.getZ(),
                net.minecraft.sound.SoundEvents.ENTITY_VILLAGER_HURT,
                net.minecraft.sound.SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 0.8f, 0L);
        }

        manager.saveNPCs();
    }

    /**
     * Despawnt die Entity eines Expeditions-Mitglieds beim Aufbruch (Ankunft am Marker via
     * GoToPointGoal, spec.md Abschnitt 5): Portal-Partikel + Sound, Entity wird entfernt.
     */
    void despawnForExpeditionDeparture(WorkerNPC worker, ServerWorld world) {
        if (worker == null) return;

        UUID entityUUID = worker.getEntityUUID();
        CustomWorkerEntity entity = entityUUID != null ? manager.entities.get(entityUUID) : null;
        if (entity == null) return;

        BlockPos pos = entity.getBlockPos();
        world.spawnParticles(net.minecraft.particle.ParticleTypes.PORTAL,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            40, 0.5, 1.0, 0.5, 0.15);
        world.playSound(null, pos.getX(), pos.getY(), pos.getZ(),
            net.minecraft.sound.SoundEvents.ENTITY_ENDERMAN_TELEPORT,
            net.minecraft.sound.SoundCategory.NEUTRAL, com.chaosstream.util.SoundMix.v(1.0f), 1.0f, 0L);

        worker.setLastPosition(pos);
        manager.entities.remove(entityUUID);
        manager.entityToWorkerUUID.remove(entityUUID);
        entity.discard();
        worker.setEntityUUID(null);

        manager.saveNPCs();
    }

    /**
     * Respawnt einen NPC (nach Revival)
     */
    void respawnNPC(ServerWorld world, BlockPos pos, WorkerNPC worker) {
        LOGGER.info("Respawning NPC: {}", worker.getViewerName());

        // Spawne neue Custom Worker Entity
        CustomWorkerEntity entity = ModEntities.CUSTOM_WORKER.create(world);
        if (entity == null) return;

        entity.refreshPositionAndAngles(pos, 0.0f, 0.0f);
        entity.setCustomName(Text.literal(worker.getColoredName()));
        entity.setCustomNameVisible(true);
        entity.setPersistent();

        // Equipment
        entity.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND,
            new ItemStack(worker.getNpcClass().getHandItem()));

        world.spawnEntity(entity);

        // Wende Attribute-Modifiers an (HP, Movement Speed)
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, worker.getNpcClass(), worker.getStats());
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().applyGeneralBuffsToEntity(entity);

        // Verknüpfe
        worker.setEntityUUID(entity.getUuid());
        worker.setLastPosition(pos);
        worker.setState(WorkerNPC.WorkerState.ACTIVE);  // KRITISCH: State auf ACTIVE setzen!

        manager.workers.put(worker.getUuid(), worker);
        manager.entities.put(entity.getUuid(), entity);
        manager.entityToWorkerUUID.put(entity.getUuid(), worker.getUuid());
        manager.viewerToUUID.put(worker.getViewerName(), worker.getUuid());

        // AI
        manager.applyAI(entity, worker.getNpcClass());

        // Sync DataTracker für Client-Rendering (Nametag)
        entity.syncFromWorkerNPC(worker);

        // Effekte
        world.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            50, 0.5, 0.5, 0.5, 0.1);
        world.playSound(null, pos, SoundEvents.ITEM_TOTEM_USE,
            SoundCategory.NEUTRAL, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        manager.saveNPCs();
    }

    /**
     * Ändert die Klasse eines NPCs
     */
    boolean changeNPCClass(String viewerName, String newClassStr, boolean exact) {
        WorkerNPC worker = manager.getWorkerByViewerName(viewerName);
        if (worker == null) {
            LOGGER.warn("NPC nicht gefunden: {}", viewerName);
            return false;
        }

        NPCClass requested = NPCClass.parse(newClassStr);
        if (requested == null) {
            LOGGER.warn("Ungültige Klasse: {}", newClassStr);
            return false;
        }
        if (exact && requested.isSpecialization() && worker.getLevel() < NPCClass.SPEC_LEVEL) {
            LOGGER.warn("Spezialisierung {} erst ab Level {}", requested, NPCClass.SPEC_LEVEL);
            return false;
        }
        // MG10: Per !class bleibt die Spezialisierung, wenn dieselbe Rolle erneut gewählt wird
        NPCClass newClass = exact ? requested
            : worker.getNpcClass().getRole() == requested.getRole() ? worker.getNpcClass() : requested.baseClass();

        CustomWorkerEntity entity = manager.entities.get(worker.getEntityUUID());
        if (entity == null || !entity.isAlive()) {
            LOGGER.warn("Entity nicht gefunden oder tot");
            return false;
        }

        LOGGER.info("Klassen-Wechsel: {} → {} ({})", worker.getNpcClass(), newClass, viewerName);

        // Registriere Klassenwechsel für 10-Sekunden-Cooldown im Flow-Calculator
        TheoreticalFlowCalculator.getInstance().registerClassChange(worker.getUuid());

        // Setze neue Klasse
        worker.setNpcClass(newClass);

        // Update Name & Equipment
        entity.setCustomName(Text.literal(worker.getColoredName()));
        entity.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND,
            new ItemStack(newClass.getHandItem()));

        // Attribute neu anwenden (Klassen-HP kann sich geändert haben)
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, newClass, worker.getStats());
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().applyGeneralBuffsToEntity(entity);

        // AI neu anwenden
        manager.applyAI(entity, newClass);

        // Effekte
        if (entity.getWorld() instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(ParticleTypes.ENCHANT,
                entity.getX(), entity.getY() + 1.0, entity.getZ(),
                30, 0.5, 0.5, 0.5, 0.1);
        }

        manager.saveNPCs();
        return true;
    }

    /**
     * Teleportiert alle ACTIVE Workers zu ihren Arbeitsstellen (bei Tag-Beginn)
     */
    void teleportWorkersToWorkplaces(MinecraftServer server) {
        ServerWorld world = server.getOverworld();
        com.chaosstream.economy.WorkplaceManager workplaceManager =
            com.chaosstream.economy.WorkplaceManager.getInstance();
        int teleported = 0;

        for (WorkerNPC worker : manager.workers.values()) {
            // Nur ACTIVE Workers teleportieren
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                continue;
            }

            // NULL-Check für EntityUUID
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) {
                continue;
            }

            // Hole Entity
            CustomWorkerEntity entity = manager.entities.get(entityUUID);
            if (entity == null || !entity.isAlive()) {
                continue;
            }

            // Hole Workplace für diese Klasse
            BlockPos workplacePos = workplaceManager.getWorkplace(worker.getNpcClass());
            if (workplacePos == null) {
                LOGGER.warn("Keine Arbeitsstelle für Klasse {} gefunden!", worker.getNpcClass());
                continue;
            }

            // Teleport!
            entity.teleport(world,
                workplacePos.getX() + 0.5,
                workplacePos.getY(),
                workplacePos.getZ() + 0.5,
                java.util.Set.of(),
                entity.getYaw(),
                entity.getPitch()
            );

            // KRITISCH: Stoppe Navigation NACH Teleport (verhindert dass alte Paths weiterlaufen)
            entity.getNavigation().stop();

            // Partikel-Effekt (Teleport-Feedback)
            world.spawnParticles(ParticleTypes.PORTAL,
                workplacePos.getX() + 0.5,
                workplacePos.getY() + 1.0,
                workplacePos.getZ() + 0.5,
                20, 0.5, 0.5, 0.5, 0.1);

            teleported++;
        }

        LOGGER.info("{} Workers zu Arbeitsstellen teleportiert", teleported);
    }
}
