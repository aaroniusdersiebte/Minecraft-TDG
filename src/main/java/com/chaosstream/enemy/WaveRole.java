package com.chaosstream.enemy;

import java.util.Random;

/**
 * Rolle eines Wellen-Mobs (wird beim Spawn in WaveManager.spawnWaveMobs vergeben).
 *
 * - CORE: läuft (über die schwächste Mauerstelle) zum Core
 * - HUNTER: jagt Worker-NPCs/Spieler in größerer Reichweite, sonst Core
 * - FLANKER: läuft erst zu einem seitlichen Wegpunkt (90° versetzt), dann zum Core
 * - COMMANDER: Kommandant, führt Gefolge Richtung Core (wie CORE)
 * - SPECIAL: Sonder-Mobs (Sapper, Rammbock, Brute, Hexen-Supporter) - eigene Logik,
 *   nur Sammeln + Anti-Stuck
 */
public enum WaveRole {
    CORE("chaos_role_core"),
    HUNTER("chaos_role_hunter"),
    FLANKER("chaos_role_flanker"),
    COMMANDER("chaos_role_commander"),
    SPECIAL("chaos_role_special");

    private final String tag;

    WaveRole(String tag) {
        this.tag = tag;
    }

    /**
     * @return Command-Tag, mit dem die Rolle am Mob sichtbar markiert wird (/data, Debug)
     */
    public String getTag() {
        return tag;
    }

    /**
     * Würfelt die Rolle eines normalen Wellen-Mobs. Höhere Tiers → mehr Jäger/Flankierer.
     * Tier 1: 70/20/10, Tier 2-3: 60/25/15, ab Tier 4: 50/30/20 (CORE/HUNTER/FLANKER).
     *
     * @param tier   Mob-Tier der Welle (1-10)
     * @param random Zufallsquelle
     * @return CORE, HUNTER oder FLANKER
     */
    public static WaveRole roll(int tier, Random random) {
        double hunter;
        double flanker;
        if (tier <= 1) {
            hunter = 0.20;
            flanker = 0.10;
        } else if (tier <= 3) {
            hunter = 0.25;
            flanker = 0.15;
        } else {
            hunter = 0.30;
            flanker = 0.20;
        }
        double r = random.nextDouble();
        if (r < hunter) return HUNTER;
        if (r < hunter + flanker) return FLANKER;
        return CORE;
    }
}
