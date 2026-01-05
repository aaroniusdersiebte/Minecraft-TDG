package com.chaosstream;

import com.chaosstream.npc.TargetingUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TargetingUtilsTest {

    @Test
    public void testIsVerticalDistanceValid_SameLevel() {
        assertTrue(TargetingUtils.isVerticalDistanceValid(64.0, 64.0, 5.0),
            "Same level should be valid");
    }

    @Test
    public void testIsVerticalDistanceValid_WithinLimitUp() {
        assertTrue(TargetingUtils.isVerticalDistanceValid(64.0, 69.0, 5.0),
            "Exact limit up should be valid");
    }

    @Test
    public void testIsVerticalDistanceValid_WithinLimitDown() {
        assertTrue(TargetingUtils.isVerticalDistanceValid(64.0, 59.0, 5.0),
            "Exact limit down should be valid");
    }

    @Test
    public void testIsVerticalDistanceValid_OutsideLimitUp() {
        assertFalse(TargetingUtils.isVerticalDistanceValid(64.0, 70.0, 5.0),
            "Outside limit up should be invalid");
    }

    @Test
    public void testIsVerticalDistanceValid_OutsideLimitDown() {
        assertFalse(TargetingUtils.isVerticalDistanceValid(64.0, 58.0, 5.0),
            "Outside limit down should be invalid");
    }

    @Test
    public void testIsVerticalDistanceValid_Stairs() {
        assertTrue(TargetingUtils.isVerticalDistanceValid(64.0, 67.0, 5.0),
            "Stairs (3 blocks diff) should be valid");
    }

    @Test
    public void testIsVerticalDistanceValid_SlightlyInside() {
        assertTrue(TargetingUtils.isVerticalDistanceValid(64.0, 68.9, 5.0),
            "Slightly inside limit should be valid");
    }

    @Test
    public void testIsVerticalDistanceValid_SlightlyOutside() {
        assertFalse(TargetingUtils.isVerticalDistanceValid(64.0, 69.1, 5.0),
            "Slightly outside limit should be invalid");
    }
}
