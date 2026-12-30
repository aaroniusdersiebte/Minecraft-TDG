package com.chaosstream.trap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MG11: Fester Bauplan eines Sektors (ohne Minecraft-Abhängigkeit). Von innen nach außen: Barrikade
 * (zwei Stücke mit Durchlass), Stacheln, Teerfeld. Die Reihenfolge der Liste ist die Bau-Reihenfolge.
 */
public final class TrapPlan {
    private TrapPlan() {
    }

    /** Ein Block des Plans, Versatz zum Kern. */
    public record Unit(TrapType type, int dx, int dz) {
    }

    /**
     * @param sector Himmelsrichtung
     * @param radius Abstand der innersten Reihe (Barrikade) zum Kern
     */
    public static List<Unit> units(TrapSector sector, double radius) {
        Map<Long, Unit> units = new LinkedHashMap<>();
        // Stacheln zuerst: billigste spürbare Wirkung
        for (int i = 0; i < 6; i++) {
            add(units, TrapType.SPIKES, sector, radius + 3, -15 + i * 6);
        }
        // Barrikade: zwei Stücke zu je 3 Blöcken, mittig bleibt ein Durchlass
        for (int side : new int[] {-1, 1}) {
            for (int i = 0; i < 3; i++) {
                double offset = side * (4 + i * Math.toDegrees(1.0 / radius));
                add(units, TrapType.BARRICADE, sector, radius, offset);
            }
        }
        // Teer: zwei versetzte Reihen
        for (int i = 0; i < 8; i++) {
            add(units, TrapType.TAR, sector, radius + 5 + (i % 2), -10.5 + i * 3);
        }
        return new ArrayList<>(units.values());
    }

    private static void add(Map<Long, Unit> units, TrapType type, TrapSector sector, double radius, double degrees) {
        double angle = sector.angle() + Math.toRadians(degrees);
        int dx = (int) Math.round(Math.sin(angle) * radius);
        int dz = (int) Math.round(-Math.cos(angle) * radius);
        units.putIfAbsent(((long) dx << 32) ^ (dz & 0xffffffffL), new Unit(type, dx, dz));
    }
}
