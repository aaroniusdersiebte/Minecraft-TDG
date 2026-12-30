package com.chaosstream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class ChaosManager {
    private static final String SAVE_FILE = "chaos-data.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // Minimum-Chaos (immer mindestens Wave 1)
    private static final int MINIMUM_CHAOS = 25;

    private int chaosLevel = 0;
    private int totalChaos = 0;

    public ChaosManager() {
        load();
    }

    /**
     * Setzt das nächtliche Chaos-Level (aufgerufen von ChaosCheckManager).
     * Dies ist die Hauptmethode um Chaos zu setzen - ersetzt das alte addChaos.
     *
     * @param chaos Berechnetes Chaos vom Chaos-Check
     */
    public void setNightlyChaos(int chaos) {
        // Minimum anwenden
        this.chaosLevel = Math.max(MINIMUM_CHAOS, chaos);
        this.totalChaos += chaos;
        save();
        ChaosMod.LOGGER.info("Nightly chaos set to: {} (Total accumulated: {})", chaosLevel, totalChaos);

        // Base-Upgrade: XP für erreichte Chaos-Meilensteine
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().checkAndAwardMilestoneXP(chaosLevel);
    }

    /**
     * Add chaos points (Legacy-Methode für manuelle Commands)
     */
    public void addChaos(int amount) {
        chaosLevel += amount;
        totalChaos += amount;
        ChaosMod.LOGGER.info("Chaos increased by {}. Current level: {}", amount, chaosLevel);
        save();
    }

    /**
     * Get current chaos level
     */
    public int getChaosLevel() {
        return chaosLevel;
    }

    /**
     * Get total accumulated chaos
     */
    public int getTotalChaos() {
        return totalChaos;
    }

    /**
     * Spawn-Multiplikator für GUI/Stats-Anzeige.
     * FIX: Delegiert an WaveScalingCalculator - vorher zeigte die GUI eine andere
     * Formel (bis 3.0x) als die tatsächliche Wave-Skalierung (max 1.5x).
     */
    public double getSpawnMultiplier() {
        return WaveScalingCalculator.getWaveMultiplier(chaosLevel);
    }

    /**
     * Get number of mobs to spawn based on chaos
     */
    public int getMobSpawnCount() {
        if (chaosLevel <= 0) return 0;
        if (chaosLevel <= 25) return 1;
        if (chaosLevel <= 50) return 2;
        if (chaosLevel <= 100) return 3;
        if (chaosLevel <= 150) return 4;
        return 5;
    }

    /**
     * Setzt Chaos-Level direkt (für /chaos set Command).
     *
     * @param level Neues Chaos-Level
     */
    public void setChaosLevel(int level) {
        this.chaosLevel = Math.max(0, level);
        save();
        ChaosMod.LOGGER.info("Chaos level manually set to: {}", chaosLevel);
    }

    /**
     * Reset chaos to zero
     */
    public void reset() {
        chaosLevel = 0;
        save();
        ChaosMod.LOGGER.info("Chaos level reset to 0");
    }

    /**
     * Save chaos data to file
     */
    public void save() {
        try {
            File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
            ChaosData data = new ChaosData(chaosLevel, totalChaos);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(file)) {
                GSON.toJson(data, writer);
                ChaosMod.LOGGER.info("Chaos data saved");
            }
        } catch (IOException e) {
            ChaosMod.LOGGER.error("Failed to save chaos data", e);
        }
    }

    /**
     * Load chaos data from file
     */
    private void load() {
        try {
            File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
            if (!file.exists()) {
                ChaosMod.LOGGER.info("No chaos data file found, starting fresh");
                return;
            }

            try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
                ChaosData data = GSON.fromJson(reader, ChaosData.class);
                if (data != null) {
                    this.chaosLevel = data.chaosLevel;
                    this.totalChaos = data.totalChaos;
                    ChaosMod.LOGGER.info("Chaos data loaded - Level: {}, Total: {}", chaosLevel, totalChaos);
                }
            }
        } catch (IOException e) {
            ChaosMod.LOGGER.error("Failed to load chaos data", e);
        }
    }

    /**
     * Data class for JSON serialization
     */
    private static class ChaosData {
        int chaosLevel;
        int totalChaos;

        ChaosData(int chaosLevel, int totalChaos) {
            this.chaosLevel = chaosLevel;
            this.totalChaos = totalChaos;
        }
    }
}
