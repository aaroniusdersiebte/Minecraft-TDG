package com.chaosstream;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ChaosManagerScalingTest {

    @Test
    public void testSpawnMultiplierScaling() {
        // getSpawnMultiplier delegiert jetzt an WaveScalingCalculator.getWaveMultiplier
        // (die tatsächliche Wave-Skalierung: 1.0 bei Chaos ≤100 → 1.5 bei Chaos ≥300)
        ChaosManager manager = new ChaosManager();

        manager.setChaosLevel(0);
        assertEquals(1.0, manager.getSpawnMultiplier(), 0.01, "Multiplier at 0 chaos should be 1.0");

        manager.setChaosLevel(100);
        assertEquals(1.0, manager.getSpawnMultiplier(), 0.01, "Multiplier at 100 chaos should be 1.0");

        manager.setChaosLevel(200);
        assertEquals(1.25, manager.getSpawnMultiplier(), 0.01, "Multiplier at 200 chaos should be 1.25");

        manager.setChaosLevel(300);
        assertEquals(1.5, manager.getSpawnMultiplier(), 0.01, "Multiplier at 300 chaos should be 1.5");

        // Cap: über 300 bleibt es bei 1.5
        manager.setChaosLevel(1000);
        assertEquals(1.5, manager.getSpawnMultiplier(), 0.01, "Multiplier is capped at 1.5");
    }

    @Test
    public void testWaveMultiplierMatchesMobCount() {
        // Wave 3 (Basis 4 Mobs): bei Chaos 300 → ceil(4 * 1.5) = 6
        assertEquals(6, WaveScalingCalculator.getMobCount(3, 300));
        // Wave 1 (Basis 2 Mobs): bei Chaos 0 → 2
        assertEquals(2, WaveScalingCalculator.getMobCount(1, 0));
    }
}
