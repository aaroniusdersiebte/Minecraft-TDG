package com.chaosstream;

import com.chaosstream.config.BalanceConfig;

public class WaveScalingCalculator {

    public static int getMobCount(int waveNumber, int chaosLevel) {
        return getMobCount(BalanceConfig.get(), waveNumber, chaosLevel);
    }

    /** Variante mit fest vorgegebener Konfiguration (Nacht-Snapshot des WaveManager). */
    public static int getMobCount(BalanceConfig config, int waveNumber, int chaosLevel) {
        int[] baseCounts = config.getInts("waves.mob_counts"); // Wellen 1-4, Welle 5 ist der Boss
        int baseCount = waveNumber >= 1 && waveNumber <= baseCounts.length ? baseCounts[waveNumber - 1] : 2;

        return (int) Math.ceil(baseCount * getWaveMultiplier(config, chaosLevel));
    }

    /**
     * Chaos → Spawn-Multiplikator (die EINE Quelle der Wahrheit für Wave-Skalierung).
     * Standard: 1.0 bei Chaos ≤100, linear auf 1.5 bei Chaos ≥300 ("waves.chaos_multiplier").
     * Wird auch von ChaosManager.getSpawnMultiplier() für GUI/Stats genutzt.
     */
    public static double getWaveMultiplier(int chaosLevel) {
        return getWaveMultiplier(BalanceConfig.get(), chaosLevel);
    }

    private static double getWaveMultiplier(BalanceConfig config, int chaosLevel) {
        int start = config.getInt("waves.chaos_multiplier.start_chaos");
        int full = config.getInt("waves.chaos_multiplier.full_chaos");
        double max = config.getDouble("waves.chaos_multiplier.max_multiplier");
        if (chaosLevel <= start) {
            return 1.0;
        }
        double progress = full <= start ? 1.0 : (Math.min(chaosLevel, full) - start) / (double) (full - start);
        return 1.0 + (max - 1.0) * progress;
    }
}
