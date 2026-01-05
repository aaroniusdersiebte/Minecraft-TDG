package com.chaosstream;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ChaosManagerScalingTest {

    @Test
    public void testSpawnMultiplierScaling() {
        ChaosManager manager = new ChaosManager();
        
        // Test Chaos 0
        manager.setNightlyChaos(0); // Note: setNightlyChaos enforces MINIMUM_CHAOS (25)
        // So we use setChaosLevel for direct testing
        manager.setChaosLevel(0);
        assertEquals(1.0, manager.getSpawnMultiplier(), 0.01, "Multiplier at 0 chaos should be 1.0");

        // Test Chaos 50
        manager.setChaosLevel(50);
        // Desired: 1.0 + (50/200) = 1.25
        assertEquals(1.25, manager.getSpawnMultiplier(), 0.01, "Multiplier at 50 chaos should be 1.25");

        // Test Chaos 100
        manager.setChaosLevel(100);
        // Desired: 1.5
        assertEquals(1.5, manager.getSpawnMultiplier(), 0.01, "Multiplier at 100 chaos should be 1.5");
        
        // Test Chaos 200
        manager.setChaosLevel(200);
        // Desired: 2.0
        assertEquals(2.0, manager.getSpawnMultiplier(), 0.01, "Multiplier at 200 chaos should be 2.0");
    }
}
