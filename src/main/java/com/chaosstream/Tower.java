package com.chaosstream;

import net.minecraft.util.math.BlockPos;
import com.google.gson.JsonObject;

import java.util.UUID;

public class Tower {
    private final UUID id;
    private final BlockPos position;
    private final TowerType type;
    private int currentCooldown;
    private UUID ownerUUID;

    // Turm-Level 1–3 (MG5: Upgrades über Village Terminal, Boni siehe TowerLevelConfig)
    private static final int DEFAULT_LEVEL = TowerLevelConfig.MIN_LEVEL;
    private int level = DEFAULT_LEVEL;

    // Munitions-System
    private static final int MAX_AMMO = 20;
    private static final double RELOAD_THRESHOLD = 0.4; // <40% triggers reload
    private int currentAmmo;

    public Tower(BlockPos position, TowerType type, UUID ownerUUID) {
        this.id = UUID.randomUUID();
        this.position = position;
        this.type = type;
        this.currentCooldown = 0;
        this.ownerUUID = ownerUUID;
        this.currentAmmo = MAX_AMMO; // Start fully loaded
    }

    // Constructor for deserialization
    public Tower(UUID id, BlockPos position, TowerType type, UUID ownerUUID, int currentAmmo) {
        this.id = id;
        this.position = position;
        this.type = type;
        this.currentCooldown = 0;
        this.ownerUUID = ownerUUID;
        this.currentAmmo = currentAmmo;
    }

    public UUID getId() {
        return id;
    }

    public BlockPos getPosition() {
        return position;
    }

    public TowerType getType() {
        return type;
    }

    public int getCurrentCooldown() {
        return currentCooldown;
    }

    public void setCurrentCooldown(int cooldown) {
        this.currentCooldown = cooldown;
    }

    public UUID getOwnerUUID() {
        return ownerUUID;
    }

    public boolean canAttack() {
        return currentCooldown <= 0;
    }

    public void resetCooldown() {
        this.currentCooldown = getEffectiveCooldown();
    }

    public void tickCooldown() {
        if (currentCooldown > 0) {
            currentCooldown--;
        }
    }

    /**
     * Gibt das Tower-Level zurück
     *
     * @return Level (1 bis TowerLevelConfig.MAX_LEVEL)
     */
    public int getLevel() {
        return level;
    }

    /**
     * Setzt das Tower-Level (wird auf 1 bis MAX_LEVEL begrenzt)
     *
     * @param level neues Level
     */
    public void setLevel(int level) {
        this.level = TowerLevelConfig.clampLevel(level);
    }

    /**
     * @return true, wenn der Turm bereits die Höchststufe hat
     */
    public boolean isMaxLevel() {
        return level >= TowerLevelConfig.MAX_LEVEL;
    }

    /**
     * Reichweite bzw. Aura-Radius inkl. Stufen-Bonus (ohne externe Buffs wie Wachturm)
     *
     * @return effektive Reichweite in Blöcken
     */
    public double getEffectiveRange() {
        return type.getRange() * TowerLevelConfig.getRangeMultiplier(level) * cardFactor(com.chaosstream.cards.CardEffect.TOWER_RANGE);
    }

    /**
     * Schaden bzw. Heilmenge inkl. Stufen-Bonus
     *
     * @return effektiver Schaden
     */
    public float getEffectiveDamage() {
        return (float) (type.getDamage() * TowerLevelConfig.getDamageMultiplier(level) * cardFactor(com.chaosstream.cards.CardEffect.TOWER_DAMAGE));
    }

    /**
     * Angriffs-Cooldown bzw. Puls-Intervall inkl. Stufen-Bonus (mindestens 1 Tick)
     *
     * @return effektiver Cooldown in Ticks
     */
    public int getEffectiveCooldown() {
        return Math.max(1, (int) Math.round(type.getAttackCooldown() * TowerLevelConfig.getCooldownMultiplier(level)
            * cardFactor(com.chaosstream.cards.CardEffect.TOWER_COOLDOWN)));
    }

    /** MG9: Upgrade-Karten wirken nur auf schießende Türme. */
    private double cardFactor(com.chaosstream.cards.CardEffect effect) {
        return type == TowerType.ARCHER || type == TowerType.CANNON ? com.chaosstream.cards.CardEffects.factor(effect) : 1.0;
    }

    // ==================== MUNITIONS-SYSTEM ====================

    /**
     * Aktuelle Munition
     */
    public int getCurrentAmmo() {
        return currentAmmo;
    }

    /**
     * Maximale Munition
     */
    public int getMaxAmmo() {
        return MAX_AMMO;
    }

    /**
     * Hat der Turm genug Munition für einen Schuss?
     */
    public boolean hasAmmo() {
        return currentAmmo >= type.getAmmoPerShot();
    }

    /**
     * Braucht der Turm Nachladen? (<40%)
     */
    public boolean needsReload() {
        // !hasAmmo(): bei hohem ammo_per_shot reicht der Rest auch über der Schwelle für keinen Schuss
        return currentAmmo < (MAX_AMMO * RELOAD_THRESHOLD) || !hasAmmo();
    }

    /**
     * Verbraucht Munition für einen Schuss
     */
    public void consumeAmmo() {
        currentAmmo = Math.max(0, currentAmmo - type.getAmmoPerShot());
    }

    /**
     * Lädt Munition nach
     * @param amount Menge der hinzuzufügenden Munition
     * @return Tatsächlich hinzugefügte Menge
     */
    public int reload(int amount) {
        int space = MAX_AMMO - currentAmmo;
        int added = Math.min(space, amount);
        currentAmmo += added;
        return added;
    }

    /**
     * Munitionsstand als Prozentsatz (0.0 - 1.0)
     */
    public float getAmmoPercentage() {
        return (float) currentAmmo / MAX_AMMO;
    }

    /**
     * Ist der Turm komplett leer?
     */
    public boolean isEmpty() {
        return currentAmmo <= 0;
    }

    // Serialization
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id.toString());
        json.addProperty("x", position.getX());
        json.addProperty("y", position.getY());
        json.addProperty("z", position.getZ());
        json.addProperty("type", type.getId());
        json.addProperty("currentAmmo", currentAmmo);
        json.addProperty("level", level);
        if (ownerUUID != null) {
            json.addProperty("owner", ownerUUID.toString());
        }
        return json;
    }

    // Deserialization
    public static Tower fromJson(JsonObject json) {
        UUID id = UUID.fromString(json.get("id").getAsString());
        int x = json.get("x").getAsInt();
        int y = json.get("y").getAsInt();
        int z = json.get("z").getAsInt();
        BlockPos pos = new BlockPos(x, y, z);
        TowerType type = TowerType.fromString(json.get("type").getAsString());
        UUID owner = json.has("owner") ? UUID.fromString(json.get("owner").getAsString()) : null;
        // Lade Munition (default: MAX_AMMO für Rückwärtskompatibilität)
        int ammo = json.has("currentAmmo") ? json.get("currentAmmo").getAsInt() : MAX_AMMO;
        Tower tower = new Tower(id, pos, type, owner, ammo);
        // Level (fehlt in alten Daten -> 1)
        tower.setLevel(json.has("level") ? json.get("level").getAsInt() : DEFAULT_LEVEL);
        return tower;
    }
}
