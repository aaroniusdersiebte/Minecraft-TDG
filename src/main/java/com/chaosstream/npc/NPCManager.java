package com.chaosstream.npc;

import com.chaosstream.GameContext;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.npc.entity.ModEntities;
import com.chaosstream.npc.goals.AutoOpenIronDoorGoal;
import com.chaosstream.npc.goals.FleeToSafetyGoal;
import com.chaosstream.npc.goals.GoToPointGoal;
import com.chaosstream.npc.goals.GoalReset;
import com.chaosstream.npc.goals.PatrolNearCoreGoal;
import com.chaosstream.npc.goals.ReloadTowerGoal;
import com.chaosstream.npc.stats.StatApplicationManager;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.chaosstream.network.NetworkHandler;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton Manager für alle Worker-NPCs
 *
 * Verantwortlich für:
 * - Spawning & Despawning
 * - Tracking (Entity ↔ WorkerNPC Verknüpfung)
 * - AI-Management (Tag/Nacht-Wechsel)
 * - Persistenz (npcs.json)
 */
public class NPCManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("NPCManager");

    // Follower-Modus (Aggressiv/Defensiv)
    public enum FollowerMode {
        AGGRESSIVE,
        DEFENSIVE
    }
    private FollowerMode followerMode = FollowerMode.AGGRESSIVE; // Default: Aggressiv

    final Map<UUID, WorkerNPC> workers = new ConcurrentHashMap<>();  // UUID → WorkerNPC
    final Map<UUID, CustomWorkerEntity> entities = new ConcurrentHashMap<>();  // EntityUUID → CustomWorkerEntity
    final Map<String, UUID> viewerToUUID = new ConcurrentHashMap<>();  // ViewerName → UUID (schneller Lookup)
    final Map<UUID, UUID> entityToWorkerUUID = new ConcurrentHashMap<>();  // EntityUUID → WorkerUUID (O(1)-Lookup für Goals)
    final Set<String> joinedViewersThisStream = ConcurrentHashMap.newKeySet();  // Permadeath-Tracking (nur RAM, nicht persistent)

    // Dirty-Flag: häufige Änderungen (XP, Kills) markieren nur, gespeichert wird periodisch
    private volatile boolean dirty = false;

    // MP9: Themen ausgelagert, teilen sich die Maps dieses Managers
    private final NpcAi ai = new NpcAi(this);
    private final NpcAiWatchdog watchdog = new NpcAiWatchdog(this);
    private final NpcLifecycle lifecycle = new NpcLifecycle(this);
    private final NpcCleanup cleanup = new NpcCleanup(this);

    private NPCManager() {
        loadNPCs();
    }

    void applyAI(CustomWorkerEntity worker, NPCClass npcClass) {
        ai.applyAI(worker, npcClass);
    }

    public static NPCManager getInstance() {
        return GameContext.get(NPCManager.class, NPCManager::new);
    }

    // ==================== SYNCED DATA UPDATES ====================

    /**
     * Aktualisiert die DataTracker-Werte aller aktiven NPCs
     * Wird alle 10 Ticks aufgerufen (2x pro Sekunde)
     */
    public void tickSyncedData() {
        for (WorkerNPC worker : workers.values()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;

            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) continue;

            CustomWorkerEntity entity = entities.get(entityUUID);
            if (entity == null || !entity.isAlive()) continue;

            // Sync Level (falls sich geändert hat)
            if (entity.getSyncedLevel() != worker.getLevel()) {
                entity.setSyncedLevel(worker.getLevel());
            }

            // Activity basierend auf aktuellem Zustand
            String newActivity = determineActivity(worker, entity);
            if (!newActivity.equals(entity.getSyncedActivity())) {
                entity.setSyncedActivity(newActivity);
            }
        }
    }

    /**
     * Bestimmt die aktuelle Activity eines NPCs
     */
    private String determineActivity(WorkerNPC worker, CustomWorkerEntity entity) {
        // Priorität 1: Fighting (wenn inCombat Flag gesetzt)
        if (worker.isInCombat()) {
            return "Fighting";
        }

        // Priorität 2: Following
        if (worker.isFollowing()) {
            return "Following";
        }

        // Priorität 3: Klassen-spezifische Aktivitäten
        NPCClass npcClass = worker.getNpcClass();
        return switch (npcClass) {
            case HEALER, MEDIC -> "Healing";
            case ALCHEMIST -> "Brewing";
            case CRAFTER -> "Crafting";
            case SMITH -> "Smithing";
            case BUILDER -> "Building";
            case GATHERER -> "Collecting";
            case MINER -> "Mining";
            case FARMER -> "Farming";
            case FIGHTER, GUARDIAN, BERSERKER -> "Guarding";
        };
    }

    // ==================== FOLLOWER MODE ====================

    /**
     * Schaltet den Follower-Modus um (Aggressiv/Defensiv)
     * Wird vom NetworkHandler aufgerufen, wenn der Spieler den Hotkey drückt
     *
     * FIX: Goals werden NICHT mehr neu erstellt! Die FollowerCombatGoal und FollowPlayerGoal
     * lesen den Modus bereits dynamisch via updateDistancesFromMode().
     * Das Neuladen der Goals während eines aktiven Kampfes brachte den GoalSelector
     * in einen inkonsistenten Zustand (NPC "froze").
     */
    public void toggleFollowerMode(net.minecraft.server.network.ServerPlayerEntity player) {
        this.followerMode = (this.followerMode == FollowerMode.AGGRESSIVE) ? FollowerMode.DEFENSIVE : FollowerMode.AGGRESSIVE;
        LOGGER.info("Follower-Modus umgeschaltet zu: {} (Goals werden NICHT neu erstellt)", this.followerMode);

        // FIX: KEINE Goal-Neuerstellung mehr!
        // Die bestehenden Goals passen sich automatisch an den neuen Modus an
        // via updateDistancesFromMode() in canStart(), shouldContinue() und tick().

        // Sende HUD-Update an Client
        sendFollowerHUD(player);
    }

    /**
     * Gibt den aktuellen Follower-Modus zurück
     */
    public FollowerMode getFollowerMode() {
        return this.followerMode;
    }

    /**
     * Sendet aktuellen Follower-Modus + HP-Daten an einen Spieler (für HUD).
     * Kann jederzeit aufgerufen werden (assign, unassign, periodic tick).
     */
    public void sendFollowerHUD(net.minecraft.server.network.ServerPlayerEntity player) {
        List<com.chaosstream.network.FollowerModePacket.FollowerInfo> infos = new ArrayList<>();
        for (WorkerNPC w : FollowerManager.getInstance().getAllFollowers()) {
            if (!player.getUuid().equals(w.getFollowerOf())) continue;
            CustomWorkerEntity entity = getEntity(w.getEntityUUID());
            int currentHp = entity != null ? (int) entity.getHealth() : 20;
            int maxHp = entity != null ? (int) entity.getMaxHealth() : 20;
            infos.add(new com.chaosstream.network.FollowerModePacket.FollowerInfo(
                w.getViewerName(), currentHp, maxHp));
        }
        NetworkHandler.sendFollowerModeToClient(player, this.followerMode == FollowerMode.AGGRESSIVE, infos);
    }

    // ==================== SPAWNING ====================

    /**
     * Spawnt einen neuen Worker-NPC
     *
     * @param world ServerWorld
     * @param pos Spawn-Position
     * @param viewerName Twitch-Username
     * @param npcClass NPC-Klasse
     * @return WorkerNPC Objekt oder null bei Fehler
     */
    public WorkerNPC spawnWorker(ServerWorld world, BlockPos pos, String viewerName, NPCClass npcClass) {
        // DEBUG: Zeige aktuellen Stand der Maps
        LOGGER.info("[DEBUG] spawnWorker aufgerufen für: '{}', workers.size={}, viewerToUUID.size={}",
            viewerName, workers.size(), viewerToUUID.size());
        LOGGER.info("[DEBUG] viewerToUUID enthält '{}': {}", viewerName, viewerToUUID.containsKey(viewerName));

        // Check 1: Hat Viewer schon gejoint diesen Stream? (Permadeath-Schutz)
        if (hasJoinedThisStream(viewerName)) {
            LOGGER.warn("Viewer {} hat bereits gejoint diesen Stream! (Permadeath)", viewerName);
            return null;
        }

        // Check 2: Existiert Worker bereits? (INACTIVE oder DEAD)
        WorkerNPC existingWorker = getWorkerByViewerName(viewerName);
        LOGGER.info("[DEBUG] existingWorker für '{}': {}", viewerName, existingWorker != null ? "GEFUNDEN (State: " + existingWorker.getState() + ")" : "NULL");
        if (existingWorker != null) {
            // Check State
            if (existingWorker.getState() == WorkerNPC.WorkerState.DEAD) {
                LOGGER.warn("Viewer {} ist tot! Muss warten bis Server-Neustart.", viewerName);
                return null;  // ❌ Tot = blockiert
            } else if (existingWorker.getState() == WorkerNPC.WorkerState.INACTIVE) {
                // Reaktivieren mit neuer Klasse!
                LOGGER.info("Worker {} ist INACTIVE - reaktiviere mit neuer Klasse {}...", viewerName, npcClass);
                // MG10: Gleiche Rolle → Spezialisierung bleibt, nur ein Rollenwechsel ersetzt die Klasse
                if (existingWorker.getNpcClass().getRole() != npcClass.getRole()) {
                    existingWorker.setNpcClass(npcClass);
                }
                return reactivateWorker(world, pos, existingWorker);
            }
        }

        // Neuer Worker: Erstelle komplett neu
        WorkerNPC worker = new WorkerNPC(viewerName, npcClass);
        worker.setState(WorkerNPC.WorkerState.ACTIVE);
        com.chaosstream.season.SeasonManager.getInstance().applyStartBonus(worker); // MG8

        // Spawne Custom Worker Entity
        CustomWorkerEntity entity = ModEntities.CUSTOM_WORKER.create(world);
        if (entity == null) {
            LOGGER.error("Konnte CustomWorkerEntity nicht erstellen!");
            return null;
        }

        // Setze Position & Eigenschaften
        entity.refreshPositionAndAngles(pos, 0.0f, 0.0f);
        entity.setCustomName(Text.literal(worker.getColoredName()));
        entity.setCustomNameVisible(true);
        entity.setPersistent();

        // Gib Item in Hand
        entity.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND,
            new ItemStack(npcClass.getHandItem()));

        // Spawn in World
        boolean spawned = world.spawnEntity(entity);
        if (!spawned) {
            LOGGER.error("world.spawnEntity() FAILED für Worker {} an Position {}!", viewerName, pos);
            return null;
        }
        LOGGER.info("CustomWorkerEntity erfolgreich gespawnt an Position: {}", pos);

        // Wende Attribute-Modifiers an (HP, Movement Speed)
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, worker.getNpcClass(), worker.getStats());
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().applyGeneralBuffsToEntity(entity);

        // Verknüpfe Entity mit WorkerNPC
        worker.setEntityUUID(entity.getUuid());
        worker.setLastPosition(pos);

        // Registriere in Maps
        workers.put(worker.getUuid(), worker);
        entities.put(entity.getUuid(), entity);
        entityToWorkerUUID.put(entity.getUuid(), worker.getUuid());
        viewerToUUID.put(viewerName, worker.getUuid());

        // Wende AI an (Tag oder Nacht)
        ai.applyAI(entity, npcClass);

        // Sync DataTracker für Client-Rendering (Nametag)
        entity.syncFromWorkerNPC(worker);

        // Spawn-Effekte
        playSpawnEffects(world, pos, npcClass);

        // Markiere als gejoint (Permadeath-Tracking)
        joinedViewersThisStream.add(viewerName);
        ViewerLoyalty.recordAttendance(viewerName);

        // Speichere
        saveNPCs();

        LOGGER.info("Worker-NPC spawned: {} ({})", viewerName, npcClass.getDisplayName());
        return worker;
    }

    /**
     * Reaktiviert einen INACTIVE Worker (nach Server-Neustart)
     * Stats bleiben erhalten!
     */
    private WorkerNPC reactivateWorker(ServerWorld world, BlockPos pos, WorkerNPC worker) {
        LOGGER.info("Reaktiviere Worker: {} (Stats: {} Kills, {} Damage)",
            worker.getViewerName(), worker.getKills(), worker.getDamageDealt());

        // Spawne neue Custom Worker Entity
        CustomWorkerEntity entity = ModEntities.CUSTOM_WORKER.create(world);
        if (entity == null) {
            LOGGER.error("Konnte CustomWorkerEntity nicht erstellen!");
            return null;
        }

        // Setze Position & Eigenschaften
        entity.refreshPositionAndAngles(pos, 0.0f, 0.0f);
        entity.setCustomName(Text.literal(worker.getColoredName()));
        entity.setCustomNameVisible(true);
        entity.setPersistent();

        // Gib Item in Hand
        entity.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND,
            new ItemStack(worker.getNpcClass().getHandItem()));

        // Spawn in World
        boolean spawned = world.spawnEntity(entity);
        if (!spawned) {
            LOGGER.error("world.spawnEntity() FAILED für Worker {}!", worker.getViewerName());
            return null;
        }

        // Wende Attribute-Modifiers an (HP, Movement Speed)
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, worker.getNpcClass(), worker.getStats());
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().applyGeneralBuffsToEntity(entity);

        // Update Worker-Daten
        worker.setEntityUUID(entity.getUuid());
        worker.setLastPosition(pos);
        worker.setState(WorkerNPC.WorkerState.ACTIVE);

        // Registriere Entity in Map
        entities.put(entity.getUuid(), entity);
        entityToWorkerUUID.put(entity.getUuid(), worker.getUuid());

        // Wende AI an (Tag oder Nacht)
        ai.applyAI(entity, worker.getNpcClass());

        // Sync DataTracker für Client-Rendering (Nametag)
        entity.syncFromWorkerNPC(worker);

        // Spawn-Effekte
        playSpawnEffects(world, pos, worker.getNpcClass());

        // Markiere als gejoint (Permadeath-Tracking)
        joinedViewersThisStream.add(worker.getViewerName());
        ViewerLoyalty.recordAttendance(worker.getViewerName());

        // Speichere
        saveNPCs();

        LOGGER.info("Worker reaktiviert: {} ({})", worker.getViewerName(), worker.getNpcClass().getDisplayName());
        return worker;
    }

    /**
     * Spawn-Effekte (Partikel + Sound)
     */
    private void playSpawnEffects(ServerWorld world, BlockPos pos, NPCClass npcClass) {
        // Partikel basierend auf Klasse
        net.minecraft.particle.DefaultParticleType particle = switch (npcClass.getRole()) {
            case FIGHTER -> ParticleTypes.FLAME;
            case GATHERER -> ParticleTypes.HAPPY_VILLAGER;
            case CRAFTER -> ParticleTypes.END_ROD;
            case HEALER -> ParticleTypes.HEART;
        };

        world.spawnParticles(particle, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            30, 0.5, 0.5, 0.5, 0.1);

        // Sound
        world.playSound(null, pos, SoundEvents.ENTITY_VILLAGER_YES,
            SoundCategory.NEUTRAL, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);
    }

    // ==================== TRACKING & LOOKUP ====================

    /**
     * Gibt WorkerNPC anhand Entity-UUID zurück (O(1) via Reverse-Map)
     */
    public WorkerNPC getWorkerByEntityUUID(UUID entityUUID) {
        if (entityUUID == null) return null;
        UUID workerUUID = entityToWorkerUUID.get(entityUUID);
        return workerUUID != null ? workers.get(workerUUID) : null;
    }

    /** MG8: Level, XP und Stats aller NPCs auf Anfang (neue Saison), Start-Bonus anwenden. */
    public void resetProgression() {
        for (WorkerNPC worker : workers.values()) {
            worker.setXP(0);
            worker.setLevel(1);
            // MG10: Spezialisierung gilt nur ab Level 10
            worker.setNpcClass(worker.getNpcClass().baseClass());
            for (com.chaosstream.npc.stats.NPCStat stat : com.chaosstream.npc.stats.NPCStat.values()) {
                worker.getStats().setStat(stat, 0);
            }
            com.chaosstream.season.SeasonManager.getInstance().applyStartBonus(worker);
            refreshClass(worker);
        }
        saveNPCs();
    }

    /**
     * MG10: Spezialisiert den NPC eines Zuschauers ({@code !spec 1/2}).
     *
     * @param choice 1 oder 2 (Reihenfolge von {@link NPCClass#specializations()})
     * @return null bei Erfolg, sonst "no_npc", "level_too_low" oder "invalid_choice"
     */
    public String specialize(String viewerName, int choice) {
        WorkerNPC worker = getWorkerByViewerName(viewerName);
        if (worker == null || worker.getState() == WorkerNPC.WorkerState.DEAD) return "no_npc";
        if (worker.getLevel() < NPCClass.SPEC_LEVEL) return "level_too_low";
        List<NPCClass> options = worker.getNpcClass().specializations();
        if (choice < 1 || choice > options.size()) return "invalid_choice";
        worker.setNpcClass(options.get(choice - 1));
        refreshClass(worker);
        saveNPCs();
        return null;
    }

    /** Name, Hand-Item, Attribute und KI nach einem Klassenwechsel neu setzen (falls Entity da). */
    void refreshClass(WorkerNPC worker) {
        CustomWorkerEntity entity = getEntityByWorkerUUID(worker.getUuid());
        if (entity == null || !entity.isAlive()) return;
        NPCClass npcClass = worker.getNpcClass();
        entity.setCustomName(net.minecraft.text.Text.literal(worker.getColoredName()));
        entity.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND,
            new net.minecraft.item.ItemStack(npcClass.getHandItem()));
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, npcClass, worker.getStats());
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().applyGeneralBuffsToEntity(entity);
        if (!worker.isOnExpedition()) safeResetAI(entity, npcClass);
    }

    /**
     * Gibt WorkerNPC anhand Viewer-Name zurück
     */
    public WorkerNPC getWorkerByViewerName(String viewerName) {
        UUID uuid = viewerToUUID.get(viewerName);
        return uuid != null ? workers.get(uuid) : null;
    }

    /**
     * Gibt Worker anhand Worker-UUID zurück
     */
    public WorkerNPC getWorkerByUUID(UUID workerUUID) {
        return workers.get(workerUUID);
    }

    /**
     * Gibt CustomWorkerEntity anhand Entity-UUID zurück (Alias für getEntityByUUID)
     */
    public CustomWorkerEntity getEntity(UUID entityUUID) {
        if (entityUUID == null) return null;
        return entities.get(entityUUID);
    }

    /**
     * Checked ob ein Viewer schon gejoint hat diesen Stream (Permadeath-Schutz)
     */
    public boolean hasJoinedThisStream(String viewerName) {
        return joinedViewersThisStream.contains(viewerName);
    }

    /**
     * Gibt CustomWorkerEntity anhand UUID zurück
     */
    public CustomWorkerEntity getEntityByUUID(UUID entityUUID) {
        return entities.get(entityUUID);
    }

    /**
     * Gibt CustomWorkerEntity anhand Worker-UUID zurück
     * (Geht über WorkerNPC → EntityUUID → Entity)
     */
    public CustomWorkerEntity getEntityByWorkerUUID(UUID workerUUID) {
        WorkerNPC worker = workers.get(workerUUID);
        if (worker == null || worker.getEntityUUID() == null) {
            return null;
        }
        return entities.get(worker.getEntityUUID());
    }

    /**
     * Entfernt Entity aus der internen Map (für Cleanup)
     */
    public void unregisterEntity(UUID entityUUID) {
        if (entityUUID != null) {
            entities.remove(entityUUID);
            entityToWorkerUUID.remove(entityUUID);
        }
    }

    /**
     * Markiert Worker als TOT (wird beim Despawn/Entity-Tod aufgerufen)
     * Worker kann sich nicht neu spawnen bis Server-Neustart
     */
    public void markWorkerDead(UUID workerUUID) {
        WorkerNPC worker = workers.get(workerUUID);
        if (worker != null) {
            // NEU: Follower-Cleanup (muss VOR setState passieren)
            if (worker.isFollowing()) {
                FollowerManager.getInstance().onFollowerDeath(workerUUID);
            }

            worker.setState(WorkerNPC.WorkerState.DEAD);
            worker.resetTransientBuffs();

            // Entferne Entity-Mapping
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID != null) {
                entities.remove(entityUUID);
                entityToWorkerUUID.remove(entityUUID);
            }

            LOGGER.info("Worker {} ist gestorben (State: DEAD)", worker.getViewerName());
            saveNPCs();
        }
    }

    /**
     * Gibt alle Workers zurück
     */
    public Collection<WorkerNPC> getAllWorkers() {
        return workers.values();
    }

    /**
     * Gibt Anzahl ACTIVE Workers pro Klasse zurück
     * (INACTIVE, DEAD und FOLLOWER Workers werden NICHT gezählt!)
     */
    public Map<NPCClass, Integer> getWorkerCountByClass() {
        Map<NPCClass, Integer> counts = new HashMap<>();
        for (NPCClass npcClass : NPCClass.values()) {
            counts.put(npcClass, 0);
        }

        for (WorkerNPC worker : workers.values()) {
            // ⚠️ Nur ACTIVE Workers zählen (keine Follower!)
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE && !worker.isFollowing()) {
                counts.put(worker.getNpcClass(), counts.get(worker.getNpcClass()) + 1);
            }
        }

        return counts;
    }

    // ==================== AI-MANAGEMENT ====================

    /**
     * Wendet Tag-AI an (Arbeiten)
     *
     * NEU: FleeToSafetyGoal (P0) + AutoOpenIronDoorGoal (P11)
     */
    public void applyWorkModeAI(CustomWorkerEntity worker, NPCClass npcClass) {
        ai.applyWorkModeAI(worker, npcClass);
    }

    /**
     * Wendet Nacht-AI an (Kämpfen ODER Reloading für Blacksmith)
     *
     * NEU: FleeToSafetyGoal (P0) + PatrolNearCoreGoal (P2) + AutoOpenIronDoorGoal (P11)
     * BLACKSMITH: Spezielle AI mit ReloadTowerGoal statt Combat!
     */
    public void applyCombatModeAI(CustomWorkerEntity worker, NPCClass npcClass) {
        ai.applyCombatModeAI(worker, npcClass);
    }

    /**
     * Wendet Follower-AI an (wird von FollowerManager aufgerufen)
     * Follower behalten ihre AI bei Tag/Nacht-Wechsel!
     *
     * NEU: FleeToSafetyGoal (P0) + AutoOpenIronDoorGoal (P11)
     */
    public void applyFollowerAI(CustomWorkerEntity entity) {
        ai.applyFollowerAI(entity);
    }

    /**
     * Sicherer AI-Reset: stoppt laufende UND verwaiste Goals ({@link GoalReset}) und setzt die
     * zum aktuellen Zustand passende KI neu (Follower / Nacht / Tag).
     *
     * @param entity   NPC-Entity
     * @param npcClass Klasse des NPCs
     */
    public void safeResetAI(CustomWorkerEntity entity, NPCClass npcClass) {
        ai.safeResetAI(entity, npcClass);
    }

    // ==================== KI-WATCHDOG (Freeze-Erkennung) ====================

    /**
     * KI-Watchdog (alle 5 s vom Server-Tick): erkennt eingefrorene NPCs und setzt deren KI zurück.
     * <ul>
     *   <li>Verwaiste Control-Belegung (Goal läuft, ist aber nicht mehr registriert) → sofort Reset</li>
     *   <li>Kampf-NPC mit Gegner in Reichweite, aber kein Kampf-Goal aktiv, keine Navigation und
     *       keine Bewegung über 2 Prüfungen → Reset</li>
     * </ul>
     * Räumt außerdem die Anti-Zerg-Zählung (tote/entladene Gegner) auf.
     *
     * @param server Server
     */
    public void tickAiWatchdog(MinecraftServer server) {
        watchdog.tickAiWatchdog(server);
    }

    /** @return Anzahl automatischer KI-Resets seit Serverstart (für /chaos perf o. ä.) */
    public int getWatchdogResets() {
        return watchdog.getWatchdogResets();
    }

    /**
     * Wechselt alle NPCs zu Tag-AI (Arbeiten)
     */
    public void switchAllToWorkMode(MinecraftServer server) {
        ai.switchAllToWorkMode(server);
    }

    /**
     * Wechselt alle NPCs zu Nacht-AI (Kämpfen)
     */
    public void switchAllToCombatMode(MinecraftServer server) {
        ai.switchAllToCombatMode(server);
    }

    /**
     * Bei Sonnenaufgang: jeder noch lebende NPC hat eine Nacht mehr überlebt.
     */
    public void countSurvivedDay() {
        for (WorkerNPC worker : workers.values()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;
            worker.setDaysSurvived(worker.getDaysSurvived() + 1);
            // Hält den Stream-Zähler bei langen Streams aktuell (kein Doppelzählen)
            ViewerLoyalty.recordAttendance(worker.getViewerName());
        }
        saveNPCs();
    }

    /**
     * Teleportiert alle ACTIVE Workers zu ihren Arbeitsstellen (bei Tag-Beginn)
     */
    public void teleportWorkersToWorkplaces(MinecraftServer server) {
        lifecycle.teleportWorkersToWorkplaces(server);
    }

    // ==================== DEATH & REVIVAL ====================

    /**
     * Wird aufgerufen wenn ein NPC stirbt
     * Fügt ihn zur Revival-Queue hinzu (kann tagsüber wiederbelebt werden)
     */
    public void onNPCDeath(UUID entityUUID, ServerWorld world) {
        lifecycle.onNPCDeath(entityUUID, world);
    }

    /**
     * Wird aufgerufen wenn ein NPC während einer Expedition stirbt (spec.md Abschnitt 7).
     * Analog {@link #onNPCDeath}, aber ohne lebende Entity (bereits beim Expeditions-Start
     * entfernt) - landet wie ein Nacht-Tod in der Revival-Queue.
     */
    public void onExpeditionDeath(WorkerNPC worker, ServerWorld world) {
        lifecycle.onExpeditionDeath(worker, world);
    }

    /**
     * Wird aufgerufen wenn ein NPC eine Expedition überlebt (Erfolg oder Verletzt, spec.md
     * Abschnitt 7). Respawnt die Entity am Marker, falls sie beim Aufbruch despawnt wurde,
     * inkl. je nach Ausgang unterschiedlichem Partikel-/Sound-Feedback.
     */
    public void onExpeditionReturn(WorkerNPC worker, ServerWorld world, BlockPos returnPos, boolean successful) {
        lifecycle.onExpeditionReturn(worker, world, returnPos, successful);
    }

    /**
     * Despawnt die Entity eines Expeditions-Mitglieds beim Aufbruch (Ankunft am Marker via
     * GoToPointGoal, spec.md Abschnitt 5): Portal-Partikel + Sound, Entity wird entfernt.
     */
    public void despawnForExpeditionDeparture(WorkerNPC worker, ServerWorld world) {
        lifecycle.despawnForExpeditionDeparture(worker, world);
    }

    /**
     * Respawnt einen NPC (nach Revival)
     */
    public void respawnNPC(ServerWorld world, BlockPos pos, WorkerNPC worker) {
        lifecycle.respawnNPC(world, pos, worker);
    }

    // ==================== KLASSEN-WECHSEL ====================

    /**
     * Ändert die Klasse eines NPCs
     */
    public boolean changeNPCClass(String viewerName, String newClassStr) {
        return lifecycle.changeNPCClass(viewerName, newClassStr, false);
    }

    /**
     * Admin-GUI: setzt genau die angeforderte Klasse, auch Spezialisierung oder zurück zur Basisrolle.
     *
     * @return false auch, wenn für eine Spezialisierung das Level fehlt
     */
    public boolean setNPCClass(String viewerName, String newClassStr) {
        return lifecycle.changeNPCClass(viewerName, newClassStr, true);
    }

    // ==================== CLEANUP ====================

    /**
     * Entfernt ALLE CustomWorkerEntity-Entities aus der Welt
     * Worker-Daten (Level, XP, Stats) bleiben in den Maps erhalten!
     * Wird beim Server-Stop und Player-Disconnect aufgerufen
     */
    public void despawnAllWorkers(MinecraftServer server) {
        cleanup.despawnAllWorkers(server);
    }

    /**
     * Entfernt alle verwaisten Villager-Entities beim Server-Start
     * (Villager die nicht zu einem ACTIVE Worker gehören)
     */
    public void cleanupOrphanedWorkers(ServerWorld world) {
        cleanup.cleanupOrphanedWorkers(world);
    }

    // ==================== PERSISTENZ ====================

    /**
     * Markiert die NPC-Daten als geändert - gespeichert wird periodisch via saveIfDirty().
     * Für häufige Änderungen (XP, Kills) statt saveNPCs() verwenden!
     */
    public void markDirty() {
        dirty = true;
    }

    /**
     * Speichert nur wenn Änderungen vorliegen (Dirty-Flag).
     * Wird periodisch vom Server-Tick aufgerufen (alle 30 Sekunden).
     */
    public void saveIfDirty() {
        if (dirty) {
            saveNPCs();
        }
    }

    /**
     * Speichert alle NPCs in npcs.json
     */
    public void saveNPCs() {
        dirty = false;
        try {
            // MP3: JSON-Format liegt in NPCPersistence
            NPCPersistence.save(workers.values());
            LOGGER.debug("NPCs gespeichert: {} Workers", workers.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der NPCs", e);
        }
    }

    /**
     * Lädt alle NPCs aus npcs.json
     */
    private void loadNPCs() {
        try {
            for (WorkerNPC worker : NPCPersistence.load()) {
                workers.put(worker.getUuid(), worker);
                viewerToUUID.put(worker.getViewerName(), worker.getUuid());
                // ❌ entities.put() NICHT aufrufen! (keine Entity beim Laden)

                LOGGER.info("Worker geladen (INACTIVE): {} (Level {}, {} XP, {} Kills, {} Damage)",
                    worker.getViewerName(), worker.getLevel(), worker.getXP(), worker.getKills(), worker.getDamageDealt());
            }
            LOGGER.info("NPCs geladen: {} Workers, viewerToUUID: {}", workers.size(), viewerToUUID.keySet());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der NPCs", e);
        }
    }
}
