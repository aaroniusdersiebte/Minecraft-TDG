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
        this.currentCooldown = type.getAttackCooldown();
    }

    public void tickCooldown() {
        if (currentCooldown > 0) {
            currentCooldown--;
        }
    }

    /**
     * Gibt das Tower-Level zurück (Platzhalter für zukünftiges Upgrade-System)
     */
    public int getLevel() {
        return 1; // TODO: Level-System implementieren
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
        return currentAmmo < (MAX_AMMO * RELOAD_THRESHOLD);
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
        return new Tower(id, pos, type, owner, ammo);
    }
}
