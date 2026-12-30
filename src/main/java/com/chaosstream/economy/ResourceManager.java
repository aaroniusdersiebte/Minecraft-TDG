package com.chaosstream.economy;

import com.chaosstream.GameContext;
import com.chaosstream.config.BalanceConfig;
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

        Map<ResourceType, Integer> produced = new EnumMap<>(ResourceType.class);
        Map<NPCClass, Map<ResourceType, Integer>> producedByClass = new EnumMap<>(NPCClass.class);
        // Base-Upgrade: Ressourcen-Ertrag-Bonus, MG9: Karten-Effekt
        double yieldMult = (1.0 + com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().getResourceYieldBonusPercent() / 100.0)
            * com.chaosstream.cards.CardEffects.factor(com.chaosstream.cards.CardEffect.RESOURCE_YIELD);

        // Iteriere durch alle Workers und berechne Ressourcen mit SPEED-Bonus + EFF-Doppel-Drop
        for (WorkerNPC worker : allWorkers) {
            // Nur ACTIVE Workers produzieren Ressourcen; Follower sammeln über den FollowerManager,
            // Expeditions-NPCs sind unterwegs
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE || worker.isFollowing() || worker.isOnExpedition()
                    || !worker.getNpcClass().isCollector()) {
                continue;
            }

            // WORK_SPEED: jeder Punkt = +1% Output
            int speedStat = worker.getStats().getStat(com.chaosstream.npc.stats.NPCStat.WORK_SPEED);
            double speedMultiplier = 1.0 + (speedStat * 0.01);

            // EXPERTISE: Double-Drop-Chance (max 50%)
            int effStat = worker.getStats().getStat(com.chaosstream.npc.stats.NPCStat.EXPERTISE);
            boolean doubleDrop = Math.random() < Math.min(effStat * 0.01, 0.50);

            for (ResourceType type : ResourceType.values()) {
                if (!type.isRawResource()) continue;
                int base = BalanceConfig.get().getInt("classes." + worker.getNpcClass().toCommandString()
                    + ".output." + type.name().toLowerCase(Locale.ROOT));
                int amount = (int) Math.ceil(base * speedMultiplier) * (doubleDrop ? 2 : 1);
                if (amount > 0) {
                    producedByClass.computeIfAbsent(worker.getNpcClass(), c -> new EnumMap<>(ResourceType.class))
                        .merge(type, amount, Integer::sum);
                }
            }
        }

        ResourceFlowTracker tracker = ResourceFlowTracker.getInstance();
        producedByClass.forEach((npcClass, amounts) -> {
            int classTotal = 0;
            for (Map.Entry<ResourceType, Integer> entry : amounts.entrySet()) {
                int amount = (int) (entry.getValue() * yieldMult);
                if (amount <= 0) continue;
                produced.merge(entry.getKey(), amount, Integer::sum);
                tracker.recordProduction(entry.getKey(), amount, npcClass.name());
                classTotal += amount;
            }
            // XP: 2 je Ressource
            awardXPToClass(npcClass, classTotal * 2);
        });
        produced.forEach(this::addResource);

        saveResources();
        LOGGER.info("Ressourcen generiert: {}", produced);

        // Base-Upgrade: XP für gelieferte Ressourcen
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().awardResourceDeliveredXP(
            produced.values().stream().mapToInt(Integer::intValue).sum());
    }

    /**
     * Verarbeitet die Produktions-Kette (alle 2 Min)
     */
    public void processProductionChains(MinecraftServer server) {
        ProductionChain.processAmmo(this, NPCManager.getInstance().getWorkerCountByClass());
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

        // RESOURCE_GENERATION_INTERVAL = 2400 Ticks = 2 Minuten
        double generationsPerMinute = 0.5;
        for (Map.Entry<NPCClass, Integer> entry : workerCounts.entrySet()) {
            if (!entry.getKey().isCollector()) continue;
            for (ResourceType type : ResourceType.values()) {
                if (!type.isRawResource()) continue;
                int output = BalanceConfig.get().getInt("classes." + entry.getKey().toCommandString()
                    + ".output." + type.name().toLowerCase(Locale.ROOT));
                rates.merge(type, entry.getValue() * output * generationsPerMinute, Double::sum);
            }
        }

        // Munition kommt aus der Produktionskette (hier nicht geschätzt)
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

            // Stände vor MG10 haben 12 Ressourcen: nach Gruppe zusammenrechnen (Original als .pre-mg10 sichern)
            boolean legacy = resourcesObj.has("stone") || resourcesObj.has("iron");
            if (legacy) {
                java.nio.file.Files.copy(file.toPath(), new File(file.getPath() + ".pre-mg10").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            for (String key : resourcesObj.keySet()) {
                ResourceType type = ResourceType.fromString(key);
                if (type != null) {
                    resources.merge(type, resourcesObj.get(key).getAsInt(), Integer::sum);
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
