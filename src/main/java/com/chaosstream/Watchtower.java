package com.chaosstream;

import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/**
 * Zerstörbare Struktur, getrennt vom Wall-Blueprint: boostet nahe Cannon-Türme im Radius
 * (siehe TowerAttackLogic.getEffectiveRange) und dient Belagerungs-Mobs als zusätzliches
 * Ziel (siehe AttackVillageCoreGoal.resolveMoveTarget), im Gegensatz zu Tower ohne Ammo/Attack.
 */
public class Watchtower {
    public static final int MAX_HP = 60;

    private final UUID id;
    private final BlockPos position;
    private int hp;
    private UUID ownerUUID;

    public Watchtower(BlockPos position, UUID ownerUUID) {
        this.id = UUID.randomUUID();
        this.position = position;
        this.hp = MAX_HP;
        this.ownerUUID = ownerUUID;
    }

    // Constructor for deserialization
    public Watchtower(UUID id, BlockPos position, int hp, UUID ownerUUID) {
        this.id = id;
        this.position = position;
        this.hp = hp;
        this.ownerUUID = ownerUUID;
    }

    public UUID getId() {
        return id;
    }

    public BlockPos getPosition() {
        return position;
    }

    public int getHp() {
        return hp;
    }

    public UUID getOwnerUUID() {
        return ownerUUID;
    }

    /**
     * Wendet Schaden an. Gibt true zurück wenn der Wachturm dadurch zerstört wird (HP <= 0).
     */
    public boolean damage(int amount) {
        hp = Math.max(0, hp - amount);
        return hp <= 0;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id.toString());
        json.addProperty("x", position.getX());
        json.addProperty("y", position.getY());
        json.addProperty("z", position.getZ());
        json.addProperty("hp", hp);
        if (ownerUUID != null) {
            json.addProperty("owner", ownerUUID.toString());
        }
        return json;
    }

    public static Watchtower fromJson(JsonObject json) {
        UUID id = UUID.fromString(json.get("id").getAsString());
        int x = json.get("x").getAsInt();
        int y = json.get("y").getAsInt();
        int z = json.get("z").getAsInt();
        BlockPos pos = new BlockPos(x, y, z);
        int hp = json.has("hp") ? json.get("hp").getAsInt() : MAX_HP;
        UUID owner = json.has("owner") ? UUID.fromString(json.get("owner").getAsString()) : null;
        return new Watchtower(id, pos, hp, owner);
    }
}
