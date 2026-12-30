package com.chaosstream.npc;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.stats.StatContainer;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.util.math.BlockPos;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/**
 * Datenklasse für Worker-NPCs im Economy Tower Defense System
 *
 * NPCs können XP sammeln und leveln
 * Stats werden durch Level-Ups erhöht (individuell pro NPC)
 */
public class WorkerNPC {
    /**
     * Worker-State für stream-übergreifende Persistenz
     */
    public enum WorkerState {
        ACTIVE,           // Hat Entity, ist im Spiel sichtbar
        INACTIVE,         // Nur Daten, keine Entity (nach Server-Neustart)
        PENDING_REVIVAL,  // Gestorben, wartet auf Wiederbelebung (tagsüber)
        DEAD              // Gestorben, blockiert Join bis Server-Neustart
    }

    private final UUID uuid;              // Eindeutige ID für diesen Worker
    private String viewerName;            // Twitch-Username des Viewers
    private NPCClass npcClass;            // Klasse des NPCs
    private UUID entityUUID;              // Verknüpfung zur Villager-Entity
    private WorkerState state;            // Aktueller State
    private int kills;                    // Anzahl Mob-Kills
    private int damageDealt;              // Total Damage Dealt
    private BlockPos lastPosition;        // Letzte bekannte Position
    private long spawnTime;               // Spawn-Timestamp
    private int daysSurvived = 0;         // Überlebte Nächte dieses NPCs

    // XP & Level-System
    private int xp = 0;                   // Aktuelle XP
    private int level = 1;                // Aktuelles Level (startet bei 1)
    private StatContainer stats = new StatContainer();  // Individuelle Stats

    // Follower-System
    private UUID followerOf = null;       // UUID des Spielers dem gefolgt wird (null = nicht following)
    private Map<ResourceType, Integer> followerInventory = new EnumMap<>(ResourceType.class);  // Ressourcen während Follow

    // Expeditions-System
    private boolean onExpedition = false; // True während NPC auf Expedition ist (ausgeschlossen von Combat/Arbeit/Economy)

    // Combat-State (transient - nicht persistiert)
    private transient boolean inCombat = false;  // True wenn NPC gerade kämpft
    private transient long lastDamageTick = 0;   // Server-Tick bei letztem Schaden
    private transient boolean hasFoodBuff = false;  // Essen-Buff aktiv (nachts)
    private transient boolean hasArmorBuff = false; // Rüstungs-Buff aktiv (+20 HP)
    private transient boolean hasAlchemistBuff = false; // Trank-Buff aktiv (+25% DMG)
    private transient boolean hasPushBoost = false; // Viewer-Boost aktiv (+50% Output)
    private transient volatile BlockPos patrolTarget = null; // Externes Ziel aus MAP-Tab (GoToPointGoal)

    /**
     * Konstruktor für neuen Worker-NPC
     */
    public WorkerNPC(String viewerName, NPCClass npcClass) {
        this.uuid = UUID.randomUUID();
        this.viewerName = viewerName;
        this.npcClass = npcClass;
        this.state = WorkerState.ACTIVE;  // Neue Workers starten als ACTIVE
        this.kills = 0;
        this.damageDealt = 0;
        this.spawnTime = System.currentTimeMillis();
        this.xp = 0;
        this.level = 1;
        this.stats = new StatContainer();
    }

    /**
     * Konstruktor für Deserialisierung (aus JSON)
     */
    public WorkerNPC(UUID uuid, String viewerName, NPCClass npcClass, UUID entityUUID,
                     int kills, int damageDealt, BlockPos lastPosition, long spawnTime, WorkerState state,
                     int xp, int level, StatContainer stats, UUID followerOf, Map<ResourceType, Integer> followerInventory) {
        this(uuid, viewerName, npcClass, entityUUID, kills, damageDealt, lastPosition, spawnTime, state,
            xp, level, stats, followerOf, followerInventory, false);
    }

    /**
     * Konstruktor für Deserialisierung (aus JSON) inkl. Expeditions-Flag
     */
    public WorkerNPC(UUID uuid, String viewerName, NPCClass npcClass, UUID entityUUID,
                     int kills, int damageDealt, BlockPos lastPosition, long spawnTime, WorkerState state,
                     int xp, int level, StatContainer stats, UUID followerOf, Map<ResourceType, Integer> followerInventory,
                     boolean onExpedition) {
        this.uuid = uuid;
        this.viewerName = viewerName;
        this.npcClass = npcClass;
        this.entityUUID = entityUUID;
        this.state = state;  // State wird aus JSON geladen
        this.kills = kills;
        this.damageDealt = damageDealt;
        this.lastPosition = lastPosition;
        this.spawnTime = spawnTime;
        this.xp = xp;
        this.level = level;
        this.stats = stats != null ? stats : new StatContainer();  // Fallback für alte Saves
        this.followerOf = followerOf;  // Kann null sein
        this.followerInventory = followerInventory != null ? followerInventory : new EnumMap<>(ResourceType.class);
        this.onExpedition = onExpedition;
    }

    // === Getters ===

    public UUID getUuid() {
        return uuid;
    }

    public String getViewerName() {
        return viewerName;
    }

    public NPCClass getNpcClass() {
        return npcClass;
    }

    public UUID getEntityUUID() {
        return entityUUID;
    }

    public int getKills() {
        return kills;
    }

    public int getDamageDealt() {
        return damageDealt;
    }

    public BlockPos getLastPosition() {
        return lastPosition;
    }

    public BlockPos getPatrolTarget() {
        return patrolTarget;
    }

    public void setPatrolTarget(BlockPos patrolTarget) {
        this.patrolTarget = patrolTarget;
    }

    public void clearPatrolTarget() {
        this.patrolTarget = null;
    }

    public long getSpawnTime() {
        return spawnTime;
    }

    public int getXP() {
        return xp;
    }

    public int getLevel() {
        return level;
    }

    public StatContainer getStats() {
        return stats;
    }

    public int getDaysSurvived() {
        return daysSurvived;
    }

    public void setDaysSurvived(int daysSurvived) {
        this.daysSurvived = daysSurvived;
    }

    // === Setters ===

    public void setEntityUUID(UUID entityUUID) {
        this.entityUUID = entityUUID;
    }

    public void setLastPosition(BlockPos pos) {
        this.lastPosition = pos;
    }

    public void setNpcClass(NPCClass npcClass) {
        this.npcClass = npcClass;
    }

    public WorkerState getState() {
        return state;
    }

    public void setState(WorkerState state) {
        this.state = state;
    }

    public void setXP(int xp) {
        this.xp = xp;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    // === Follower-System ===

    /**
     * Prüft ob dieser Worker ein Follower ist
     */
    public boolean isFollowing() {
        return followerOf != null;
    }

    /**
     * Gibt UUID des Spielers zurück dem gefolgt wird (null = nicht following)
     */
    public UUID getFollowerOf() {
        return followerOf;
    }

    /**
     * Setzt den Spieler dem gefolgt wird (null = nicht following)
     */
    public void setFollowerOf(UUID playerUUID) {
        this.followerOf = playerUUID;
    }

    /**
     * Gibt Follower-Inventar zurück (Ressourcen während Follow)
     */
    public Map<ResourceType, Integer> getFollowerInventory() {
        return followerInventory;
    }

    /**
     * Fügt Ressource zum Follower-Inventar hinzu
     */
    public void addToInventory(ResourceType type, int amount) {
        followerInventory.put(type, followerInventory.getOrDefault(type, 0) + amount);
    }

    /**
     * Löscht das gesamte Follower-Inventar
     */
    public void clearInventory() {
        followerInventory.clear();
    }

    /**
     * Gibt Gesamtzahl aller Items im Follower-Inventar zurück
     */
    public int getTotalInventorySize() {
        return followerInventory.values().stream().mapToInt(Integer::intValue).sum();
    }

    // === Expeditions-System ===

    public boolean isOnExpedition() {
        return onExpedition;
    }

    public void setOnExpedition(boolean onExpedition) {
        this.onExpedition = onExpedition;
    }

    // === Combat-State ===

    /**
     * Gibt zurück ob NPC gerade kämpft
     */
    public boolean isInCombat() {
        return inCombat;
    }

    /**
     * Setzt Combat-Status
     */
    public void setInCombat(boolean inCombat) {
        this.inCombat = inCombat;
    }

    /**
     * Gibt Server-Tick des letzten Schadens zurück
     */
    public long getLastDamageTick() {
        return lastDamageTick;
    }

    /**
     * Setzt Server-Tick des letzten Schadens
     */
    public void setLastDamageTick(long tick) {
        this.lastDamageTick = tick;
    }

    /**
     * Prüft ob Food-Buff aktiv ist
     */
    public boolean hasFoodBuff() {
        return hasFoodBuff;
    }

    /**
     * Setzt Food-Buff Status
     */
    public void setFoodBuff(boolean hasBuff) {
        this.hasFoodBuff = hasBuff;
    }

    /**
     * Prüft ob Rüstungs-Buff aktiv ist
     */
    public boolean hasArmorBuff() {
        return hasArmorBuff;
    }

    /**
     * Setzt Rüstungs-Buff Status
     */
    public void setArmorBuff(boolean hasBuff) {
        this.hasArmorBuff = hasBuff;
    }

    /**
     * Prüft ob Alchemist-Buff aktiv ist
     */
    public boolean hasAlchemistBuff() {
        return hasAlchemistBuff;
    }

    /**
     * Setzt Alchemist-Buff Status
     */
    public void setAlchemistBuff(boolean hasBuff) {
        this.hasAlchemistBuff = hasBuff;
    }

    /**
     * Gibt Push-Boost Status zurück
     */
    public boolean hasPushBoost() {
        return hasPushBoost;
    }

    /**
     * Setzt Push-Boost Status
     */
    public void setPushBoost(boolean hasBoost) {
        this.hasPushBoost = hasBoost;
    }

    /**
     * Resettet alle temporären Buffs (z.B. bei Tod oder Deaktivierung)
     */
    public void resetTransientBuffs() {
        this.hasFoodBuff = false;
        this.hasArmorBuff = false;
        this.hasAlchemistBuff = false;
        this.hasPushBoost = false;
        this.inCombat = false;
    }

    // === XP & Level-System ===

    /**
     * Fügt XP hinzu
     */
    public void addXP(int amount) {
        this.xp += amount;
    }

    /**
     * Gibt benötigte XP für nächstes Level zurück
     * Formel: 100 * (level ^ 1.5) - Exponentielles Scaling für bessere Progression
     *
     * Beispiele:
     * Level 1→2: 100 XP
     * Level 5→6: ~559 XP
     * Level 10→11: ~1581 XP
     * Level 20→21: ~4472 XP
     */
    public int getXPForNextLevel() {
        return (int) (100 * Math.pow(level, 1.5));
    }

    // === Stats Tracking ===

    /**
     * Fügt einen Kill hinzu
     */
    public void addKill() {
        this.kills++;
    }

    /**
     * Fügt Damage hinzu
     */
    public void addDamage(int amount) {
        this.damageDealt += amount;
    }

    /**
     * Resettet Stats (z.B. nach Klassen-Wechsel)
     */
    public void resetStats() {
        this.kills = 0;
        this.damageDealt = 0;
    }

    // === Utility ===

    /**
     * Gibt farbcodierten Namen zurück
     * Format: "§7[Stein-Sammler] §fViewerName"
     */
    public String getColoredName() {
        return npcClass.getColorCode() + "[" + npcClass.getDisplayName() + "] §f" + viewerName;
    }

    @Override
    public String toString() {
        return "WorkerNPC{" +
            "uuid=" + uuid +
            ", viewerName='" + viewerName + '\'' +
            ", npcClass=" + npcClass +
            ", level=" + level +
            ", xp=" + xp +
            ", kills=" + kills +
            ", damageDealt=" + damageDealt +
            '}';
    }
}
