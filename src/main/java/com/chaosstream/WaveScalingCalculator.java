package com.chaosstream;

public class WaveScalingCalculator {

    public static int getMobCount(int waveNumber, int chaosLevel) {
        // REDUCED base counts for better balance
        int baseCount;
        switch (waveNumber) {
            case 1: baseCount = 2; break; // Was 3
            case 2: baseCount = 3; break; // Was 4
            case 3: baseCount = 4; break; // Was 5
            case 4: baseCount = 5; break; // Was 6
            case 5: baseCount = 6; break; // Was 8
            default: baseCount = 2; break;
        }

        // Reduced scaling: max 1.5x multiplier
        double multiplier = 1.0;
        if (chaosLevel > 100) {
            // Scale from 1.0 at chaos 100 to 1.5 at chaos 300+
            multiplier = 1.0 + (Math.min(chaosLevel, 300) - 100) / 400.0;
        }

        return (int) Math.ceil(baseCount * multiplier);
    }
}
