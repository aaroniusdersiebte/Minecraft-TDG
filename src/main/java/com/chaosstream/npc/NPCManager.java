package com.chaosstream.npc;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.TheoreticalFlowCalculator;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.npc.entity.ModEntities;
import com.chaosstream.npc.goals.AutoOpenIronDoorGoal;
import com.chaosstream.npc.goals.CombatGoals;
import com.chaosstream.npc.goals.FleeToSafetyGoal;
import com.chaosstream.npc.goals.FollowerGoals;
import com.chaosstream.npc.goals.PatrolNearCoreGoal;
import com.chaosstream.npc.goals.ReloadTowerGoal;
import com.chaosstream.npc.goals.SupportGoals;
import com.chaosstream.npc.goals.WorkGoals;
import com.chaosstream.npc.stats.StatApplicationManager;
import com.chaosstream.npc.stats.StatContainer;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.passive.VillagerEntity; // Behalten für Cleanup alter Entities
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

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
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
    private static NPCManager instance;

    // Follower-Modus (Aggressiv/Defensiv)
    public enum FollowerMode {
        AGGRESSIVE,
        DEFENSIVE
    }
    private FollowerMode followerMode = FollowerMode.AGGRESSIVE; // Default: Aggressiv

    private final Map<UUID, WorkerNPC> workers = new ConcurrentHashMap<>();  // UUID → WorkerNPC
    private final Map<UUID, CustomWorkerEntity> entities = new ConcurrentHashMap<>();  // EntityUUID → CustomWorkerEntity
    private final Map<String, UUID> viewerToUUID = new ConcurrentHashMap<>();  // ViewerName → UUID (schneller Lookup)
    private final Set<String> joinedViewersThisStream = ConcurrentHashMap.newKeySet();  // Permadeath-Tracking (nur RAM, nicht persistent)

    private static final String DATA_FILE = "npcs.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private NPCManager() {
        loadNPCs();
    }

    public static NPCManager getInstance() {
        if (instance == null) {
            instance = new NPCManager();
        }
        return instance;
    }

    /**
     * Reset für Server-Neustart (Singleton muss neu laden)
     * Wird von ChaosMod.SERVER_STARTED aufgerufen
     * WICHTIG: Kein saveNPCs() hier! Die Map könnte leer sein nach Server-Stop.
     * Speichern passiert in SERVER_STOPPING.
     */
    public static void resetInstance() {
        if (instance != null) {
            LOGGER.info("[DEBUG] resetInstance: Alte Instanz hatte {} workers, {} viewerToUUID",
                instance.workers.size(), instance.viewerToUUID.size());
        }
        LOGGER.info("NPCManager Reset - Singleton wird zurückgesetzt...");
        instance = null;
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
        switch (npcClass) {
            case HEALER:
                return "Healing";
            case BUILDER:
                return "Building";
            case STONE_MINER, IRON_MINER, GOLD_MINER:
                return "Mining";
            case FARMER:
                return "Farming";
            case MUSHROOM_COLLECTOR, WOOD_COLLECTOR:
                return "Collecting";
            case COOK:
                return "Cooking";
            case BLACKSMITH:
                return "Smithing";
            case ALCHEMIST:
                return "Brewing";
            case BLASTER:
                return "Crafting";
            default:
                return "Working";
        }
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

        // Feedback an den Spieler senden
        String messageKey = this.followerMode == FollowerMode.AGGRESSIVE ? "message.chaosstream.follower.mode_aggressive" : "message.chaosstream.follower.mode_defensive";
        player.sendMessage(Text.translatable(messageKey), false);

        // FIX: KEINE Goal-Neuerstellung mehr!
        // Die bestehenden Goals passen sich automatisch an den neuen Modus an
        // via updateDistancesFromMode() in canStart(), shouldContinue() und tick().

        // Sende HUD-Update an Client
        int followerCount = (int) FollowerManager.getInstance().getAllFollowers().stream()
            .filter(w -> player.getUuid().equals(w.getFollowerOf()))
            .count();
        NetworkHandler.sendFollowerModeToClient(player, this.followerMode == FollowerMode.AGGRESSIVE, followerCount);
    }

    /**
     * Gibt den aktuellen Follower-Modus zurück
     */
    public FollowerMode getFollowerMode() {
        return this.followerMode;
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
                existingWorker.setNpcClass(npcClass);  // Klasse vor Reaktivierung aktualisieren
                return reactivateWorker(world, pos, existingWorker);
            }
        }

        // Neuer Worker: Erstelle komplett neu
        WorkerNPC worker = new WorkerNPC(viewerName, npcClass);
        worker.setState(WorkerNPC.WorkerState.ACTIVE);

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
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, worker.getStats());

        // Verknüpfe Entity mit WorkerNPC
        worker.setEntityUUID(entity.getUuid());
        worker.setLastPosition(pos);

        // Registriere in Maps
        workers.put(worker.getUuid(), worker);
        entities.put(entity.getUuid(), entity);
        viewerToUUID.put(viewerName, worker.getUuid());

        // Wende AI an (Tag oder Nacht)
        applyAI(entity, npcClass);

        // Sync DataTracker für Client-Rendering (Nametag)
        entity.syncFromWorkerNPC(worker);

        // Spawn-Effekte
        playSpawnEffects(world, pos, npcClass);

        // Markiere als gejoint (Permadeath-Tracking)
        joinedViewersThisStream.add(viewerName);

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
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, worker.getStats());

        // Update Worker-Daten
        worker.setEntityUUID(entity.getUuid());
        worker.setLastPosition(pos);
        worker.setState(WorkerNPC.WorkerState.ACTIVE);

        // Registriere Entity in Map
        entities.put(entity.getUuid(), entity);

        // Wende AI an (Tag oder Nacht)
        applyAI(entity, worker.getNpcClass());

        // Sync DataTracker für Client-Rendering (Nametag)
        entity.syncFromWorkerNPC(worker);

        // Spawn-Effekte
        playSpawnEffects(world, pos, worker.getNpcClass());

        // Markiere als gejoint (Permadeath-Tracking)
        joinedViewersThisStream.add(worker.getViewerName());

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
        net.minecraft.particle.DefaultParticleType particle = switch (npcClass) {
            case STONE_MINER, IRON_MINER, GOLD_MINER, BUILDER -> ParticleTypes.END_ROD;
            case FARMER -> ParticleTypes.HAPPY_VILLAGER;
            case COOK -> ParticleTypes.FLAME;
            case BLACKSMITH -> ParticleTypes.SMOKE;
            case ALCHEMIST -> ParticleTypes.ENCHANT;
            case HEALER -> ParticleTypes.HEART;
            case MUSHROOM_COLLECTOR -> ParticleTypes.WITCH;       // NEU: Lila Partikel
            case WOOD_COLLECTOR -> ParticleTypes.COMPOSTER;       // NEU: Holz-Partikel
            case BLASTER -> ParticleTypes.EXPLOSION;              // NEU: Explosions-Partikel
        };

        world.spawnParticles(particle, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            30, 0.5, 0.5, 0.5, 0.1);

        // Sound
        world.playSound(null, pos, SoundEvents.ENTITY_VILLAGER_YES,
            SoundCategory.NEUTRAL, 1.0f, 1.0f);
    }

    // ==================== TRACKING & LOOKUP ====================

    /**
     * Gibt WorkerNPC anhand Entity-UUID zurück
     */
    public WorkerNPC getWorkerByEntityUUID(UUID entityUUID) {
        for (WorkerNPC worker : workers.values()) {
            if (entityUUID.equals(worker.getEntityUUID())) {
                return worker;
            }
        }
        return null;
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
     * Wendet AI an basierend auf Klasse und Tageszeit
     */
    private void applyAI(CustomWorkerEntity worker, NPCClass npcClass) {
        // Cleare existierende Goals
        worker.goalSelector.clear(goal -> true);

        // KEIN Brain-System mehr nötig - CustomWorkerEntity nutzt GoalSelector nativ!

        // Wende Tag-AI an (Default beim Spawn)
        applyWorkModeAI(worker, npcClass);

        LOGGER.debug("Initial AI angewandt für {} (Tag-Modus)", npcClass.getDisplayName());
    }

    /**
     * Wendet Tag-AI an (Arbeiten)
     *
     * NEU: FleeToSafetyGoal (P0) + AutoOpenIronDoorGoal (P11)
     */
    public void applyWorkModeAI(CustomWorkerEntity worker, NPCClass npcClass) {
        // Cleare Goals (remove all)
        worker.goalSelector.clear(goal -> true);

        // KEIN Brain-System mehr nötig!

        // KRITISCH: Stoppe Navigation beim AI-Wechsel (verhindert dass alte Paths weiterlaufen)
        worker.getNavigation().stop();

        // Hole Workplace-Position für Binding-Goals
        com.chaosstream.economy.WorkplaceManager wpManager = com.chaosstream.economy.WorkplaceManager.getInstance();
        BlockPos workplace = wpManager.getWorkplace(npcClass);

        // ========== PRIORITÄT 0: HÖCHSTE - FLUCHT ==========
        // Flucht bei kritischer HP (unterbricht ALLES)
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));

        // ========== PRIORITÄT 1: KAMPF (NICHT für Schmied!) ==========
        // Greife Mobs an (auch tagsüber!) - HÖHERE Priorität als Arbeit!
        // ABER: Schmied hat Tower-Reload als höchste Priorität!
        if (npcClass != NPCClass.BLACKSMITH) {
            worker.goalSelector.add(1, new CombatGoals.AttackHostileMobsGoal(worker, npcClass));
        }

        // ========== PRIORITÄT 2: WORKPLACE-BINDING ==========
        // ABER: Builder muss mobil sein um Wände zu reparieren → KEIN StayAtWorkplace!
        // ABER: Schmied muss mobil sein um Türme nachzuladen → KEIN StayAtWorkplace!
        // FIX: Priorität 2 statt 0, damit Kampf Vorrang hat!
        if (workplace != null && npcClass != NPCClass.BUILDER && npcClass != NPCClass.BLACKSMITH) {
            worker.goalSelector.add(2, new WorkGoals.StayAtWorkplaceGoal(worker, workplace));

            // Priorität 4: Wandere in kleinem Radius (Idle-Animation, niedrige Priorität)
            worker.goalSelector.add(4, new WorkGoals.WanderNearWorkplaceGoal(worker, workplace));
        }

        // ========== PRIORITÄT 3: ARBEIT ==========
        // Klassen-spezifische Tag-AI (nach Kampf und Workplace-Binding)
        switch (npcClass) {
            // SAMMLER: Gehe zu Workplace, sammle Ressourcen
            case STONE_MINER, IRON_MINER, GOLD_MINER, FARMER,
                 MUSHROOM_COLLECTOR, WOOD_COLLECTOR -> {  // NEU: Pilz- und Holz-Sammler
                worker.goalSelector.add(3, new WorkGoals.MoveToWorkplaceGoal(worker, npcClass));
            }

            // VERARBEITER: Bleibe bei Workplace, verarbeite Ressourcen
            case COOK, ALCHEMIST, BLASTER -> {  // NEU: Blaster hinzugefügt
                worker.goalSelector.add(3, new WorkGoals.WorkAtWorkplaceGoal(worker, npcClass));
            }

            // BLACKSMITH: Spezial - lädt auch tagsüber Türme nach!
            case BLACKSMITH -> {
                // Priorität 1: Tower-Reload hat HÖCHSTE Priorität (kein Kampf für Schmied!)
                worker.goalSelector.add(1, new ReloadTowerGoal(worker));
                // Priorität 3: Normale Arbeit wenn keine Türme Reload brauchen
                worker.goalSelector.add(3, new WorkGoals.WorkAtWorkplaceGoal(worker, npcClass));
                // Priorität 5: Kampf nur als letzte Option (niedrigste Arbeitspriorität)
                worker.goalSelector.add(5, new CombatGoals.AttackHostileMobsGoal(worker, npcClass));
            }

            // SUPPORTER: Heile/Repariere
            case HEALER -> {
                worker.goalSelector.add(3, new WorkGoals.HealNearbyGoal(worker));
            }
            case BUILDER -> {
                worker.goalSelector.add(2, new WorkGoals.RepairCoreGoal(worker)); // Core-Repair wichtiger
                worker.goalSelector.add(3, new WorkGoals.RepairWallGoal(worker)); // Wall Repair P3
            }
        }

        // ========== PRIORITÄT 10+: NIEDRIG ==========
        // Passive Regeneration (sehr niedrig - interferiert nicht mit anderen Goals)
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));

        // NEU: Türen automatisch öffnen/schließen (niedrigste Priorität, läuft immer)
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));
    }

    /**
     * Wendet Nacht-AI an (Kämpfen ODER Reloading für Blacksmith)
     *
     * NEU: FleeToSafetyGoal (P0) + PatrolNearCoreGoal (P2) + AutoOpenIronDoorGoal (P11)
     * BLACKSMITH: Spezielle AI mit ReloadTowerGoal statt Combat!
     */
    public void applyCombatModeAI(CustomWorkerEntity worker, NPCClass npcClass) {
        // Cleare Goals (remove all)
        worker.goalSelector.clear(goal -> true);

        // KEIN Brain-System mehr nötig!

        // KRITISCH: Stoppe Navigation beim AI-Wechsel
        worker.getNavigation().stop();

        // ========== BLACKSMITH SPEZIAL: TOWER RELOAD AI ==========
        if (npcClass.reloadsTowersAtNight()) {
            applyBlacksmithNightAI(worker);
            return;
        }

        // ========== STANDARD COMBAT AI ==========

        // ========== PRIORITÄT 0: HÖCHSTE ==========
        // NEU: Flucht bei kritischer HP (unterbricht ALLES)
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));

        // Core verteidigen (höchste Priorität, nur wenn Core bedroht!)
        worker.goalSelector.add(0, new CombatGoals.DefendCoreGoal(worker));

        // ========== PRIORITÄT 1: KAMPF ==========
        // Normale Mobs angreifen
        worker.goalSelector.add(1, new CombatGoals.AttackHostileMobsGoal(worker, npcClass));

        // ========== PRIORITÄT 2: PATROL ==========
        // NEU: Patrouilliere in Core-Nähe wenn kein Kampf aktiv
        worker.goalSelector.add(2, new PatrolNearCoreGoal(worker));

        // ========== PRIORITÄT 10+: NIEDRIG ==========
        // Passive Regeneration (sehr niedrig - interferiert nicht mit Kampf-Goals)
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));

        // NEU: Türen automatisch öffnen/schließen (niedrigste Priorität)
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));

        LOGGER.info("Nacht-AI angewandt für {}: FleeToSafety(P0) + DefendCore(P0) + Attack(P1) + Patrol(P2) + AutoDoor(P11)",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
    }

    /**
     * Spezielle Nacht-AI für Blacksmith (Tower-Reloading statt Kampf)
     *
     * Der Schmied kämpft NICHT mehr nachts - seine Hauptaufgabe ist das
     * Nachladen von Türmen die unter 40% Munition haben.
     */
    private void applyBlacksmithNightAI(CustomWorkerEntity worker) {
        // ========== PRIORITÄT 0: FLUCHT ==========
        // Flucht bei kritischer HP (Sicherheit geht vor!)
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));

        // ========== PRIORITÄT 1: TOWER RELOAD (HÖCHSTE ARBEITS-PRIORITÄT) ==========
        // Schmied lädt Türme nach die unter 40% Munition haben
        worker.goalSelector.add(1, new ReloadTowerGoal(worker));

        // ========== PRIORITÄT 2: PATROL ==========
        // Patrouilliere in Core-Nähe wenn keine Türme Nachladen brauchen
        worker.goalSelector.add(2, new PatrolNearCoreGoal(worker));

        // ========== PRIORITÄT 10+: NIEDRIG ==========
        // Passive Regeneration
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));

        // Türen automatisch öffnen/schließen
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));

        LOGGER.info("Nacht-AI angewandt für Schmied {}: FleeToSafety(P0) + ReloadTower(P1) + Patrol(P2) + AutoDoor(P11) - KEIN KAMPF!",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
    }

    /**
     * Wendet Follower-AI an (wird von FollowerManager aufgerufen)
     * Follower behalten ihre AI bei Tag/Nacht-Wechsel!
     *
     * NEU: FleeToSafetyGoal (P0) + AutoOpenIronDoorGoal (P11)
     */
    public void applyFollowerAI(CustomWorkerEntity entity) {
        // Cleare existierende Goals
        LOGGER.info("applyFollowerAI: Clearing existing goals for {}", entity.getCustomName());
        entity.goalSelector.clear(goal -> true);
        entity.getNavigation().stop();

        // KEIN Brain-System mehr nötig - CustomWorkerEntity nutzt GoalSelector nativ!

        // Stelle sicher dass AI enabled ist
        entity.setAiDisabled(false);

        // FOLLOWER-AI (Tag UND Nacht!)
        WorkerNPC worker = getWorkerByEntityUUID(entity.getUuid());
        if (worker != null) {
            // ========== PRIORITÄT 0: HÖCHSTE ==========
            // NEU: Flucht bei kritischer HP
            LOGGER.info("applyFollowerAI: Adding FleeToSafetyGoal (P0)");
            entity.goalSelector.add(0, new FleeToSafetyGoal(entity));

            // ========== PRIORITÄT 1: KAMPF ==========
            // FollowerCombatGoal (Intelligentes Kampfverhalten - greift nur Mobs in Reichweite an)
            LOGGER.info("applyFollowerAI: Adding FollowerCombatGoal (P1)");
            entity.goalSelector.add(1, new FollowerGoals.FollowerCombatGoal(entity, worker.getNpcClass()));

            // ========== PRIORITÄT 2: FOLGEN ==========
            // FollowPlayerGoal (Folgen wenn kein Kampf)
            LOGGER.info("applyFollowerAI: Adding FollowPlayerGoal (P2)");
            FollowerGoals.FollowPlayerGoal followGoal = new FollowerGoals.FollowPlayerGoal(entity);
            entity.goalSelector.add(2, followGoal);

            // ========== PRIORITÄT 10+: NIEDRIG ==========
            // PassiveRegenGoal (mit erhöhtem Wert für Follower)
            LOGGER.info("applyFollowerAI: Adding PassiveRegenGoal (P10)");
            entity.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(entity));

            // NEU: Türen automatisch öffnen/schließen
            LOGGER.info("applyFollowerAI: Adding AutoOpenIronDoorGoal (P11)");
            entity.goalSelector.add(11, new AutoOpenIronDoorGoal(entity));
        } else {
            LOGGER.warn("applyFollowerAI: Worker nicht gefunden für Entity {}", entity.getUuid());
        }

        LOGGER.info("Follower-AI angewandt für {} - {} Goals aktiv",
            entity.getCustomName(),
            entity.goalSelector.getGoals().size());
    }

    /**
     * Sicherer AI-Reset ohne goalSelector.clear() während aktiver Goals.
     *
     * STRATEGIE:
     * 1. Stoppe Navigation (beendet laufende Pfade)
     * 2. Setze alle Goals auf "stopped" via Goal.stop()
     * 3. Warte 1 Tick (Server-Thread-safe via scheduled task)
     * 4. Dann erst: clear() + frische Goals anwenden
     *
     * KRITISCH: goalSelector.clear() bringt den Selector in inkonsistenten Zustand
     * wenn ein Goal gerade aktiv ist (isRunning=true). Das führt zu "Freeze".
     */
    public void safeResetAI(CustomWorkerEntity entity, NPCClass npcClass) {
        if (entity == null || entity.getServer() == null) {
            LOGGER.warn("safeResetAI: Entity oder Server ist null!");
            return;
        }

        LOGGER.info("safeResetAI: Starte sicheren AI-Reset für {}", entity.getCustomName());

        // Schritt 1: Navigation sofort stoppen
        entity.getNavigation().stop();

        // Schritt 2: Alle Goals graceful stoppen
        entity.goalSelector.getGoals().forEach(prioritizedGoal -> {
            if (prioritizedGoal.isRunning()) {
                prioritizedGoal.stop();
            }
        });

        // Schritt 3: Verzögert (1 Tick) clearen + neu anwenden
        // Dies garantiert dass keine Goals mehr "isRunning" sind
        entity.getServer().execute(() -> {
            // Jetzt ist es sicher zu clearen
            entity.goalSelector.clear(g -> true);

            // Schritt 4: Frische AI anwenden basierend auf Status
            WorkerNPC worker = getWorkerByEntityUUID(entity.getUuid());
            if (worker != null) {
                if (worker.isFollowing()) {
                    applyFollowerAI(entity);
                    LOGGER.info("safeResetAI: Follower-AI angewandt für {}", worker.getViewerName());
                } else {
                    // Tageszeit prüfen
                    if (entity.getWorld() instanceof ServerWorld serverWorld) {
                        long timeOfDay = serverWorld.getTimeOfDay() % 24000;
                        boolean isNight = timeOfDay >= 13000 && timeOfDay < 23000;

                        if (isNight && npcClass.fightsAtNight()) {
                            applyCombatModeAI(entity, npcClass);
                            LOGGER.info("safeResetAI: Nacht-AI angewandt für {}", worker.getViewerName());
                        } else {
                            applyWorkModeAI(entity, npcClass);
                            LOGGER.info("safeResetAI: Tag-AI angewandt für {}", worker.getViewerName());
                        }
                    } else {
                        applyWorkModeAI(entity, npcClass);
                    }
                }
            } else {
                LOGGER.warn("safeResetAI: Worker nicht gefunden für Entity {}", entity.getUuid());
            }
        });
    }

    /**
     * Wechselt alle NPCs zu Tag-AI (Arbeiten)
     */
    public void switchAllToWorkMode(MinecraftServer server) {
        LOGGER.info("Wechsle alle NPCs zu Tag-AI (Arbeiten)");

        // CLEANUP: Entferne tote/verschwundene NPCs
        cleanupDeadNPCs();

        int switched = 0;

        for (WorkerNPC worker : workers.values()) {
            // SKIP Follower - sie behalten ihre AI!
            if (worker.isFollowing()) {
                continue;
            }

            // NULL-Check für EntityUUID
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) {
                continue;
            }

            CustomWorkerEntity entity = entities.get(entityUUID);
            if (entity != null && entity.isAlive()) {
                applyWorkModeAI(entity, worker.getNpcClass());
                switched++;
            }
        }

        LOGGER.info("{} NPCs zu Tag-AI gewechselt (Follower übersprungen)", switched);
    }

    /**
     * Wechselt alle NPCs zu Nacht-AI (Kämpfen)
     */
    public void switchAllToCombatMode(MinecraftServer server) {
        LOGGER.info("Wechsle alle NPCs zu Nacht-AI (Kämpfen)");

        // CLEANUP: Entferne tote/verschwundene NPCs
        cleanupDeadNPCs();

        int switched = 0;

        for (WorkerNPC worker : workers.values()) {
            // SKIP Follower - sie behalten ihre AI!
            if (worker.isFollowing()) {
                continue;
            }

            // NULL-Check für EntityUUID (kann null sein wenn Worker noch nie gespawnt wurde)
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) {
                continue;
            }

            CustomWorkerEntity entity = entities.get(entityUUID);
            if (entity != null && entity.isAlive()) {
                applyCombatModeAI(entity, worker.getNpcClass());
                switched++;
            }
        }

        LOGGER.info("{} NPCs zu Nacht-AI gewechselt (Follower übersprungen)", switched);
    }

    /**
     * Cleanup: Entfernt tote/verschwundene NPCs aus den Maps
     * Wird bei Tag/Nacht-Wechsel aufgerufen
     */
    private void cleanupDeadNPCs() {
        List<WorkerNPC> toMarkDead = new ArrayList<>();

        for (WorkerNPC worker : workers.values()) {
            // ⚠️ Nur ACTIVE Workers checken (INACTIVE/DEAD ignorieren)
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                continue;
            }

            UUID entityUUID = worker.getEntityUUID();
            CustomWorkerEntity entity = entities.get(entityUUID);

            // Check: Entity fehlt oder ist tot?
            if (entity == null || !entity.isAlive() || entity.isRemoved()) {
                toMarkDead.add(worker);
            }
        }

        // Markiere als DEAD (statt zu löschen!)
        for (WorkerNPC worker : toMarkDead) {
            LOGGER.info("Cleanup: Worker {} ist gestorben/verschwunden - markiere als DEAD",
                worker.getViewerName());
            markWorkerDead(worker.getUuid());
        }

        if (!toMarkDead.isEmpty()) {
            LOGGER.info("Cleanup: {} Workers als DEAD markiert", toMarkDead.size());
        }
    }

    /**
     * Teleportiert alle ACTIVE Workers zu ihren Arbeitsstellen (bei Tag-Beginn)
     */
    public void teleportWorkersToWorkplaces(MinecraftServer server) {
        ServerWorld world = server.getOverworld();
        com.chaosstream.economy.WorkplaceManager workplaceManager =
            com.chaosstream.economy.WorkplaceManager.getInstance();
        int teleported = 0;

        for (WorkerNPC worker : workers.values()) {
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
            CustomWorkerEntity entity = entities.get(entityUUID);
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

    // ==================== DEATH & REVIVAL ====================

    /**
     * Wird aufgerufen wenn ein NPC stirbt
     * Fügt ihn zur Revival-Queue hinzu (kann tagsüber wiederbelebt werden)
     */
    public void onNPCDeath(UUID entityUUID, ServerWorld world) {
        WorkerNPC worker = getWorkerByEntityUUID(entityUUID);
        if (worker == null) return;

        LOGGER.info("NPC gestorben: {} - wird zur Revival-Queue hinzugefügt", worker.getViewerName());

        // Follower-Cleanup (muss VOR State-Änderung passieren)
        if (worker.isFollowing()) {
            FollowerManager.getInstance().onFollowerDeath(worker.getUuid());
        }

        // Setze State auf PENDING_REVIVAL (wartet auf Wiederbelebung)
        worker.setState(WorkerNPC.WorkerState.PENDING_REVIVAL);
        worker.resetTransientBuffs();

        // Entferne NUR Entity-Mapping (Worker bleibt in workers Map!)
        entities.remove(entityUUID);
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

        saveNPCs();
    }

    /**
     * Respawnt einen NPC (nach Revival)
     */
    public void respawnNPC(ServerWorld world, BlockPos pos, WorkerNPC worker) {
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
        StatApplicationManager.getInstance().applyAttributeModifiers(entity, worker.getStats());

        // Verknüpfe
        worker.setEntityUUID(entity.getUuid());
        worker.setLastPosition(pos);
        worker.setState(WorkerNPC.WorkerState.ACTIVE);  // KRITISCH: State auf ACTIVE setzen!

        workers.put(worker.getUuid(), worker);
        entities.put(entity.getUuid(), entity);
        viewerToUUID.put(worker.getViewerName(), worker.getUuid());

        // AI
        applyAI(entity, worker.getNpcClass());

        // Sync DataTracker für Client-Rendering (Nametag)
        entity.syncFromWorkerNPC(worker);

        // Effekte
        world.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            50, 0.5, 0.5, 0.5, 0.1);
        world.playSound(null, pos, SoundEvents.ITEM_TOTEM_USE,
            SoundCategory.NEUTRAL, 1.0f, 1.0f);

        saveNPCs();
    }

    // ==================== KLASSEN-WECHSEL ====================

    /**
     * Ändert die Klasse eines NPCs
     */
    public boolean changeNPCClass(String viewerName, String newClassStr) {
        WorkerNPC worker = getWorkerByViewerName(viewerName);
        if (worker == null) {
            LOGGER.warn("NPC nicht gefunden: {}", viewerName);
            return false;
        }

        NPCClass newClass = NPCClass.fromString(newClassStr);
        if (newClass == null) {
            LOGGER.warn("Ungültige Klasse: {}", newClassStr);
            return false;
        }

        CustomWorkerEntity entity = entities.get(worker.getEntityUUID());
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

        // AI neu anwenden
        applyAI(entity, newClass);

        // Effekte
        if (entity.getWorld() instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(ParticleTypes.ENCHANT,
                entity.getX(), entity.getY() + 1.0, entity.getZ(),
                30, 0.5, 0.5, 0.5, 0.1);
        }

        saveNPCs();
        return true;
    }

    // ==================== CLEANUP ====================

    /**
     * Entfernt ALLE CustomWorkerEntity-Entities aus der Welt
     * Worker-Daten (Level, XP, Stats) bleiben in den Maps erhalten!
     * Wird beim Server-Stop und Player-Disconnect aufgerufen
     */
    public void despawnAllWorkers(MinecraftServer server) {
        LOGGER.info("Führe 'despawnAllWorkers' aus - Entferne alle NPC-Entities...");

        if (server == null) return;

        int removedCount = 0;

        // Iteriere über alle Welten (Overworld, Nether, End)
        for (ServerWorld world : server.getWorlds()) {
            List<CustomWorkerEntity> toRemove = new ArrayList<>();

            // Sammle Entities (um ConcurrentModificationException zu vermeiden)
            for (net.minecraft.entity.Entity entity : world.iterateEntities()) {
                if (entity instanceof CustomWorkerEntity) {
                    toRemove.add((CustomWorkerEntity) entity);
                }
            }

            // Entferne sie
            for (CustomWorkerEntity worker : toRemove) {
                worker.discard();
                removedCount++;
            }
        }

        // Setze alle Worker auf INACTIVE (Entities sind weg, aber Daten bleiben!)
        for (WorkerNPC worker : workers.values()) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                worker.setState(WorkerNPC.WorkerState.INACTIVE);
            }
            worker.setEntityUUID(null);  // Entity-Referenz entfernen
        }

        // Nur entities Map leeren (die Entities existieren nicht mehr)
        entities.clear();

        // Permadeath-Tracking resetten (nächster Stream = frischer Start)
        joinedViewersThisStream.clear();

        // WICHTIG: workers und viewerToUUID NICHT leeren!
        // So bleiben Level, XP, Stats erhalten und Worker können reaktiviert werden.

        LOGGER.info("despawnAllWorkers abgeschlossen: {} Entities entfernt, {} Worker auf INACTIVE gesetzt",
            removedCount, workers.size());
    }

    /**
     * Entfernt alle verwaisten Villager-Entities beim Server-Start
     * (Villager die nicht zu einem ACTIVE Worker gehören)
     */
    public void cleanupOrphanedWorkers(ServerWorld world) {
        LOGGER.info("Cleanup: Entferne verwaiste Worker-Entities...");

        int removed = 0;
        java.util.List<CustomWorkerEntity> toRemove = new java.util.ArrayList<>();

        // Durchsuche alle CustomWorkerEntity-Entities in der Welt
        for (net.minecraft.entity.Entity entity : world.iterateEntities()) {
            if (entity instanceof CustomWorkerEntity worker) {
                // Check: Hat der Worker einen Custom-Namen?
                if (worker.getCustomName() == null) {
                    continue; // Sollte nicht vorkommen, aber Safety-Check
                }

                String customName = worker.getCustomName().getString();

                // Check 1: Gehört dieser Worker zu einem ACTIVE Worker via Entity-UUID?
                WorkerNPC npc = getWorkerByEntityUUID(worker.getUuid());

                // Check 2: Extrahiere Viewer-Namen aus Custom-Namen (kann Farb-Codes enthalten)
                // Format: "§x[Klasse] §fViewerName"
                String viewerName = extractViewerNameFromCustomName(customName);
                WorkerNPC npcByName = viewerName != null ? getWorkerByViewerName(viewerName) : null;

                // Entferne wenn:
                // - Kein Worker via UUID gefunden ODER Worker ist nicht ACTIVE
                // - UND (kein Worker via Name gefunden ODER Worker ist nicht ACTIVE)
                boolean shouldRemove = false;

                if (npc != null && npc.getState() == WorkerNPC.WorkerState.ACTIVE) {
                    // Worker ist via UUID aktiv - behalten!
                    shouldRemove = false;
                } else if (npcByName != null && npcByName.getState() == WorkerNPC.WorkerState.ACTIVE) {
                    // Worker ist via Name aktiv, aber UUID stimmt nicht - trotzdem entfernen (verwaist)
                    LOGGER.warn("CustomWorkerEntity {} hat falschen UUID-Link (erwartet: {}, ist: {})",
                        customName, npcByName.getEntityUUID(), worker.getUuid());
                    shouldRemove = true;
                } else {
                    // Kein aktiver Worker gefunden - entfernen
                    shouldRemove = true;
                }

                if (shouldRemove) {
                    toRemove.add(worker);
                }
            }
            // CLEAN START: Entferne alte VillagerEntity-Workers (Migration)
            else if (entity instanceof VillagerEntity villager && villager.getCustomName() != null) {
                LOGGER.warn("Entferne alte VillagerEntity (Migration): {}", villager.getCustomName().getString());
                villager.discard();
                removed++;
            }
        }

        // Entferne alle verwaisten Worker
        for (CustomWorkerEntity worker : toRemove) {
            String name = worker.getCustomName() != null
                ? worker.getCustomName().getString()
                : "Unnamed";
            LOGGER.info("Entferne verwaisten Worker: {} (UUID: {})", name, worker.getUuid());
            worker.discard(); // Entfernt die Entity aus der Welt
            removed++;
        }

        LOGGER.info("Cleanup abgeschlossen: {} verwaiste Worker entfernt", removed);
    }

    /**
     * Extrahiert Viewer-Namen aus Custom-Namen
     * Format: "§x[ViewerName] (Klasse)" oder "[ViewerName] (Klasse)"
     */
    private String extractViewerNameFromCustomName(String customName) {
        if (customName == null) return null;

        // Entferne Farb-Codes (§x)
        String cleanName = customName.replaceAll("§.", "");

        // Extrahiere Namen vor " (" oder vor Klammer
        int bracketIndex = cleanName.indexOf(" (");
        if (bracketIndex > 0) {
            return cleanName.substring(0, bracketIndex).trim();
        }

        // Fallback: Gesamter Name
        return cleanName.trim();
    }

    // ==================== PERSISTENZ ====================

    /**
     * Speichert alle NPCs in npcs.json
     */
    public void saveNPCs() {
        try {
            JsonObject root = new JsonObject();
            JsonArray npcsArray = new JsonArray();

            for (WorkerNPC worker : workers.values()) {
                // ⚠️ DEAD Workers werden NICHT gespeichert (fresh start beim Server-Neustart)
                if (worker.getState() == WorkerNPC.WorkerState.DEAD) {
                    LOGGER.debug("Überspringe DEAD Worker: {}", worker.getViewerName());
                    continue;
                }

                JsonObject npcJson = new JsonObject();
                npcJson.addProperty("uuid", worker.getUuid().toString());
                npcJson.addProperty("viewer_name", worker.getViewerName());
                npcJson.addProperty("class", worker.getNpcClass().name());
                npcJson.addProperty("entity_uuid", worker.getEntityUUID() != null ? worker.getEntityUUID().toString() : null);
                npcJson.addProperty("state", "INACTIVE");  // ⭐ Immer INACTIVE beim Speichern
                npcJson.addProperty("kills", worker.getKills());
                npcJson.addProperty("damage_dealt", worker.getDamageDealt());

                if (worker.getLastPosition() != null) {
                    JsonObject posJson = new JsonObject();
                    posJson.addProperty("x", worker.getLastPosition().getX());
                    posJson.addProperty("y", worker.getLastPosition().getY());
                    posJson.addProperty("z", worker.getLastPosition().getZ());
                    npcJson.add("last_position", posJson);
                }

                npcJson.addProperty("spawn_time", worker.getSpawnTime());

                // XP & Level-System
                npcJson.addProperty("xp", worker.getXP());
                npcJson.addProperty("level", worker.getLevel());
                npcJson.add("stats", worker.getStats().toJson());

                // Follower-System
                npcJson.addProperty("followerOf", worker.getFollowerOf() != null ? worker.getFollowerOf().toString() : null);

                JsonObject inventoryJson = new JsonObject();
                for (Map.Entry<ResourceType, Integer> entry : worker.getFollowerInventory().entrySet()) {
                    inventoryJson.addProperty(entry.getKey().name(), entry.getValue());
                }
                npcJson.add("followerInventory", inventoryJson);

                npcsArray.add(npcJson);
            }

            root.add("npcs", npcsArray);

            File file = new File(DATA_FILE);
            try (FileWriter writer = new FileWriter(file)) {
                GSON.toJson(root, writer);
            }

            LOGGER.debug("NPCs gespeichert: {} Workers", workers.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der NPCs", e);
        }
    }

    /**
     * Lädt alle NPCs aus npcs.json
     */
    private void loadNPCs() {
        File file = new File(DATA_FILE);
        if (!file.exists()) {
            LOGGER.info("Keine npcs.json gefunden - starte mit leerem NPC-System");
            return;
        }

        try (FileReader reader = new FileReader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonArray npcsArray = root.getAsJsonArray("npcs");

            if (npcsArray == null) return;

            for (int i = 0; i < npcsArray.size(); i++) {
                JsonObject npcJson = npcsArray.get(i).getAsJsonObject();

                UUID uuid = UUID.fromString(npcJson.get("uuid").getAsString());
                String viewerName = npcJson.get("viewer_name").getAsString();
                NPCClass npcClass = NPCClass.valueOf(npcJson.get("class").getAsString());
                UUID entityUUID = npcJson.has("entity_uuid") && !npcJson.get("entity_uuid").isJsonNull()
                    ? UUID.fromString(npcJson.get("entity_uuid").getAsString())
                    : null;
                int kills = npcJson.get("kills").getAsInt();
                int damageDealt = npcJson.get("damage_dealt").getAsInt();

                BlockPos lastPosition = null;
                if (npcJson.has("last_position")) {
                    JsonObject posJson = npcJson.getAsJsonObject("last_position");
                    lastPosition = new BlockPos(
                        posJson.get("x").getAsInt(),
                        posJson.get("y").getAsInt(),
                        posJson.get("z").getAsInt()
                    );
                }

                long spawnTime = npcJson.get("spawn_time").getAsLong();

                // XP & Level-System laden (mit Defaults für alte Saves)
                int xp = npcJson.has("xp") ? npcJson.get("xp").getAsInt() : 0;
                int level = npcJson.has("level") ? npcJson.get("level").getAsInt() : 1;
                StatContainer stats = npcJson.has("stats")
                    ? StatContainer.fromJson(npcJson.getAsJsonObject("stats"))
                    : new StatContainer();

                // Follower-System laden (mit Defaults für alte Saves)
                UUID followerOf = npcJson.has("followerOf") && !npcJson.get("followerOf").isJsonNull()
                    ? UUID.fromString(npcJson.get("followerOf").getAsString())
                    : null;

                Map<ResourceType, Integer> followerInventory = new EnumMap<>(ResourceType.class);
                if (npcJson.has("followerInventory")) {
                    JsonObject invJson = npcJson.getAsJsonObject("followerInventory");
                    for (String key : invJson.keySet()) {
                        try {
                            ResourceType type = ResourceType.valueOf(key);
                            followerInventory.put(type, invJson.get(key).getAsInt());
                        } catch (IllegalArgumentException e) {
                            LOGGER.warn("Unbekannter ResourceType in followerInventory: {}", key);
                        }
                    }
                }

                // State aus JSON lesen (default: INACTIVE)
                WorkerNPC.WorkerState state = WorkerNPC.WorkerState.INACTIVE;
                if (npcJson.has("state")) {
                    try {
                        state = WorkerNPC.WorkerState.valueOf(npcJson.get("state").getAsString());
                    } catch (IllegalArgumentException e) {
                        LOGGER.warn("Unbekannter State für Worker {}: {}, nutze INACTIVE",
                            viewerName, npcJson.get("state").getAsString());
                    }
                }

                // Erstelle Worker (immer INACTIVE beim Laden)
                WorkerNPC worker = new WorkerNPC(uuid, viewerName, npcClass, entityUUID,
                    kills, damageDealt, lastPosition, spawnTime, WorkerNPC.WorkerState.INACTIVE,
                    xp, level, stats, followerOf, followerInventory);

                workers.put(uuid, worker);
                viewerToUUID.put(viewerName, uuid);
                // ❌ entities.put() NICHT aufrufen! (keine Entity beim Laden)

                LOGGER.info("Worker geladen (INACTIVE): {} (Level {}, {} XP, {} Kills, {} Damage)",
                    viewerName, level, xp, kills, damageDealt);
            }

            LOGGER.info("NPCs geladen: {} Workers, viewerToUUID: {}", workers.size(), viewerToUUID.keySet());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der NPCs", e);
        }
    }
}
