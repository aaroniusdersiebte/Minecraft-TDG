package com.chaosstream.economy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton für Ressourcen-Flow-Tracking
 * Trackt Produktion und Verbrauch aller 9 Ressourcen
 * Berechnet Raten pro Minute und erkennt Engpässe
 */
public class ResourceFlowTracker {
    private static final Logger LOGGER = LoggerFactory.getLogger("ResourceFlowTracker");
    private static ResourceFlowTracker instance;

    // History-Buffer Größe (60 Einträge = 60 Minuten bei 1 Min Intervall)
    private static final int HISTORY_SIZE = 60;

    // Tracking-Daten: Produktion und Verbrauch pro Ressource
    private final Map<ResourceType, Deque<FlowDataPoint>> productionHistory = new ConcurrentHashMap<>();
    private final Map<ResourceType, Deque<FlowDataPoint>> consumptionHistory = new ConcurrentHashMap<>();

    // Aggregierte Raten (berechnet aus History)
    private final Map<ResourceType, Double> productionRates = new ConcurrentHashMap<>();
    private final Map<ResourceType, Double> consumptionRates = new ConcurrentHashMap<>();

    private ResourceFlowTracker() {
        // Initialisiere alle Ressourcen
        for (ResourceType type : ResourceType.values()) {
            productionHistory.put(type, new LinkedList<>());
            consumptionHistory.put(type, new LinkedList<>());
            productionRates.put(type, 0.0);
            consumptionRates.put(type, 0.0);
        }
    }

    public static ResourceFlowTracker getInstance() {
        if (instance == null) {
            instance = new ResourceFlowTracker();
        }
        return instance;
    }

    // ==================== TRACKING METHODS ====================

    /**
     * Erfasst Produktion einer Ressource
     * @param type Ressourcen-Typ
     * @param amount Menge produziert
     * @param source Quelle (z.B. "STONE_MINER", "BLACKSMITH", "FOLLOWER")
     */
    public void recordProduction(ResourceType type, int amount, String source) {
        if (amount <= 0) return;

        FlowDataPoint point = new FlowDataPoint(System.currentTimeMillis(), amount, source);
        Deque<FlowDataPoint> history = productionHistory.get(type);

        synchronized (history) {
            history.addLast(point);
            // Alte Einträge entfernen (älter als 60 Minuten)
            pruneOldEntries(history);
        }

        LOGGER.debug("[FlowTracker] Produktion: {} {} von {}", amount, type.getDisplayName(), source);
    }

    /**
     * Erfasst Verbrauch einer Ressource
     * @param type Ressourcen-Typ
     * @param amount Menge verbraucht
     * @param source Verbraucher (z.B. "TOWER_ARCHER", "WALL_REPAIR", "FOOD_BUFF")
     */
    public void recordConsumption(ResourceType type, int amount, String source) {
        if (amount <= 0) return;

        FlowDataPoint point = new FlowDataPoint(System.currentTimeMillis(), amount, source);
        Deque<FlowDataPoint> history = consumptionHistory.get(type);

        synchronized (history) {
            history.addLast(point);
            pruneOldEntries(history);
        }

        LOGGER.debug("[FlowTracker] Verbrauch: {} {} für {}", amount, type.getDisplayName(), source);
    }

    // ==================== RATE CALCULATION ====================

    /**
     * Berechnet Produktionsrate pro Minute (Durchschnitt der letzten X Minuten)
     * @param type Ressourcen-Typ
     * @param minutesWindow Zeitfenster in Minuten (z.B. 2, 5, 10)
     * @return Rate pro Minute
     */
    public double getProductionRate(ResourceType type, int minutesWindow) {
        return calculateRate(productionHistory.get(type), minutesWindow);
    }

    /**
     * Berechnet Verbrauchsrate pro Minute
     */
    public double getConsumptionRate(ResourceType type, int minutesWindow) {
        return calculateRate(consumptionHistory.get(type), minutesWindow);
    }

    /**
     * Berechnet Netto-Rate (Produktion - Verbrauch)
     */
    public double getNetRate(ResourceType type, int minutesWindow) {
        return getProductionRate(type, minutesWindow) - getConsumptionRate(type, minutesWindow);
    }

    /**
     * Gibt alle Produktionsraten zurück
     */
    public Map<ResourceType, Double> getAllProductionRates(int minutesWindow) {
        Map<ResourceType, Double> rates = new EnumMap<>(ResourceType.class);
        for (ResourceType type : ResourceType.values()) {
            rates.put(type, getProductionRate(type, minutesWindow));
        }
        return rates;
    }

    /**
     * Gibt alle Verbrauchsraten zurück
     */
    public Map<ResourceType, Double> getAllConsumptionRates(int minutesWindow) {
        Map<ResourceType, Double> rates = new EnumMap<>(ResourceType.class);
        for (ResourceType type : ResourceType.values()) {
            rates.put(type, getConsumptionRate(type, minutesWindow));
        }
        return rates;
    }

    /**
     * Gibt alle Netto-Raten zurück
     */
    public Map<ResourceType, Double> getAllNetRates(int minutesWindow) {
        Map<ResourceType, Double> rates = new EnumMap<>(ResourceType.class);
        for (ResourceType type : ResourceType.values()) {
            rates.put(type, getNetRate(type, minutesWindow));
        }
        return rates;
    }

    // ==================== BOTTLENECK DETECTION ====================

    /**
     * Erkennt Engpässe basierend auf Netto-Raten und aktuellem Bestand
     * @return Liste von Engpass-Informationen
     */
    public List<BottleneckInfo> detectBottlenecks() {
        List<BottleneckInfo> bottlenecks = new ArrayList<>();
        ResourceManager rm = ResourceManager.getInstance();

        for (ResourceType type : ResourceType.values()) {
            double netRate = getNetRate(type, 5);  // Letzte 5 Minuten
            int currentStock = rm.getResourceCount(type);
            double consumptionRate = getConsumptionRate(type, 5);

            // Kein Engpass wenn kein Verbrauch
            if (consumptionRate <= 0) continue;

            // Berechne wie lange der Bestand noch reicht (in Minuten)
            double minutesUntilEmpty = consumptionRate > 0 ? currentStock / consumptionRate : Double.MAX_VALUE;

            BottleneckInfo.Severity severity = null;
            String cause = null;

            if (currentStock == 0 && netRate < 0) {
                // BLOCKED: Bestand leer und Produktion < Verbrauch
                severity = BottleneckInfo.Severity.BLOCKED;
                cause = type.getDisplayName() + " ist aufgebraucht!";
            } else if (netRate < 0 && minutesUntilEmpty < 2) {
                // CRITICAL: Bestand reicht weniger als 2 Minuten
                severity = BottleneckInfo.Severity.CRITICAL;
                cause = type.getDisplayName() + " wird in < 2 Min leer sein";
            } else if (netRate < 0 && minutesUntilEmpty < 5) {
                // WARNING: Bestand reicht weniger als 5 Minuten
                severity = BottleneckInfo.Severity.WARNING;
                cause = type.getDisplayName() + " wird knapp";
            }

            if (severity != null) {
                bottlenecks.add(new BottleneckInfo(type, -netRate, cause, severity,
                    generateRecommendation(type)));
            }
        }

        return bottlenecks;
    }

    /**
     * Generiert Empfehlung für einen Engpass
     */
    private String generateRecommendation(ResourceType type) {
        return switch (type) {
            case STONE -> "+1 Stein-Sammler";
            case IRON -> "+1 Eisen-Sammler";
            case GOLD -> "+1 Gold-Sammler";
            case RAW_FOOD -> "+1 Farmer";
            case MUSHROOM -> "+1 Pilz-Sammler";                               // NEU
            case WOOD -> "+1 Holz-Sammler";                                   // NEU
            case CEMENT -> "+1 Bastler oder +1 Stein-Sammler";
            case AMMO -> "+1 Schmied oder +1 Holz-Sammler";                   // GEÄNDERT: Holz statt Eisen
            case COOKED_FOOD -> "+1 Koch oder +1 Farmer";
            case REPAIR_KIT -> "+1 Bastler oder +1 Gold-Sammler";
            case ARMOR -> "+1 Schmied oder +1 Eisen-Sammler";                 // NEU
            case DAMAGE_POTION -> "+1 Alchemist oder +1 Pilz-Sammler";
        };
    }

    // ==================== MAIN PRODUCER/CONSUMER ====================

    /**
     * Ermittelt den Hauptproduzenten einer Ressource
     */
    public String getMainProducer(ResourceType type) {
        return getMainSource(productionHistory.get(type));
    }

    /**
     * Ermittelt den Hauptverbraucher einer Ressource
     */
    public String getMainConsumer(ResourceType type) {
        return getMainSource(consumptionHistory.get(type));
    }

    private String getMainSource(Deque<FlowDataPoint> history) {
        if (history.isEmpty()) return "-";

        // Zähle Quellen in den letzten 5 Minuten
        long cutoff = System.currentTimeMillis() - (5 * 60 * 1000);
        Map<String, Integer> sourceCounts = new HashMap<>();

        synchronized (history) {
            for (FlowDataPoint point : history) {
                if (point.timestamp >= cutoff) {
                    sourceCounts.merge(point.source, point.amount, Integer::sum);
                }
            }
        }

        // Finde die Quelle mit dem höchsten Beitrag
        return sourceCounts.entrySet().stream()
            .max(Map.Entry.comparingByValue())
            .map(Map.Entry::getKey)
            .orElse("-");
    }

    // ==================== HELPER METHODS ====================

    private double calculateRate(Deque<FlowDataPoint> history, int minutesWindow) {
        if (history.isEmpty()) return 0.0;

        long cutoff = System.currentTimeMillis() - (minutesWindow * 60 * 1000);
        int totalAmount = 0;

        synchronized (history) {
            for (FlowDataPoint point : history) {
                if (point.timestamp >= cutoff) {
                    totalAmount += point.amount;
                }
            }
        }

        // Umrechnen auf pro Minute
        return (double) totalAmount / minutesWindow;
    }

    private void pruneOldEntries(Deque<FlowDataPoint> history) {
        long cutoff = System.currentTimeMillis() - (HISTORY_SIZE * 60 * 1000);
        while (!history.isEmpty() && history.peekFirst().timestamp < cutoff) {
            history.pollFirst();
        }
    }

    /**
     * Setzt alle Tracking-Daten zurück (für Tests)
     */
    public void reset() {
        for (ResourceType type : ResourceType.values()) {
            productionHistory.get(type).clear();
            consumptionHistory.get(type).clear();
        }
    }

    // ==================== INNER CLASSES ====================

    /**
     * Ein einzelner Datenpunkt für Produktion/Verbrauch
     */
    public static class FlowDataPoint {
        public final long timestamp;
        public final int amount;
        public final String source;

        public FlowDataPoint(long timestamp, int amount, String source) {
            this.timestamp = timestamp;
            this.amount = amount;
            this.source = source;
        }
    }

    /**
     * Informationen über einen Engpass
     */
    public static class BottleneckInfo {
        public enum Severity {
            WARNING(1),      // Gelb
            CRITICAL(2),     // Orange
            BLOCKED(3);      // Rot

            public final int level;
            Severity(int level) { this.level = level; }
        }

        public final ResourceType resource;
        public final double shortage;        // Negative Netto-Rate
        public final String cause;           // Beschreibung
        public final Severity severity;      // Schweregrad
        public final String recommendation;  // Empfehlung

        public BottleneckInfo(ResourceType resource, double shortage, String cause,
                             Severity severity, String recommendation) {
            this.resource = resource;
            this.shortage = shortage;
            this.cause = cause;
            this.severity = severity;
            this.recommendation = recommendation;
        }
    }
}
