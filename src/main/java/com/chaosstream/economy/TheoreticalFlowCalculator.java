package com.chaosstream.economy;

import com.chaosstream.GameContext;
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
 * - Follower und Expeditions-NPCs werden ausgeschlossen (wie in ResourceManager.generateResources)
 * - 10-Sekunden-Verzögerung nach Klassenwechsel
 */
public class TheoreticalFlowCalculator {
    private static final Logger LOGGER = LoggerFactory.getLogger("TheoreticalFlowCalculator");

    // Klassenwechsel-Tracking: UUID → Zeitpunkt des letzten Wechsels
    private final Map<UUID, Long> classChangeTimestamps = new ConcurrentHashMap<>();

    // Cooldown nach Klassenwechsel (10 Sekunden)
    private static final long CLASS_CHANGE_COOLDOWN_MS = 10_000;

    // Produktionsintervall: 2 Minuten (2400 Ticks = 120 Sekunden)
    private static final double PRODUCTIONS_PER_MINUTE = 0.5; // 1 pro 2 Min = 0.5/min

    private TheoreticalFlowCalculator() {}

    public static TheoreticalFlowCalculator getInstance() {
        return GameContext.get(TheoreticalFlowCalculator.class, TheoreticalFlowCalculator::new);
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

        Map<NPCClass, Integer> activeCounts = getActiveWorkerCounts();

        // Sammeln: Anzahl × Ausbeute je 2 Minuten
        for (Map.Entry<NPCClass, Integer> entry : activeCounts.entrySet()) {
            if (!entry.getKey().isCollector()) continue;
            for (ResourceType type : ResourceType.values()) {
                if (!type.isRawResource()) continue;
                int output = com.chaosstream.config.BalanceConfig.get().getInt("classes."
                    + entry.getKey().toCommandString() + ".output." + type.name().toLowerCase(java.util.Locale.ROOT));
                rates.merge(type, entry.getValue() * output * PRODUCTIONS_PER_MINUTE, Double::sum);
            }
        }

        rates.put(ResourceType.AMMO, maxAmmoBatches(activeCounts) * recipe("ammo", "output") * PRODUCTIONS_PER_MINUTE);

        return rates;
    }

    private static int maxAmmoBatches(Map<NPCClass, Integer> counts) {
        return ProductionChain.ammoCapacity(com.chaosstream.config.BalanceConfig.get(),
            ProductionChain.ammoWorkPower(counts));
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

        // Nur die Munitions-Kette verbraucht planbar
        rates.put(ResourceType.MATERIAL,
            maxAmmoBatches(getActiveWorkerCounts()) * recipe("ammo", "input") * PRODUCTIONS_PER_MINUTE);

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
            if (worker.isOnExpedition()) continue;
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
            case MATERIAL, METAL -> "MINER";
            case FOOD -> "FARMER";
            case AMMO -> "CRAFTER";
        };
    }

    /**
     * Gibt den Haupt-Verbraucher für eine Ressource zurück
     */
    public String getMainConsumer(ResourceType type) {
        return switch (type) {
            case MATERIAL -> "CRAFTER";
            case METAL, FOOD -> "NPCs";
            case AMMO -> "TOWERS";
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
