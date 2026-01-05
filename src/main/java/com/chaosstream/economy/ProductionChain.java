package com.chaosstream.economy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Statische Klasse für Produktions-Ketten
 * Verarbeitet Rohstoffe zu verarbeiteten Ressourcen
 */
public class ProductionChain {
    private static final Logger LOGGER = LoggerFactory.getLogger("ProductionChain");

    /**
     * Koch: 2 RAW_FOOD → 1 COOKED_FOOD (max 5 pro Verarbeitung)
     */
    public static void processCook(ResourceManager manager) {
        int rawFood = manager.getResourceCount(ResourceType.RAW_FOOD);
        int maxConversions = Math.min(rawFood / 2, 5);  // Max 5 pro Verarbeitung

        if (maxConversions > 0) {
            manager.consumeResource(ResourceType.RAW_FOOD, maxConversions * 2);
            manager.addResource(ResourceType.COOKED_FOOD, maxConversions);

            // Tracking für Resource-Flow Overlay
            ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
            tracker.recordConsumption(ResourceType.RAW_FOOD, maxConversions * 2, "COOK");
            tracker.recordProduction(ResourceType.COOKED_FOOD, maxConversions, "COOK");

            LOGGER.debug("Koch: {} Nahrung → {} Essen", maxConversions * 2, maxConversions);
        }
    }

    /**
     * Schmied: 2 Rezepte (GEÄNDERT)
     * - 5 IRON → 1 ARMOR (NEU)
     * - 5 WOOD → 5 AMMO (GEÄNDERT, war: 3 Iron → 5 Ammo)
     *
     * ENTFERNT: Zement-Rezept (zu Blaster), Repair-Kit-Rezept (zu Blaster)
     */
    public static void processBlacksmith(ResourceManager manager) {
        ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();

        // ARMOR (5 Iron → 1 Armor) - NEU
        int iron = manager.getResourceCount(ResourceType.IRON);
        int armorConversions = iron / 5;
        if (armorConversions > 0) {
            manager.consumeResource(ResourceType.IRON, armorConversions * 5);
            manager.addResource(ResourceType.ARMOR, armorConversions);
            tracker.recordConsumption(ResourceType.IRON, armorConversions * 5, "BLACKSMITH");
            tracker.recordProduction(ResourceType.ARMOR, armorConversions, "BLACKSMITH");
            LOGGER.debug("Schmied: {} Eisen → {} Rüstung", armorConversions * 5, armorConversions);
        }

        // AMMO (5 Wood → 5 Ammo) - GEÄNDERT
        int wood = manager.getResourceCount(ResourceType.WOOD);
        int ammoConversions = wood / 5;
        if (ammoConversions > 0) {
            manager.consumeResource(ResourceType.WOOD, ammoConversions * 5);
            manager.addResource(ResourceType.AMMO, ammoConversions * 5);
            tracker.recordConsumption(ResourceType.WOOD, ammoConversions * 5, "BLACKSMITH");
            tracker.recordProduction(ResourceType.AMMO, ammoConversions * 5, "BLACKSMITH");
            LOGGER.debug("Schmied: {} Holz → {} Munition", ammoConversions * 5, ammoConversions * 5);
        }
    }

    /**
     * Blaster (NEU): 2 Rezepte (übernommen von Schmied)
     * - 5 STONE → 2 CEMENT
     * - 2 GOLD → 1 REPAIR_KIT
     */
    public static void processBlaster(ResourceManager manager) {
        ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();

        // Zement (5 Stone → 2 Cement)
        int stone = manager.getResourceCount(ResourceType.STONE);
        int cementConversions = stone / 5;
        if (cementConversions > 0) {
            manager.consumeResource(ResourceType.STONE, cementConversions * 5);
            manager.addResource(ResourceType.CEMENT, cementConversions * 2);
            tracker.recordConsumption(ResourceType.STONE, cementConversions * 5, "BLASTER");
            tracker.recordProduction(ResourceType.CEMENT, cementConversions * 2, "BLASTER");
            LOGGER.debug("Bastler: {} Stein → {} Zement", cementConversions * 5, cementConversions * 2);
        }

        // Repair Kits (2 Gold → 1 Repair Kit)
        int gold = manager.getResourceCount(ResourceType.GOLD);
        int repairConversions = gold / 2;
        if (repairConversions > 0) {
            manager.consumeResource(ResourceType.GOLD, repairConversions * 2);
            manager.addResource(ResourceType.REPAIR_KIT, repairConversions);
            tracker.recordConsumption(ResourceType.GOLD, repairConversions * 2, "BLASTER");
            tracker.recordProduction(ResourceType.REPAIR_KIT, repairConversions, "BLASTER");
            LOGGER.debug("Bastler: {} Gold → {} Repair Kits", repairConversions * 2, repairConversions);
        }
    }

    /**
     * Alchemist: 5 MUSHROOM → 1 DAMAGE_POTION
     */
    public static void processAlchemist(ResourceManager manager) {
        int mushroom = manager.getResourceCount(ResourceType.MUSHROOM);

        int maxPotions = mushroom / 5;

        if (maxPotions > 0) {
            manager.consumeResource(ResourceType.MUSHROOM, maxPotions * 5);
            manager.addResource(ResourceType.DAMAGE_POTION, maxPotions);

            // Tracking für Resource-Flow Overlay
            ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
            tracker.recordConsumption(ResourceType.MUSHROOM, maxPotions * 5, "ALCHEMIST");
            tracker.recordProduction(ResourceType.DAMAGE_POTION, maxPotions, "ALCHEMIST");

            LOGGER.debug("Alchemist: {} Pilze → {} Schadens-Tränke", maxPotions * 5, maxPotions);
        }
    }
}
