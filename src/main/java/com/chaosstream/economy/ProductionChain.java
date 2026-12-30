package com.chaosstream.economy;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.npc.NPCClass;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * MG10: einzige Produktionskette: Material → Munition.
 * Gedeckelt, damit Material für Reparaturen und Upgrades übrig bleibt
 * ({@code recipes.ammo}: input, output, max_batches je Handwerker, bench_batches ohne Handwerker,
 * material_reserve, stock_limit).
 */
public class ProductionChain {
    private static final Logger LOGGER = LoggerFactory.getLogger("ProductionChain");

    /** Schmiede stellen doppelt so viel her wie Handwerker. */
    public static int ammoWorkPower(Map<NPCClass, Integer> workers) {
        int power = workers.getOrDefault(NPCClass.CRAFTER, 0) + 2 * workers.getOrDefault(NPCClass.SMITH, 0);
        return power;
    }

    /** Höchstzahl Portionen je Takt; ohne Handwerker/Schmied läuft nur eine schwache Werkbank. */
    public static int ammoCapacity(BalanceConfig config, int workPower) {
        return workPower > 0 ? config.getInt("recipes.ammo.max_batches") * workPower
                : config.getInt("recipes.ammo.bench_batches");
    }

    /** Anzahl Rezept-Portionen, die bei diesem Vorrat hergestellt werden. */
    public static int ammoBatches(BalanceConfig config, int material, int ammo, int workPower) {
        int free = config.getInt("recipes.ammo.stock_limit") - ammo;
        if (free <= 0) return 0;
        int spare = Math.max(0, material - config.getInt("recipes.ammo.material_reserve"));
        // Aufgerundet: die letzte Portion darf das Lager genau füllen oder knapp überschreiten
        int byStock = (int) Math.ceil(free / (double) config.getInt("recipes.ammo.output"));
        int batches = Math.min(spare / config.getInt("recipes.ammo.input"), ammoCapacity(config, workPower));
        return Math.min(batches, byStock);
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
