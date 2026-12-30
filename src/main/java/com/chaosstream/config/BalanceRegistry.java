package com.chaosstream.config;

import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** MP8: Löst die Item-/Mob-IDs aus {@link BalanceConfig} gegen die Minecraft-Registries auf. */
public final class BalanceRegistry {
    private static final String[] POOLS = {
        "waves.mob_pools.wave1", "waves.mob_pools.wave2", "waves.mob_pools.wave3", "waves.mob_pools.wave4",
        "themes.undead.early", "themes.undead.mid", "themes.undead.late",
        "themes.spiders.pool", "themes.spiders.late"
    };
    private static final String[] ITEM_COSTS = {
        "towers.archer.cost", "towers.cannon.cost", "towers.healer.cost", "towers.armor.cost", "costs.watchtower"
    };

    private BalanceRegistry() {
    }

    /**
     * Mob-Pool ohne unbekannte IDs, Nicht-Mobs und Creeper (die haben ihr eigenes Limit).
     * Bleibt nichts übrig, spawnen Zombies.
     */
    public static EntityType<?>[] mobPool(BalanceConfig config, String path) {
        List<EntityType<?>> pool = new ArrayList<>();
        for (String id : config.getStrings(path)) {
            EntityType<?> type = mob(id);
            if (type != null) pool.add(type);
        }
        if (pool.isEmpty()) pool.add(EntityType.ZOMBIE);
        return pool.toArray(new EntityType<?>[0]);
    }

    /**
     * Item-Kosten als neue Stacks. Enthält die Tabelle eine unbekannte ID (Tippfehler), gelten die
     * Standardkosten - sonst wäre das Bauwerk versehentlich billiger oder gratis.
     */
    public static ItemStack[] itemCost(BalanceConfig config, String path) {
        Map<String, Integer> costs = config.getIntMap(path);
        if (costs.keySet().stream().anyMatch(id -> item(id) == null)) {
            costs = BalanceConfig.defaults().getIntMap(path);
        }
        List<ItemStack> stacks = new ArrayList<>();
        costs.forEach((id, count) -> {
            if (count > 0) stacks.add(new ItemStack(item(id), count));
        });
        return stacks.toArray(new ItemStack[0]);
    }

    /** @return Kern-Schaden eines Angreifers (Schlüssel auch ohne "minecraft:" erlaubt) */
    public static int coreDamage(BalanceConfig config, EntityType<?> type) {
        Map<String, Integer> map = config.getIntMap("waves.core_damage");
        Identifier typeId = Registries.ENTITY_TYPE.getId(type);
        for (Map.Entry<String, Integer> entry : map.entrySet()) {
            if (typeId.equals(Identifier.tryParse(entry.getKey()))) return entry.getValue();
        }
        return map.get("default");
    }

    /** @return Warnungen zu IDs, die Minecraft nicht kennt */
    public static List<String> validate(BalanceConfig config) {
        List<String> warnings = new ArrayList<>();
        for (String path : POOLS) {
            for (String id : config.getStrings(path)) {
                if (mob(id) == null) warnings.add(path + ": '" + id + "' ist kein nutzbarer Mob (ignoriert)");
            }
        }
        for (String path : ITEM_COSTS) {
            for (String id : config.getIntMap(path).keySet()) {
                if (item(id) == null) warnings.add(path + ": unbekanntes Item '" + id + "' - es gelten die Standardkosten");
            }
        }
        for (String id : config.getIntMap("waves.core_damage").keySet()) {
            Identifier identifier = Identifier.tryParse(id);
            if (!id.equals("default") && (identifier == null || !Registries.ENTITY_TYPE.containsId(identifier))) {
                warnings.add("waves.core_damage: unbekannter Mob '" + id + "'");
            }
        }
        return warnings;
    }

    private static EntityType<?> mob(String id) {
        Identifier identifier = Identifier.tryParse(id);
        if (identifier == null) return null;
        EntityType<?> type = Registries.ENTITY_TYPE.getOrEmpty(identifier).orElse(null);
        if (type == null || type == EntityType.CREEPER || type == EntityType.PLAYER
                || type.getSpawnGroup().isPeaceful()) {
            return null;
        }
        return type;
    }

    private static Item item(String id) {
        Identifier identifier = Identifier.tryParse(id);
        return identifier == null ? null : Registries.ITEM.getOrEmpty(identifier).orElse(null);
    }
}
