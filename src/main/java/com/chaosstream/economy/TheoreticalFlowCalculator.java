package com.chaosstream.economy;

import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Berechnet theoretische Ressourcen-Flow-Raten basierend auf aktiven NPCs
 * Statt auf historische Daten zu warten (2 Min), zeigt sofort den erwarteten Flow
 *
 * Features:
 * - Echtzeit-Berechnung basierend auf gespawnten NPCs
 * - Follower werden ausgeschlossen (produzieren keine Ressourcen)
 * - 10-Sekunden-Verzögerung nach Klassenwechsel
 */
public class TheoreticalFlowCalculator {
    private static final Logger LOGGER = LoggerFactory.getLogger("TheoreticalFlowCalculator");
    private static TheoreticalFlowCalculator instance;

    // Klassenwechsel-Tracking: UUID → Zeitpunkt des letzten Wechsels
    private final Map<UUID, Long> classChangeTimestamps = new ConcurrentHashMap<>();

    // Cooldown nach Klassenwechsel (10 Sekunden)
    private static final long CLASS_CHANGE_COOLDOWN_MS = 10_000;

    // Produktionsintervall: 2 Minuten (2400 Ticks = 120 Sekunden)
    private static final double PRODUCTIONS_PER_MINUTE = 0.5; // 1 pro 2 Min = 0.5/min

    private TheoreticalFlowCalculator() {}

    public static TheoreticalFlowCalculator getInstance() {
        if (instance == null) {
            instance = new TheoreticalFlowCalculator();
        }
        return instance;
    }

    /**
     * Registriert einen Klassenwechsel für 10-Sekunden-Cooldown
     * Aufrufen wenn ein NPC seine Klasse wechselt
     */
    public void registerClassChange(UUID npcUuid) {
        classChangeTimestamps.put(npcUuid, System.currentTimeMillis());
        LOGGER.debug("Klassenwechsel registriert für NPC {}", npcUuid);
    }

    /**
     * Prüft ob ein NPC noch im Cooldown nach Klassenwechsel ist
     */
    private boolean isInClassChangeCooldown(UUID npcUuid) {
        Long changeTime = classChangeTimestamps.get(npcUuid);
        if (changeTime == null) return false;

        long elapsed = System.currentTimeMillis() - changeTime;
        if (elapsed >= CLASS_CHANGE_COOLDOWN_MS) {
            // Cooldown abgelaufen, entferne Eintrag
            classChangeTimestamps.remove(npcUuid);
            return false;
        }
        return true;
    }

    /**
     * Berechnet theoretische Produktionsraten basierend auf aktiven NPCs
     * Rohstoffe: Direkt aus Sammler-Anzahl × dailyOutput
     * Verarbeitete: Basierend auf Verarbeiter-Anzahl und erwarteten Rohstoff-Input
     *
     * @return Map von ResourceType zu Rate pro Minute
     */
    public Map<ResourceType, Double> calculateProductionRates() {
        Map<ResourceType, Double> rates = new EnumMap<>(ResourceType.class);

        // Initialisiere alle mit 0
        for (ResourceType type : ResourceType.values()) {
            rates.put(type, 0.0);
        }

        NPCManager npcManager = NPCManager.getInstance();

        // Zähle aktive NPCs pro Klasse (ohne Follower, ohne Cooldown-NPCs)
        Map<NPCClass, Integer> activeCounts = new EnumMap<>(NPCClass.class);
        for (NPCClass npcClass : NPCClass.values()) {
            activeCounts.put(npcClass, 0);
        }

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            // Nur ACTIVE Workers
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;

            // Follower ausschließen - sammeln eigene Ressourcen
            if (worker.isFollowing()) continue;

            // NPCs in Klassenwechsel-Cooldown ausschließen
            if (isInClassChangeCooldown(worker.getUuid())) continue;

            NPCClass npcClass = worker.getNpcClass();
            activeCounts.merge(npcClass, 1, Integer::sum);
        }

        // === ROHSTOFF-PRODUKTION (Sammler) ===
        // Rate = Anzahl × dailyOutput × 0.5 (pro Minute, da 1× pro 2 Min)

        rates.put(ResourceType.STONE,
            activeCounts.get(NPCClass.STONE_MINER) * NPCClass.STONE_MINER.getDailyOutput() * PRODUCTIONS_PER_MINUTE);

        rates.put(ResourceType.IRON,
            activeCounts.get(NPCClass.IRON_MINER) * NPCClass.IRON_MINER.getDailyOutput() * PRODUCTIONS_PER_MINUTE);

        rates.put(ResourceType.GOLD,
            activeCounts.get(NPCClass.GOLD_MINER) * NPCClass.GOLD_MINER.getDailyOutput() * PRODUCTIONS_PER_MINUTE);

        rates.put(ResourceType.RAW_FOOD,
            activeCounts.get(NPCClass.FARMER) * NPCClass.FARMER.getDailyOutput() * PRODUCTIONS_PER_MINUTE);

        rates.put(ResourceType.MUSHROOM,
            activeCounts.get(NPCClass.MUSHROOM_COLLECTOR) * NPCClass.MUSHROOM_COLLECTOR.getDailyOutput() * PRODUCTIONS_PER_MINUTE);

        rates.put(ResourceType.WOOD,
            activeCounts.get(NPCClass.WOOD_COLLECTOR) * NPCClass.WOOD_COLLECTOR.getDailyOutput() * PRODUCTIONS_PER_MINUTE);

        // === VERARBEITETE RESSOURCEN ===
        // Verarbeiter produzieren basierend auf verfügbaren Rohstoffen
        // Vereinfachung: Annahme dass genug Rohstoffe vorhanden sind

        int cookCount = activeCounts.get(NPCClass.COOK);
        int blacksmithCount = activeCounts.get(NPCClass.BLACKSMITH);
        int blasterCount = activeCounts.get(NPCClass.BLASTER);
        int alchemistCount = activeCounts.get(NPCClass.ALCHEMIST);

        // Koch: max 5 Cooked Food pro Zyklus pro Koch
        // Rate = min(verfügbare Raw Food / 2, 5 × Anzahl Köche) × 0.5
        double maxCookedPerCycle = cookCount * recipe("cooked_food", "max_batches") * recipe("cooked_food", "output");
        double rawFoodRate = rates.get(ResourceType.RAW_FOOD);
        double cookedRate = Math.min(rawFoodRate / recipe("cooked_food", "input") * recipe("cooked_food", "output"), maxCookedPerCycle * PRODUCTIONS_PER_MINUTE);
        rates.put(ResourceType.COOKED_FOOD, Math.max(0, cookedRate));

        // Schmied: 5 Iron → 1 Armor, 5 Wood → 5 Ammo
        if (blacksmithCount > 0) {
            double ironRate = rates.get(ResourceType.IRON);
            double armorRate = (ironRate / recipe("armor", "input")) * recipe("armor", "output") * PRODUCTIONS_PER_MINUTE;
            rates.put(ResourceType.ARMOR, Math.max(0, armorRate));

            double woodRate = rates.get(ResourceType.WOOD);
            double ammoRate = (woodRate / recipe("ammo", "input")) * recipe("ammo", "output") * PRODUCTIONS_PER_MINUTE;
            rates.put(ResourceType.AMMO, Math.max(0, ammoRate));
        }

        // Blaster: 5 Stone → 2 Cement, 2 Gold → 1 Repair Kit
        if (blasterCount > 0) {
            double stoneRate = rates.get(ResourceType.STONE);
            double cementRate = (stoneRate / recipe("cement", "input")) * recipe("cement", "output") * PRODUCTIONS_PER_MINUTE;
            rates.put(ResourceType.CEMENT, Math.max(0, cementRate));

            double goldRate = rates.get(ResourceType.GOLD);
            double repairRate = (goldRate / recipe("repair_kit", "input")) * recipe("repair_kit", "output") * PRODUCTIONS_PER_MINUTE;
            rates.put(ResourceType.REPAIR_KIT, Math.max(0, repairRate));
        }

        // Alchemist: 5 Mushroom → 1 Damage Potion
        if (alchemistCount > 0) {
            double mushroomRate = rates.get(ResourceType.MUSHROOM);
            double potionRate = (mushroomRate / recipe("damage_potion", "input")) * recipe("damage_potion", "output") * PRODUCTIONS_PER_MINUTE;
            rates.put(ResourceType.DAMAGE_POTION, Math.max(0, potionRate));
        }

        return rates;
    }

    private static int recipe(String name, String key) {
        return com.chaosstream.config.BalanceConfig.get().getInt("recipes." + name + "." + key);
    }

    /**
     * Berechnet theoretische Verbrauchsraten basierend auf aktiven Systemen
     *
     * @return Map von ResourceType zu Verbrauchsrate pro Minute
     */
    public Map<ResourceType, Double> calculateConsumptionRates() {
        Map<ResourceType, Double> rates = new EnumMap<>(ResourceType.class);

        // Initialisiere alle mit 0
        for (ResourceType type : ResourceType.values()) {
            rates.put(type, 0.0);
        }

        NPCManager npcManager = NPCManager.getInstance();
        Map<NPCClass, Integer> activeCounts = getActiveWorkerCounts();

        int cookCount = activeCounts.getOrDefault(NPCClass.COOK, 0);
        int blacksmithCount = activeCounts.getOrDefault(NPCClass.BLACKSMITH, 0);
        int blasterCount = activeCounts.getOrDefault(NPCClass.BLASTER, 0);
        int alchemistCount = activeCounts.getOrDefault(NPCClass.ALCHEMIST, 0);

        // Verarbeitungs-Verbrauch (Rohstoffe werden konsumiert)
        // Koch: 2 Raw Food → 1 Cooked (max 5 pro Zyklus × Anzahl)
        if (cookCount > 0) {
            double rawFoodConsumption = cookCount * recipe("cooked_food", "max_batches")
                * recipe("cooked_food", "input") * PRODUCTIONS_PER_MINUTE;
            rates.put(ResourceType.RAW_FOOD, rawFoodConsumption);
        }

        // Schmied: 5 Iron → Armor, 5 Wood → Ammo
        if (blacksmithCount > 0) {
            // Annahme: Schmied verarbeitet alles was verfügbar ist
            Map<ResourceType, Double> prodRates = calculateProductionRates();
            rates.put(ResourceType.IRON, prodRates.get(ResourceType.IRON));
            rates.put(ResourceType.WOOD, prodRates.get(ResourceType.WOOD));
        }

        // Blaster: 5 Stone → Cement, 2 Gold → Repair Kit
        if (blasterCount > 0) {
            Map<ResourceType, Double> prodRates = calculateProductionRates();
            rates.put(ResourceType.STONE, prodRates.get(ResourceType.STONE));
            rates.put(ResourceType.GOLD, prodRates.get(ResourceType.GOLD));
        }

        // Alchemist: 5 Mushroom → Potion
        if (alchemistCount > 0) {
            Map<ResourceType, Double> prodRates = calculateProductionRates();
            rates.put(ResourceType.MUSHROOM, prodRates.get(ResourceType.MUSHROOM));
        }

        return rates;
    }

    /**
     * Hilfsmethode: Zählt aktive Worker pro Klasse (ohne Follower, ohne Cooldown)
     */
    private Map<NPCClass, Integer> getActiveWorkerCounts() {
        Map<NPCClass, Integer> counts = new EnumMap<>(NPCClass.class);
        for (NPCClass npcClass : NPCClass.values()) {
            counts.put(npcClass, 0);
        }

        NPCManager npcManager = NPCManager.getInstance();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;
            if (worker.isFollowing()) continue;
            if (isInClassChangeCooldown(worker.getUuid())) continue;

            counts.merge(worker.getNpcClass(), 1, Integer::sum);
        }

        return counts;
    }

    /**
     * Gibt den Haupt-Produzenten für eine Ressource zurück
     */
    public String getMainProducer(ResourceType type) {
        return switch (type) {
            case STONE -> "STONE_MINER";
            case IRON -> "IRON_MINER";
            case GOLD -> "GOLD_MINER";
            case RAW_FOOD -> "FARMER";
            case MUSHROOM -> "MUSHROOM_COLLECTOR";
            case WOOD -> "WOOD_COLLECTOR";
            case COOKED_FOOD -> "COOK";
            case CEMENT, REPAIR_KIT -> "BLASTER";
            case AMMO, ARMOR -> "BLACKSMITH";
            case DAMAGE_POTION -> "ALCHEMIST";
        };
    }

    /**
     * Gibt den Haupt-Verbraucher für eine Ressource zurück
     */
    public String getMainConsumer(ResourceType type) {
        return switch (type) {
            case STONE -> "BLASTER";
            case IRON -> "BLACKSMITH";
            case GOLD -> "BLASTER";
            case RAW_FOOD -> "COOK";
            case MUSHROOM -> "ALCHEMIST";
            case WOOD -> "BLACKSMITH";
            case COOKED_FOOD -> "NPCs";
            case CEMENT -> "BUILDER";
            case REPAIR_KIT -> "BUILDER";
            case AMMO -> "TOWERS";
            case ARMOR -> "NPCs";
            case DAMAGE_POTION -> "NPCs";
        };
    }

    /**
     * Bereinigt abgelaufene Cooldown-Einträge (für Memory-Cleanup)
     */
    public void cleanup() {
        long now = System.currentTimeMillis();
        classChangeTimestamps.entrySet().removeIf(entry ->
            now - entry.getValue() >= CLASS_CHANGE_COOLDOWN_MS);
    }
}
