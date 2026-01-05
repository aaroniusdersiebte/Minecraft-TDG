package com.chaosstream.npc;

import net.minecraft.entity.Entity;

public class TargetingUtils {

    /**
     * Checks if the target is within the allowed vertical range of the source.
     * @param source The source entity (e.g., NPC)
     * @param target The target entity (e.g., Zombie)
     * @param verticalRange The maximum allowed Y-axis difference (absolute value).
     * @return true if within vertical range, false otherwise.
     */
    public static boolean isTargetWithinVerticalRange(Entity source, Entity target, double verticalRange) {
        if (source == null || target == null) return false;
        return isVerticalDistanceValid(source.getY(), target.getY(), verticalRange);
    }

    /**
     * Pure logic check for vertical distance.
     * @param y1 Y-coordinate of first object
     * @param y2 Y-coordinate of second object
     * @param range Maximum allowed difference
     * @return true if difference <= range
     */
    public static boolean isVerticalDistanceValid(double y1, double y2, double range) {
        return Math.abs(y1 - y2) <= range;
    }
}
