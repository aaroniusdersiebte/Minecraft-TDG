package com.chaosstream.economy;

import com.chaosstream.GameContext;
import com.chaosstream.ChaosMod;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.XPManager;
import com.google.gson.*;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton Manager für Ressourcen-Verwaltung
 */
public class ResourceManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ResourceManager");
    private static final String DATA_FILE = "resources.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Map<ResourceType, Integer> resources = new ConcurrentHashMap<>();
    private int ticksSinceProduction = 0;
    private static final int PRODUCTION_INTERVAL = 2400;  // 2 Minuten

    // Kontinuierliche Ressourcen-Generierung
    private int resourceGenerationTicks = 0;
    private static final int RESOURCE_GENERATION_INTERVAL = 2400;  // 2 Minuten

    private ResourceManager() {
        for (ResourceType type : ResourceType.values()) {
            resources.put(type, 0);
        }
        loadResources();
    }

    public static ResourceManager getInstance() {
        return GameContext.get(ResourceManager.class, ResourceManager::new);
    }

    /**
     * Generiert Ressourcen basierend auf ACTIVE Workers + SPEED-Stat (kontinuierlich alle 2 Minuten)
     */
    public void generateResources(MinecraftServer server) {
        LOGGER.info("Generiere Ressourcen...");

        // Sammle alle ACTIVE Workers
        NPCManager npcManager = NPCManager.getInstance();
        java.util.Collection<WorkerNPC> allWorkers = npcManager.getAllWorkers();

        // Zähler für Ressourcen
        int stoneAmount = 0;
        int ironAmount = 0;
        int goldAmount = 0;
        int foodAmount = 0;
        int mushroomAmount = 0;  // NEU
        int woodAmount = 0;      // NEU

        // Iteriere durch alle Workers und berechne Ressourcen mit SPEED-Bonus + EFF-Doppel-Drop
        for (WorkerNPC worker : allWorkers) {
            // Nur ACTIVE Workers produzieren Ressourcen
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                continue;
            }

            // NEU: Skip Follower - sammeln eigene Ressourcen über FollowerManager!
            if (worker.isFollowing()) {
                continue;
            }

            // Expedition: NPC ist unterwegs, produziert keine Ressourcen
            if (worker.isOnExpedition()) {
                continue;
            }

            // Hole WORK_SPEED-Stat (0 = Standard, jeder Punkt = +1% Output)
            int speedStat = worker.getStats().getStat(com.chaosstream.npc.stats.NPCStat.WORK_SPEED);
            double speedMultiplier = 1.0 + (speedStat * 0.01); // +1% pro SPEED-Punkt

            // Berechne Output basierend auf Klasse + WORK_SPEED
            int baseOutput = worker.getNpcClass().getDailyOutput();
            int finalOutput = (int) Math.ceil(baseOutput * speedMultiplier);

            // Hole EXPERTISE-Stat für Double-Drop-Chance (max 50%)
            int effStat = worker.getStats().getStat(com.chaosstream.npc.stats.NPCStat.EXPERTISE);
            double doubleDropChance = Math.min(effStat * 0.01, 0.50); // max 50%

            // Prüfe auf Double-Drop
            if (Math.random() < doubleDropChance) {
                finalOutput *= 2; // Doppelte Ressourcen!
                LOGGER.debug("Double-Drop! Worker {} sammelt {} Ressourcen (statt {})",
                    worker.getViewerName(), finalOutput, finalOutput / 2);
            }

            // Füge zur entsprechenden Ressource hinzu
            switch (worker.getNpcClass()) {
                case STONE_MINER -> stoneAmount += finalOutput;
                case IRON_MINER -> ironAmount += finalOutput;
                case GOLD_MINER -> goldAmount += finalOutput;
                case FARMER -> foodAmount += finalOutput;
                case MUSHROOM_COLLECTOR -> mushroomAmount += finalOutput;  // NEU
                case WOOD_COLLECTOR -> woodAmount += finalOutput;          // NEU
                default -> {} // Andere Klassen produzieren keine Ressourcen
            }
        }

        // Base-Upgrade: Ressourcen-Ertrag-Bonus anwenden
        double yieldMult = 1.0 + com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().getResourceYieldBonusPercent() / 100.0;
        yieldMult *= com.chaosstream.cards.CardEffects.factor(com.chaosstream.cards.CardEffect.RESOURCE_YIELD); // MG9
        stoneAmount = (int) (stoneAmount * yieldMult);
        ironAmount = (int) (ironAmount * yieldMult);
        goldAmount = (int) (goldAmount * yieldMult);
        foodAmount = (int) (foodAmount * yieldMult);
        mushroomAmount = (int) (mushroomAmount * yieldMult);
        woodAmount = (int) (woodAmount * yieldMult);

        // Füge Ressourcen hinzu
        addResource(ResourceType.STONE, stoneAmount);
        addResource(ResourceType.IRON, ironAmount);
        addResource(ResourceType.GOLD, goldAmount);
        addResource(ResourceType.RAW_FOOD, foodAmount);
        addResource(ResourceType.MUSHROOM, mushroomAmount);  // NEU
        addResource(ResourceType.WOOD, woodAmount);          // NEU

        // Tracking für Resource-Flow Overlay
        ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
        if (stoneAmount > 0) tracker.recordProduction(ResourceType.STONE, stoneAmount, "STONE_MINER");
        if (ironAmount > 0) tracker.recordProduction(ResourceType.IRON, ironAmount, "IRON_MINER");
        if (goldAmount > 0) tracker.recordProduction(ResourceType.GOLD, goldAmount, "GOLD_MINER");
        if (foodAmount > 0) tracker.recordProduction(ResourceType.RAW_FOOD, foodAmount, "FARMER");
        if (mushroomAmount > 0) tracker.recordProduction(ResourceType.MUSHROOM, mushroomAmount, "MUSHROOM_COLLECTOR");  // NEU
        if (woodAmount > 0) tracker.recordProduction(ResourceType.WOOD, woodAmount, "WOOD_COLLECTOR");  // NEU

        // Vergib XP (2 XP pro Ressource - erhöht für exponentielle Skalierung)
        awardXPToClass(NPCClass.STONE_MINER, stoneAmount * 2);
        awardXPToClass(NPCClass.IRON_MINER, ironAmount * 2);
        awardXPToClass(NPCClass.GOLD_MINER, goldAmount * 2);
        awardXPToClass(NPCClass.FARMER, foodAmount * 2);
        awardXPToClass(NPCClass.MUSHROOM_COLLECTOR, mushroomAmount * 2);  // NEU
        awardXPToClass(NPCClass.WOOD_COLLECTOR, woodAmount * 2);          // NEU

        saveResources();
        LOGGER.info("Ressourcen generiert: {} Stein, {} Eisen, {} Gold, {} Nahrung, {} Pilze, {} Holz",
            stoneAmount, ironAmount, goldAmount, foodAmount, mushroomAmount, woodAmount);

        // Base-Upgrade: XP für gelieferte Ressourcen
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().awardResourceDeliveredXP(
            stoneAmount + ironAmount + goldAmount + foodAmount + mushroomAmount + woodAmount);
    }

    /**
     * Verarbeitet Produktions-Ketten (alle 2 Min tagsüber)
     */
    public void processProductionChains(MinecraftServer server) {
        LOGGER.debug("Verarbeite Produktions-Ketten...");

        // Koch: 2 RAW_FOOD → 1 COOKED_FOOD (max 5/Tag)
        ProductionChain.processCook(this);

        // Schmied: 5 IRON → 1 ARMOR, 5 WOOD → 5 AMMO
        ProductionChain.processBlacksmith(this);

        // Blaster (NEU): 5 STONE → 2 CEMENT, 2 GOLD → 1 REPAIR_KIT
        ProductionChain.processBlaster(this);

        // Alchemist: 2 MUSHROOM + 1 GOLD → 1 DAMAGE_POTION
        ProductionChain.processAlchemist(this);

        saveResources();
    }

    /**
     * Tick-Methode (wird von ChaosMod aufgerufen)
     */
    public void tick(MinecraftServer server) {
        ticksSinceProduction++;
        resourceGenerationTicks++;

        // Alle 2 Minuten: Production-Chains
        if (ticksSinceProduction >= PRODUCTION_INTERVAL) {
            processProductionChains(server);
            ticksSinceProduction = 0;
        }

        // Alle 2 Minuten: Ressourcen-Generierung (kontinuierlich!)
        if (resourceGenerationTicks >= RESOURCE_GENERATION_INTERVAL) {
            generateResources(server);
            resourceGenerationTicks = 0;
        }
    }

    // === Resource Management ===

    public void addResource(ResourceType type, int amount) {
        resources.put(type, resources.get(type) + amount);
    }

    public boolean consumeResource(ResourceType type, int amount) {
        int current = resources.get(type);
        if (current >= amount) {
            resources.put(type, current - amount);
            return true;
        }
        return false;
    }

    public int getResourceCount(ResourceType type) {
        return resources.get(type);
    }

    public Map<ResourceType, Integer> getAllResources() {
        return new HashMap<>(resources);
    }

    public void resetAllResources() {
        for (ResourceType type : ResourceType.values()) {
            resources.put(type, 0);
        }
        saveResources();
    }

    /**
     * Berechnet Produktionsraten (Ressourcen pro Minute)
     * Basierend auf Worker-Count und Output-Raten
     */
    public Map<ResourceType, Double> calculateProductionRates() {
        Map<ResourceType, Double> rates = new HashMap<>();

        // Alle Ressourcen mit 0 initialisieren
        for (ResourceType type : ResourceType.values()) {
            rates.put(type, 0.0);
        }

        // Worker-Count holen
        Map<NPCClass, Integer> workerCounts = NPCManager.getInstance().getWorkerCountByClass();

        // Produktionsraten berechnen
        // RESOURCE_GENERATION_INTERVAL = 2400 Ticks = 2 Minuten = 0.5 pro Minute
        double generationsPerMinute = 60.0 / 2.0; // 30 Generierungen pro Stunde / 60 Min = 0.5 pro Minute

        // STONE
        int stoneMinerCount = workerCounts.get(NPCClass.STONE_MINER);
        double stonePerGeneration = stoneMinerCount * NPCClass.STONE_MINER.getDailyOutput();
        rates.put(ResourceType.STONE, stonePerGeneration * generationsPerMinute);

        // IRON
        int ironMinerCount = workerCounts.get(NPCClass.IRON_MINER);
        double ironPerGeneration = ironMinerCount * NPCClass.IRON_MINER.getDailyOutput();
        rates.put(ResourceType.IRON, ironPerGeneration * generationsPerMinute);

        // GOLD
        int goldMinerCount = workerCounts.get(NPCClass.GOLD_MINER);
        double goldPerGeneration = goldMinerCount * NPCClass.GOLD_MINER.getDailyOutput();
        rates.put(ResourceType.GOLD, goldPerGeneration * generationsPerMinute);

        // RAW_FOOD
        int farmerCount = workerCounts.getOrDefault(NPCClass.FARMER, 0);
        double foodPerGeneration = farmerCount * NPCClass.FARMER.getDailyOutput();
        rates.put(ResourceType.RAW_FOOD, foodPerGeneration * generationsPerMinute);

        // MUSHROOM (NEU)
        int mushroomCount = workerCounts.getOrDefault(NPCClass.MUSHROOM_COLLECTOR, 0);
        double mushroomPerGeneration = mushroomCount * NPCClass.MUSHROOM_COLLECTOR.getDailyOutput();
        rates.put(ResourceType.MUSHROOM, mushroomPerGeneration * generationsPerMinute);

        // WOOD (NEU)
        int woodCount = workerCounts.getOrDefault(NPCClass.WOOD_COLLECTOR, 0);
        double woodPerGeneration = woodCount * NPCClass.WOOD_COLLECTOR.getDailyOutput();
        rates.put(ResourceType.WOOD, woodPerGeneration * generationsPerMinute);

        // COOKED_FOOD, CEMENT, AMMO, ARMOR, DAMAGE_POTION werden von Produktionsketten produziert
        // (Zu komplex für diese Version, lassen wir bei 0)

        return rates;
    }

    // === Persistenz ===

    public void saveResources() {
        try {
            JsonObject root = new JsonObject();
            JsonObject resourcesObj = new JsonObject();

            for (Map.Entry<ResourceType, Integer> entry : resources.entrySet()) {
                resourcesObj.addProperty(entry.getKey().name().toLowerCase(), entry.getValue());
            }

            root.add("resources", resourcesObj);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Ressourcen", e);
        }
    }

    private void loadResources() {
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) {
            LOGGER.info("Keine resources.json gefunden - starte mit 0 Ressourcen");
            return;
        }

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonObject resourcesObj = root.getAsJsonObject("resources");

            for (ResourceType type : ResourceType.values()) {
                String key = type.name().toLowerCase();
                if (resourcesObj.has(key)) {
                    resources.put(type, resourcesObj.get(key).getAsInt());
                }
            }

            LOGGER.info("Ressourcen geladen");
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Ressourcen", e);
        }
    }

    // ==================== XP-SYSTEM ====================

    /**
     * Vergibt XP an alle Workers einer Klasse
     *
     * @param npcClass NPC-Klasse
     * @param totalXP Gesamt-XP die verteilt werden soll (1 XP pro Ressource)
     */
    private void awardXPToClass(NPCClass npcClass, int totalXP) {
        if (totalXP <= 0) return;

        NPCManager npcManager = NPCManager.getInstance();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            // Nur ACTIVE Workers der entsprechenden Klasse bekommen XP
            if (worker.getNpcClass() == npcClass && worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                XPManager.getInstance().awardXP(worker.getUuid(), totalXP, "resources");
            }
        }
    }
}
