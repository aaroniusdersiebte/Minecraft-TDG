package com.chaosstream.baseupgrade;

/**
 * Sub-Typen des allgemeinen Base-Buffs.
 */
public enum GeneralBuffType {
    DAMAGE_BOOST,
    RESOURCE_YIELD,
    WALL_REGEN;

    public String getDisplayName() {
        return switch (this) {
            case DAMAGE_BOOST -> "Kampfkraft";
            case RESOURCE_YIELD -> "Ressourcen-Ertrag";
            case WALL_REGEN -> "Mauer-Regeneration";
        };
    }
}
