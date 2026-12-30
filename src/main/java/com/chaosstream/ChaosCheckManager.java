package com.chaosstream;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.util.Random;

/**
 * Manager für den nächtlichen Chaos-Check.
 *
 * Berechnet das Chaos-Level basierend auf Stream-Stats bei Sonnenuntergang.
 * Orchestriert die ChaosCheckAnimator für die dramatische Präsentation.
 */
public class ChaosCheckManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosCheckManager");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static ChaosCheckManager instance;

    // Konfiguration
    public static final int MINIMUM_CHAOS = 25;           // Mindest-Chaos (immer Wave 1)
    public static final int NPC_CHAOS_CAP = 100;          // Maximaler NPC-Beitrag
    public static final int NPC_CHAOS_PER_LEVEL = 5;      // Chaos pro NPC-Level

    // Würfel-Wahrscheinlichkeiten (müssen zusammen 1.0 ergeben)
    public static final double DICE_ADD_CHANCE = 0.60;      // 60% Addition
    public static final double DICE_SUBTRACT_CHANCE = 0.25;  // 25% Subtraktion
    public static final double DICE_MULTIPLY_CHANCE = 0.15;  // 15% Multiplikation

    // Chaos-Punkte pro Einheit
    public static final int POINTS_PER_HOUR = 10;           // Stream-Dauer
    public static final int POINTS_PER_VIEWER = 1;          // Zuschauer
    public static final int POINTS_PER_CHAT_MSG = 10;       // Chat-Nachrichten/Min
    public static final int POINTS_PER_LIKE = 2;            // Likes
    public static final int POINTS_PER_SUB = 50;            // Subscriber
    public static final int POINTS_PER_EURO = 5;            // Spenden

    // Check-Status
    private boolean checkInProgress = false;
    private long checkStartTick = 0;
    private ChaosCalculation currentCalculation = null;
    private ChaosCheckAnimator animator = null;
    private int finalChaos = 0;

    private final Random random = new Random();

    private ChaosCheckManager() {}

    public static ChaosCheckManager getInstance() {
        if (instance == null) {
            instance = new ChaosCheckManager();
        }
        return instance;
    }

    /**
     * Würfel-Ergebnis für volatile Werte
     */
    public enum DiceResult {
        ADD("+", "Addition"),
        SUBTRACT("-", "Subtraktion"),
        MULTIPLY_HALF("×0.5", "Halbierung"),
        MULTIPLY_DOUBLE("×2", "Verdopplung");

        public final String symbol;
        public final String description;

        DiceResult(String symbol, String description) {
            this.symbol = symbol;
            this.description = description;
        }
    }

    /**
     * Detaillierte Berechnung für Visualisierung
     */
    public static class ChaosCalculation {
        // Stream-Stats Referenz
        public StreamStatsReader.StreamStats stats;

        // Feste Faktoren
        public int durationPoints;
        public int viewerPoints;
        public int chatSpeedPoints;
        public int fixedSubtotal;

        // Volatile Faktoren mit Würfel-Ergebnissen
        public int likePointsBase;
        public DiceResult likeDice;
        public int likePointsFinal;

        public int subPointsBase;
        public DiceResult subDice;
        public int subPointsFinal;

        public int donationPointsBase;
        public DiceResult donationDice;
        public int donationPointsFinal;

        public int volatileSubtotal;

        // NPC-Power-Faktor
        public int totalNPCLevels;
        public int npcPowerPoints;

        // Tages-Faktor
        public int daysSurvived;
        public int dayChaosBonus;

        // Finale Werte
        public int subtotal;
        public boolean minimumApplied;
        public int totalChaos;

        // Erwartete Auswirkungen
        public int expectedTier;
        public int expectedWaves;
    }

    /**
     * Startet den Chaos-Check-Prozess.
     * Wird von DayNightManager bei Sonnenuntergang (Tick 12000) aufgerufen.
     *
     * @param server MinecraftServer
     */
    public void startChaosCheck(MinecraftServer server) {
        if (!ChaosSettingsManager.getInstance().isWavesEnabled()) {
            LOGGER.info("Chaos-Check übersprungen - Waves deaktiviert.");
            return;
        }

        if (ChaosSettingsManager.getInstance().isPaused()) {
            LOGGER.info("Chaos-Check übersprungen - Pause aktiv.");
            return;
        }

        if (checkInProgress) {
            LOGGER.warn("Chaos-Check bereits in Bearbeitung!");
            return;
        }

        LOGGER.info("=== CHAOS CHECK GESTARTET ===");

        // Stream-Stats laden
        StreamStatsReader reader = StreamStatsReader.getInstance();
        StreamStatsReader.StreamStats stats = reader.readStats();

        // Fallback auf Test-Stats wenn keine Daten vorhanden
        if (stats == null || !reader.isStatsValid(stats)) {
            LOGGER.warn("Keine gültigen Stream-Stats gefunden - nutze Test-Werte");
            stats = reader.createTestStats();
        }

        // Berechnung durchführen
        currentCalculation = calculateChaos(stats);

        // Animator starten
        animator = new ChaosCheckAnimator();
        animator.startAnimation(server, currentCalculation);

        checkInProgress = true;
        checkStartTick = server.getOverworld().getTime();

        LOGGER.info("Chaos-Check gestartet. Erwartetes Ergebnis: {} Chaos", currentCalculation.totalChaos);
    }

    /**
     * Verarbeitet Animation jeden Tick.
     * Muss von DayNightManager aufgerufen werden.
     *
     * @param server MinecraftServer
     */
    public void tick(MinecraftServer server) {
        if (!checkInProgress || animator == null) {
            return;
        }

        long currentTick = server.getOverworld().getTime();
        boolean animationComplete = animator.tick(server, currentTick);

        if (animationComplete) {
            finishChaosCheck(server);
        }
    }

    /**
     * Beendet den Chaos-Check und setzt das finale Chaos-Level.
     */
    private void finishChaosCheck(MinecraftServer server) {
        if (currentCalculation == null) {
            LOGGER.error("Keine Berechnung vorhanden!");
            checkInProgress = false;
            return;
        }

        finalChaos = currentCalculation.totalChaos;

        // Setze Chaos im ChaosManager
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        if (chaosManager != null) {
            chaosManager.setNightlyChaos(finalChaos);
        }

        // Exportiere Ergebnis für OBS
        exportResultJson();
        com.chaosstream.overlay.EventTicker.add("chaos", "🎲", "Chaos-Check: " + finalChaos
            + " Chaos (Tier " + currentCalculation.expectedTier + ", "
            + currentCalculation.expectedWaves + " Wellen)");

        LOGGER.info("=== CHAOS CHECK ABGESCHLOSSEN ===");
        LOGGER.info("Finales Chaos: {} (Tier {}, {} Waves erwartet)",
            finalChaos, currentCalculation.expectedTier, currentCalculation.expectedWaves);

        // Reset
        checkInProgress = false;
        animator = null;
    }

    /**
     * Berechnet das Chaos basierend auf Stream-Stats.
     *
     * @param stats Stream-Statistiken
     * @return Detaillierte Berechnung
     */
    public ChaosCalculation calculateChaos(StreamStatsReader.StreamStats stats) {
        ChaosCalculation calc = new ChaosCalculation();
        calc.stats = stats;

        // ===== FESTE FAKTOREN =====
        calc.durationPoints = (int) (stats.streamDurationHours * POINTS_PER_HOUR);
        calc.viewerPoints = stats.viewerCount * POINTS_PER_VIEWER;
        calc.chatSpeedPoints = (int) (stats.chatMessagesPerMinute * POINTS_PER_CHAT_MSG);
        calc.fixedSubtotal = calc.durationPoints + calc.viewerPoints + calc.chatSpeedPoints;

        LOGGER.debug("Feste Faktoren: Dauer={}, Viewer={}, Chat={}, Summe={}",
            calc.durationPoints, calc.viewerPoints, calc.chatSpeedPoints, calc.fixedSubtotal);

        // ===== VOLATILE FAKTOREN (mit Würfel) =====

        // Likes
        calc.likePointsBase = stats.newLikes * POINTS_PER_LIKE;
        calc.likeDice = rollDice();
        calc.likePointsFinal = applyDiceResult(calc.likePointsBase, calc.likeDice);

        // Subs
        calc.subPointsBase = stats.newSubs * POINTS_PER_SUB;
        calc.subDice = rollDice();
        calc.subPointsFinal = applyDiceResult(calc.subPointsBase, calc.subDice);

        // Spenden
        calc.donationPointsBase = (int) (stats.donationsEuros * POINTS_PER_EURO);
        calc.donationDice = rollDice();
        calc.donationPointsFinal = applyDiceResult(calc.donationPointsBase, calc.donationDice);

        calc.volatileSubtotal = calc.likePointsFinal + calc.subPointsFinal + calc.donationPointsFinal;

        LOGGER.debug("Volatile Faktoren: Likes={}[{}]={}, Subs={}[{}]={}, Spenden={}[{}]={}, Summe={}",
            calc.likePointsBase, calc.likeDice.symbol, calc.likePointsFinal,
            calc.subPointsBase, calc.subDice.symbol, calc.subPointsFinal,
            calc.donationPointsBase, calc.donationDice.symbol, calc.donationPointsFinal,
            calc.volatileSubtotal);

        // ===== NPC-POWER-FAKTOR =====
        calc.totalNPCLevels = calculateTotalNPCLevels();
        calc.npcPowerPoints = Math.min(calc.totalNPCLevels * NPC_CHAOS_PER_LEVEL, NPC_CHAOS_CAP);

        LOGGER.debug("NPC-Power: {} Level × {} = {} (Cap: {})",
            calc.totalNPCLevels, NPC_CHAOS_PER_LEVEL, calc.npcPowerPoints, NPC_CHAOS_CAP);

        // ===== TAGES-FAKTOR =====
        VillageManager vm = ChaosMod.getVillageManager();
        calc.daysSurvived = (vm != null) ? vm.getDaysSurvived() : 0;
        calc.dayChaosBonus = calc.daysSurvived * VillageManager.CHAOS_PER_DAY;

        LOGGER.debug("Tages-Bonus: {} Tage × {} = {} Chaos",
            calc.daysSurvived, VillageManager.CHAOS_PER_DAY, calc.dayChaosBonus);

        // ===== FINALE BERECHNUNG =====
        calc.subtotal = calc.fixedSubtotal + calc.volatileSubtotal + calc.npcPowerPoints + calc.dayChaosBonus;

        // Minimum anwenden
        if (calc.subtotal < MINIMUM_CHAOS) {
            calc.minimumApplied = true;
            calc.totalChaos = MINIMUM_CHAOS;
        } else {
            calc.minimumApplied = false;
            calc.totalChaos = calc.subtotal;
        }

        // Erwartete Auswirkungen berechnen
        calc.expectedTier = calculateExpectedTier(calc.totalChaos);
        calc.expectedWaves = calculateExpectedWaves(calc.totalChaos);

        LOGGER.info("Chaos-Berechnung: {} (Fixed) + {} (Volatile) + {} (NPC) + {} (Tag {}) = {} → Final: {}",
            calc.fixedSubtotal, calc.volatileSubtotal, calc.npcPowerPoints, calc.dayChaosBonus, calc.daysSurvived,
            calc.subtotal, calc.totalChaos);

        return calc;
    }

    /**
     * Würfelt für einen volatilen Wert.
     *
     * @return DiceResult
     */
    private DiceResult rollDice() {
        double roll = random.nextDouble();

        if (roll < DICE_ADD_CHANCE) {
            return DiceResult.ADD;
        } else if (roll < DICE_ADD_CHANCE + DICE_SUBTRACT_CHANCE) {
            return DiceResult.SUBTRACT;
        } else {
            // Multiplikator: 50/50 zwischen ×0.5 und ×2
            if (random.nextBoolean()) {
                return DiceResult.MULTIPLY_HALF;
            } else {
                return DiceResult.MULTIPLY_DOUBLE;
            }
        }
    }

    /**
     * Wendet Würfel-Ergebnis auf Basispunkte an.
     *
     * @param basePoints Basispunkte
     * @param dice Würfel-Ergebnis
     * @return Modifizierte Punkte
     */
    private int applyDiceResult(int basePoints, DiceResult dice) {
        return switch (dice) {
            case ADD -> basePoints;
            case SUBTRACT -> -basePoints;
            case MULTIPLY_HALF -> basePoints / 2;
            case MULTIPLY_DOUBLE -> basePoints * 2;
        };
    }

    /**
     * Berechnet die Summe aller NPC-Level.
     *
     * @return Gesamt-Level aller aktiven NPCs
     */
    private int calculateTotalNPCLevels() {
        int totalLevels = 0;

        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                totalLevels += worker.getLevel();
            }
        }

        return totalLevels;
    }

    /**
     * Berechnet den erwarteten Mob-Tier basierend auf Chaos (10 Stufen).
     * Updated to match new high thresholds in WaveManager.
     */
    private int calculateExpectedTier(int chaos) {
        if (chaos <= 100) return 1;
        if (chaos <= 200) return 2;
        if (chaos <= 300) return 3;
        if (chaos <= 400) return 4;
        if (chaos <= 500) return 5;
        if (chaos <= 600) return 6;
        if (chaos <= 700) return 7;
        if (chaos <= 800) return 8;
        if (chaos <= 900) return 9;
        return 10;
    }

    /**
     * Berechnet die erwartete Anzahl an Waves.
     * Updated thresholds for wave counts.
     */
    private int calculateExpectedWaves(int chaos) {
        if (chaos < 300) return 3;   // Nur Wave 1-3 (bis 300 Chaos)
        if (chaos < 500) return 4;   // Wave 1-4 (bis 500 Chaos)
        return 5;                    // Alle Waves (ab 500 Chaos)
    }

    /**
     * Exportiert das Ergebnis als JSON für OBS.
     */
    private void exportResultJson() {
        if (currentCalculation == null) return;

        try {
            JsonObject root = new JsonObject();
            root.addProperty("timestamp", System.currentTimeMillis());
            root.addProperty("check_complete", true);

            // Breakdown
            JsonObject breakdown = new JsonObject();

            // Fixed
            JsonObject fixed = new JsonObject();
            fixed.addProperty("duration_hours", currentCalculation.stats.streamDurationHours);
            fixed.addProperty("duration_points", currentCalculation.durationPoints);
            fixed.addProperty("viewers", currentCalculation.stats.viewerCount);
            fixed.addProperty("viewer_points", currentCalculation.viewerPoints);
            fixed.addProperty("chat_speed", currentCalculation.stats.chatMessagesPerMinute);
            fixed.addProperty("chat_points", currentCalculation.chatSpeedPoints);
            fixed.addProperty("subtotal", currentCalculation.fixedSubtotal);
            breakdown.add("fixed", fixed);

            // Volatile
            JsonObject volatile_ = new JsonObject();

            JsonObject likes = new JsonObject();
            likes.addProperty("count", currentCalculation.stats.newLikes);
            likes.addProperty("base_points", currentCalculation.likePointsBase);
            likes.addProperty("dice", currentCalculation.likeDice.symbol);
            likes.addProperty("final_points", currentCalculation.likePointsFinal);
            volatile_.add("likes", likes);

            JsonObject subs = new JsonObject();
            subs.addProperty("count", currentCalculation.stats.newSubs);
            subs.addProperty("base_points", currentCalculation.subPointsBase);
            subs.addProperty("dice", currentCalculation.subDice.symbol);
            subs.addProperty("final_points", currentCalculation.subPointsFinal);
            volatile_.add("subs", subs);

            JsonObject donations = new JsonObject();
            donations.addProperty("euros", currentCalculation.stats.donationsEuros);
            donations.addProperty("base_points", currentCalculation.donationPointsBase);
            donations.addProperty("dice", currentCalculation.donationDice.symbol);
            donations.addProperty("final_points", currentCalculation.donationPointsFinal);
            volatile_.add("donations", donations);

            volatile_.addProperty("subtotal", currentCalculation.volatileSubtotal);
            breakdown.add("volatile", volatile_);

            // NPC Power
            JsonObject npcPower = new JsonObject();
            npcPower.addProperty("total_levels", currentCalculation.totalNPCLevels);
            npcPower.addProperty("points", currentCalculation.npcPowerPoints);
            npcPower.addProperty("cap", NPC_CHAOS_CAP);
            breakdown.add("npc_power", npcPower);

            root.add("breakdown", breakdown);

            // Final values
            root.addProperty("subtotal", currentCalculation.subtotal);
            root.addProperty("minimum_applied", currentCalculation.minimumApplied);
            root.addProperty("final_chaos", currentCalculation.totalChaos);
            root.addProperty("expected_tier", currentCalculation.expectedTier);
            root.addProperty("expected_waves", currentCalculation.expectedWaves);

            // Schreibe Datei
            File file = new File("chaos-check-result.json");
            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(file)) {
                GSON.toJson(root, writer);
            }

            LOGGER.info("Chaos-Check-Ergebnis exportiert: chaos-check-result.json");

        } catch (Exception e) {
            LOGGER.error("Fehler beim Exportieren des Chaos-Check-Ergebnisses", e);
        }
    }

    /**
     * Erzwingt einen manuellen Chaos-Check (für Testing).
     *
     * @param server MinecraftServer
     */
    public void forceCheck(MinecraftServer server) {
        if (checkInProgress) {
            LOGGER.warn("Chaos-Check bereits aktiv - abbrechen...");
            checkInProgress = false;
            animator = null;
        }
        startChaosCheck(server);
    }

    /**
     * Erzwingt einen Check mit spezifischen Test-Stats.
     *
     * @param server MinecraftServer
     * @param testMode "normal", "high", "low"
     */
    public void forceCheckWithTestStats(MinecraftServer server, String testMode) {
        StreamStatsReader reader = StreamStatsReader.getInstance();
        StreamStatsReader.StreamStats stats = switch (testMode.toLowerCase()) {
            case "high" -> reader.createHighChaosTestStats();
            case "low" -> reader.createLowChaosTestStats();
            default -> reader.createTestStats();
        };

        LOGGER.info("Force-Check mit {} Stats: {}", testMode, stats);

        if (checkInProgress) {
            checkInProgress = false;
            animator = null;
        }

        currentCalculation = calculateChaos(stats);
        animator = new ChaosCheckAnimator();
        animator.startAnimation(server, currentCalculation);
        checkInProgress = true;
        checkStartTick = server.getOverworld().getTime();
    }

    // ===== GETTER =====

    public boolean isCheckInProgress() {
        return checkInProgress;
    }

    public int getFinalChaos() {
        return finalChaos;
    }

    public ChaosCalculation getCurrentCalculation() {
        return currentCalculation;
    }
}
