package com.chaosstream;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.config.BalanceRegistry;
import net.minecraft.item.ItemStack;

// MP8: Zahlen und Kosten kommen aus chaos-balance.json ("towers.<id>")
public enum TowerType {
    ARCHER("archer", "Archer Tower", false, TowerCategory.ATTACK, 0),
    CANNON("cannon", "Cannon Tower", true, TowerCategory.ATTACK, 0),
    HEALER("healer", "Healing Tower", false, TowerCategory.SUPPORT, 0),
    /** Effekt-Verstärker 0 = Resistance I */
    ARMORER("armor", "Armor Tower", false, TowerCategory.SUPPORT, 0);

    private final String id;
    private final String displayName;
    private final boolean hasAoE;
    private final TowerCategory category;
    private final int effectAmplifier;

    TowerType(String id, String displayName, boolean hasAoE, TowerCategory category, int effectAmplifier) {
        this.id = id;
        this.displayName = displayName;
        this.hasAoE = hasAoE;
        this.category = category;
        this.effectAmplifier = effectAmplifier;
    }

    private String path(String key) {
        return "towers." + id + "." + key;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public double getRange() {
        return BalanceConfig.get().getDouble(path("range"));
    }

    public int getAttackCooldown() {
        return BalanceConfig.get().getInt(path("cooldown_ticks"));
    }

    public float getDamage() {
        return (float) BalanceConfig.get().getDouble(path("damage"));
    }

    public boolean hasAoE() {
        return hasAoE;
    }

    public double getAoeRadius() {
        return BalanceConfig.get().getDouble(path("aoe_radius"));
    }

    public int getAmmoPerShot() {
        return BalanceConfig.get().getInt(path("ammo_per_shot"));
    }

    public ItemStack[] getCosts() {
        return BalanceRegistry.itemCost(BalanceConfig.get(), path("cost"));
    }

    public TowerCategory getCategory() {
        return category;
    }

    public int getEffectAmplifier() {
        return effectAmplifier;
    }

    public static TowerType fromString(String id) {
        for (TowerType type : values()) {
            if (type.id.equalsIgnoreCase(id)) {
                return type;
            }
        }
        return null;
    }
}
