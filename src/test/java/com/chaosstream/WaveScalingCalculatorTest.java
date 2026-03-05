package com.chaosstream;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class WaveScalingCalculatorTest {

    @Test
    public void testMobCountScaling() {
        // Test Base Counts (Chaos 0)
        assertEquals(2, WaveScalingCalculator.getMobCount(1, 0), "Wave 1 should have 2 mobs");
        assertEquals(3, WaveScalingCalculator.getMobCount(2, 0), "Wave 2 should have 3 mobs");
        assertEquals(4, WaveScalingCalculator.getMobCount(3, 0), "Wave 3 should have 4 mobs");
        assertEquals(3, WaveScalingCalculator.getMobCount(4, 0), "Wave 4 should have 3 mobs");
        assertEquals(4, WaveScalingCalculator.getMobCount(5, 0), "Wave 5 should have 4 mobs");
    }

    @Test
    public void testMobCountChaosScaling() {
        // At Chaos 300, multiplier adds 0.5x
        // Wave 1 base 2 -> 2 * 1.5 = 3
        assertEquals(3, WaveScalingCalculator.getMobCount(1, 300), "Wave 1 at Chaos 300 should have 3 mobs");
    }
}
