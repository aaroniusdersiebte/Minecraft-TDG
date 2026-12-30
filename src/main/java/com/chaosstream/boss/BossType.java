package com.chaosstream.boss;

/**
 * Die 4 einzigartigen Elementar-Bosse für Wave 5. Gewichtung bestimmt die
 * Wahrscheinlichkeit beim Glücksrad-Wurf (siehe BossFightManager.rollBossType).
 */
public enum BossType {
    FIRE(25, "Inferno-Tyrann"),
    ICE(25, "Frost-Monarch"),
    POISON(25, "Pest-Ältester"),
    LIGHTNING(25, "Sturm-Rufer");

    public final int weight;
    public final String displayName;

    BossType(int weight, String displayName) {
        this.weight = weight;
        this.displayName = displayName;
    }
}
