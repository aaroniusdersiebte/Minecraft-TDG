package com.chaosstream.economy;

import com.chaosstream.config.BalanceConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Statische Klasse für Produktions-Ketten
 * Verarbeitet Rohstoffe zu verarbeiteten Ressourcen
 * MP8: Mengen aus chaos-balance.json ("recipes"), die Werte in den Kommentaren sind die Standards
 */
public class ProductionChain {
    private static final Logger LOGGER = LoggerFactory.getLogger("ProductionChain");

    /**
     * Koch: 2 RAW_FOOD → 1 COOKED_FOOD (max 5 pro Verarbeitung)
     */
    public static void processCook(ResourceManager manager) {
        int maxBatches = BalanceConfig.get().getInt("recipes.cooked_food.max_batches");
        convert(manager, "cooked_food", ResourceType.RAW_FOOD, ResourceType.COOKED_FOOD, "COOK", maxBatches);
    }

    /**
     * Schmied: 2 Rezepte (GEÄNDERT)
     * - 5 IRON → 1 ARMOR (NEU)
     * - 5 WOOD → 5 AMMO (GEÄNDERT, war: 3 Iron → 5 Ammo)
     *
     * ENTFERNT: Zement-Rezept (zu Blaster), Repair-Kit-Rezept (zu Blaster)
     */
    public static void processBlacksmith(ResourceManager manager) {
        convert(manager, "armor", ResourceType.IRON, ResourceType.ARMOR, "BLACKSMITH", Integer.MAX_VALUE);
        convert(manager, "ammo", ResourceType.WOOD, ResourceType.AMMO, "BLACKSMITH", Integer.MAX_VALUE);
    }

    /**
     * Blaster (NEU): 2 Rezepte (übernommen von Schmied)
     * - 5 STONE → 2 CEMENT
     * - 2 GOLD → 1 REPAIR_KIT
     */
    public static void processBlaster(ResourceManager manager) {
        convert(manager, "cement", ResourceType.STONE, ResourceType.CEMENT, "BLASTER", Integer.MAX_VALUE);
        convert(manager, "repair_kit", ResourceType.GOLD, ResourceType.REPAIR_KIT, "BLASTER", Integer.MAX_VALUE);
    }

    /**
     * Alchemist: 5 MUSHROOM → 1 DAMAGE_POTION
     */
    public static void processAlchemist(ResourceManager manager) {
        convert(manager, "damage_potion", ResourceType.MUSHROOM, ResourceType.DAMAGE_POTION, "ALCHEMIST",
                Integer.MAX_VALUE);
    }

    /** Wandelt so viele volle Rezept-Portionen um, wie der Vorrat hergibt. */
    private static void convert(ResourceManager manager, String recipe, ResourceType from, ResourceType to,
                                String source, int maxBatches) {
        int input = BalanceConfig.get().getInt("recipes." + recipe + ".input");
        int output = BalanceConfig.get().getInt("recipes." + recipe + ".output");
        int batches = Math.min(manager.getResourceCount(from) / input, maxBatches);
        if (batches <= 0) return;

        manager.consumeResource(from, batches * input);
        manager.addResource(to, batches * output);

        // Tracking für Resource-Flow Overlay
        ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
        tracker.recordConsumption(from, batches * input, source);
        tracker.recordProduction(to, batches * output, source);
        LOGGER.debug("{}: {} {} → {} {}", source, batches * input, from, batches * output, to);
    }
}
