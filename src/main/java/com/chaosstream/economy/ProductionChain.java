package com.chaosstream.economy;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.npc.NPCClass;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * MG10: einzige Produktionskette: Material → Munition.
 * Gedeckelt, damit Material für Reparaturen und Upgrades übrig bleibt
 * ({@code recipes.ammo}: input, output, max_batches je Handwerker, stock_limit).
 */
public class ProductionChain {
    private static final Logger LOGGER = LoggerFactory.getLogger("ProductionChain");

    /** Schmiede stellen doppelt so viel her wie Handwerker; ohne beide läuft eine einfache Werkbank. */
    public static int ammoWorkPower(Map<NPCClass, Integer> workers) {
        int power = workers.getOrDefault(NPCClass.CRAFTER, 0) + 2 * workers.getOrDefault(NPCClass.SMITH, 0);
        return Math.max(1, power);
    }

    /** Anzahl Rezept-Portionen, die bei diesem Vorrat hergestellt werden. */
    public static int ammoBatches(BalanceConfig config, int material, int ammo, int workPower) {
        if (ammo >= config.getInt("recipes.ammo.stock_limit")) return 0;
        int byMaterial = material / config.getInt("recipes.ammo.input");
        return Math.min(byMaterial, config.getInt("recipes.ammo.max_batches") * workPower);
    }

    public static void processAmmo(ResourceManager manager, Map<NPCClass, Integer> workers) {
        BalanceConfig config = BalanceConfig.get();
        int batches = ammoBatches(config, manager.getResourceCount(ResourceType.MATERIAL),
                manager.getResourceCount(ResourceType.AMMO), ammoWorkPower(workers));
        if (batches <= 0) return;

        int input = batches * config.getInt("recipes.ammo.input");
        int output = batches * config.getInt("recipes.ammo.output");
        manager.consumeResource(ResourceType.MATERIAL, input);
        manager.addResource(ResourceType.AMMO, output);

        // Tracking für Resource-Flow Overlay
        ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
        tracker.recordConsumption(ResourceType.MATERIAL, input, "CRAFTER");
        tracker.recordProduction(ResourceType.AMMO, output, "CRAFTER");
        LOGGER.debug("{} Material → {} Munition", input, output);
    }
}
