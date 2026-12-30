package com.chaosstream.npc.entity;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.ViewerLoyalty;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.network.NetworkHandler;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.util.math.BlockPos;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;

import java.util.Comparator;

/**
 * Custom Worker Entity für Worker-NPCs im Chaos Stream Mod
 * Ersetzt VillagerEntity um Brain-System-Konflikte zu vermeiden
 *
 * Vorteile:
 * - Volle Kontrolle über AI (kein Brain-System)
 * - Goals funktionieren wie erwartet (tick() wird aufgerufen)
 * - Zukunftssicher für Custom Models/Textures
 */
public class CustomWorkerEntity extends PathAwareEntity {

    // DataTracker für Client-Sync (Nametag-Rendering)
    private static final TrackedData<Integer> LEVEL = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<String> VIEWER_NAME = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<String> NPC_CLASS = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<String> ACTIVITY = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<String> CLASS_COLOR = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<Integer> CROWN_RANK = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.INTEGER);

    private static final TrackedData<Integer> VETERAN_STARS = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> SEASON_WINS = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> DAYS_SURVIVED = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.INTEGER);

    /** MZ14: Text der Sprechblase, leer = keine */
    private static final TrackedData<String> SPEECH = DataTracker.registerData(
        CustomWorkerEntity.class, TrackedDataHandlerRegistry.STRING);

    private static final int SYNC_INTERVAL_TICKS = 20;
    private int speechTicks = 0;

    public CustomWorkerEntity(EntityType<? extends PathAwareEntity> entityType, World world) {
        super(entityType, world);
        this.setPersistent(); // Verhindert Despawn

        // KRITISCH: Konfiguriere Navigation für Türen-Pathfinding
        // Ohne diese Einstellungen können NPCs nicht durch Türen pathen!
        if (this.getNavigation() instanceof MobNavigation mobNav) {
            mobNav.setCanPathThroughDoors(true);  // Plane Pfade DURCH Türen (behandle Türen als passierbar)
            mobNav.setCanEnterOpenDoors(true);    // Betrete offene Türen
            // AutoOpenIronDoorGoal öffnet die Türen physisch
        }
    }

    /**
     * Registriert Standard-Attribute für Worker-NPCs
     * Wird beim Entity-Type-Registration aufgerufen
     */
    public static DefaultAttributeContainer.Builder createWorkerAttributes() {
        return PathAwareEntity.createMobAttributes()
            .add(EntityAttributes.GENERIC_MAX_HEALTH, 60.0)      // Basis HP (wird via Stats erhöht)
            .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.3)    // Basis Movement Speed
            .add(EntityAttributes.GENERIC_ARMOR, 0.0)             // Basis Armor (wird via DEF-Stat gesetzt)
            .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2.0)     // Basis Attack Damage
            .add(EntityAttributes.GENERIC_ATTACK_SPEED, 4.0);     // Basis Attack Speed
    }

    @Override
    protected void initGoals() {
        // Leer! Goals werden dynamisch von NPCManager gesetzt
        // (applyAI, applyWorkModeAI, applyCombatModeAI, applyFollowerAI)
    }

    /**
     * MP1: misst KI (Goals, Navigation) + Bewegung aller Worker für /chaos perf.
     */
    @Override
    public void tickMovement() {
        if (this.getWorld().isClient) {
            super.tickMovement();
            return;
        }
        long start = System.nanoTime();
        try {
            super.tickMovement();
        } finally {
            com.chaosstream.util.TickProfiler.record("NPC-KI + Bewegung", System.nanoTime() - start);
        }
    }

    /**
     * Hält das Nametag aktuell (Level-Up, Klassenwechsel, Top-3)
     * DataTracker sendet nur bei geänderten Werten
     */
    @Override
    protected void mobTick() {
        super.mobTick();
        if (speechTicks > 0 && --speechTicks == 0) {
            this.dataTracker.set(SPEECH, "");
        }
        if (this.age % SYNC_INTERVAL_TICKS == 0) {
            syncFromWorkerNPC(NPCManager.getInstance().getWorkerByEntityUUID(this.getUuid()));
        }
    }

    /**
     * Überschreibt damage() um lastDamageTick zu tracken
     * Wird für Combat-Delay-System (Regen nach X Sekunden ohne Schaden) benötigt
     */
    @Override
    public boolean damage(DamageSource source, float amount) {
        // Core-Aura: 25% Damage Reduction innerhalb 10 Blöcken vom Village Core
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (villageManager != null && villageManager.hasVillageCore()) {
            BlockPos corePos = villageManager.getVillageCorePos();
            if (this.squaredDistanceTo(corePos.getX() + 0.5, corePos.getY() + 0.5, corePos.getZ() + 0.5) <= 100.0) {
                amount *= 0.75f;
            }
        }

        boolean result = super.damage(source, amount);

        // Tracke Schadens-Tick für Combat-Delay
        if (result && this.getWorld() instanceof ServerWorld serverWorld) {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByEntityUUID(this.getUuid());
            if (worker != null) {
                worker.setLastDamageTick(serverWorld.getServer().getTicks());
            }
        }

        return result;
    }

    /**
     * Rechtsklick-Interaktion öffnet NPC-Detail-Screen
     */
    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        // Nur auf Server-Seite und nur mit Haupthand
        if (!this.getWorld().isClient && hand == Hand.MAIN_HAND) {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByEntityUUID(this.getUuid());
            if (worker != null && player instanceof ServerPlayerEntity serverPlayer) {
                // Sende OpenNPCScreenPacket an Client
                NetworkHandler.sendOpenNPCScreenPacket(serverPlayer, worker);
                return ActionResult.SUCCESS;
            }
        }
        return ActionResult.PASS;
    }

    // KEINE Brain-Methoden überschreiben!
    // PathAwareEntity nutzt GoalSelector nativ, kein Brain-System

    // ===== DataTracker Initialisierung =====

    @Override
    protected void initDataTracker() {
        super.initDataTracker();
        this.dataTracker.startTracking(LEVEL, 1);
        this.dataTracker.startTracking(VIEWER_NAME, "");
        this.dataTracker.startTracking(NPC_CLASS, "");
        this.dataTracker.startTracking(ACTIVITY, "Idle");
        this.dataTracker.startTracking(CLASS_COLOR, "§7");
        this.dataTracker.startTracking(CROWN_RANK, 0);
        this.dataTracker.startTracking(VETERAN_STARS, 0);
        this.dataTracker.startTracking(DAYS_SURVIVED, 0);
        this.dataTracker.startTracking(SEASON_WINS, 0);
        this.dataTracker.startTracking(SPEECH, "");
    }

    /** MZ14: zeigt eine Sprechblase für {@code ticks} Ticks (Server). */
    public void say(String text, int ticks) {
        this.dataTracker.set(SPEECH, text);
        this.speechTicks = ticks;
    }

    public boolean isSpeaking() {
        return speechTicks > 0;
    }

    // ===== Getters (Client-Readable) =====

    public String getSyncedSpeech() {
        return this.dataTracker.get(SPEECH);
    }

    public int getSyncedLevel() {
        return this.dataTracker.get(LEVEL);
    }

    public String getSyncedViewerName() {
        return this.dataTracker.get(VIEWER_NAME);
    }

    public String getSyncedNPCClass() {
        return this.dataTracker.get(NPC_CLASS);
    }

    public String getSyncedActivity() {
        return this.dataTracker.get(ACTIVITY);
    }

    public String getSyncedClassColor() {
        return this.dataTracker.get(CLASS_COLOR);
    }

    /** @return Platz 1-3 in der Rangliste, 0 = keine Krone */
    public int getSyncedCrownRank() {
        return this.dataTracker.get(CROWN_RANK);
    }

    /** @return Veteranen-Sterne 0-3 */
    public int getSyncedVeteranStars() {
        return this.dataTracker.get(VETERAN_STARS);
    }

    public int getSyncedSeasonWins() {
        return this.dataTracker.get(SEASON_WINS);
    }

    public int getSyncedDaysSurvived() {
        return this.dataTracker.get(DAYS_SURVIVED);
    }

    // ===== Setters (Server-Only) =====

    public void setSyncedLevel(int level) {
        this.dataTracker.set(LEVEL, level);
    }

    public void setSyncedViewerName(String name) {
        this.dataTracker.set(VIEWER_NAME, name);
    }

    public void setSyncedNPCClass(String npcClass) {
        this.dataTracker.set(NPC_CLASS, npcClass);
    }

    public void setSyncedActivity(String activity) {
        this.dataTracker.set(ACTIVITY, activity);
    }

    public void setSyncedClassColor(String colorCode) {
        this.dataTracker.set(CLASS_COLOR, colorCode);
    }

    /**
     * Aktualisiert alle synced Daten aus WorkerNPC
     * Wird von NPCManager aufgerufen
     */
    public void syncFromWorkerNPC(WorkerNPC worker) {
        if (worker == null) return;
        setSyncedLevel(worker.getLevel());
        setSyncedViewerName(worker.getViewerName());
        setSyncedNPCClass(worker.getNpcClass().getDisplayName());
        setSyncedClassColor(worker.getNpcClass().getColorCode());
        this.dataTracker.set(CROWN_RANK, computeCrownRank(worker));
        this.dataTracker.set(VETERAN_STARS, ViewerLoyalty.getStars(worker.getViewerName()));
        this.dataTracker.set(DAYS_SURVIVED, worker.getDaysSurvived());
        this.dataTracker.set(SEASON_WINS, com.chaosstream.season.SeasonManager.getInstance().winsOf(worker.getViewerName()));

        // Activity basierend auf State
        if (worker.isFollowing()) {
            setSyncedActivity("Following");
        } else if (worker.isInCombat()) {
            setSyncedActivity("Fighting");
        } else {
            setSyncedActivity("Working");
        }
    }

    /**
     * Rang unter den aktiven Workern nach Level, dann XP
     * Level-1-NPCs bekommen keine Krone (sonst zufällige Kronen beim Stream-Start)
     */
    private static int computeCrownRank(WorkerNPC worker) {
        if (worker.getLevel() < 2) return 0;

        Comparator<WorkerNPC> ranking = Comparator.comparingInt(WorkerNPC::getLevel)
            .thenComparingInt(WorkerNPC::getXP)
            .thenComparing(WorkerNPC::getUuid);
        long better = NPCManager.getInstance().getAllWorkers().stream()
            .filter(other -> other.getState() == WorkerNPC.WorkerState.ACTIVE)
            .filter(other -> ranking.compare(other, worker) > 0)
            .count();
        return better < 3 ? (int) better + 1 : 0;
    }
}
