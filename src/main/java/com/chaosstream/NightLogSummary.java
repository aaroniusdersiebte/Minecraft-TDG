package com.chaosstream;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sammelt Routine-Ereignisse und gibt sie als eine Log-Zeile je Nacht aus
 * (Einzelmeldungen stehen nur noch auf debug).
 * Thread-safe: Commands werden im FileWatcher-Thread gezählt.
 */
public final class NightLogSummary {
    private static final AtomicInteger KILLS = new AtomicInteger();
    private static final AtomicInteger SPAWNS = new AtomicInteger();
    private static final AtomicInteger COMMANDS = new AtomicInteger();

    // Balancing-Telemetrie (MG1): eigene Nacht-Zähler, Reset bei Nachtbeginn durch BalancingTelemetry
    private static final AtomicInteger NIGHT_KILLS = new AtomicInteger();
    private static final AtomicInteger NIGHT_SPAWNS = new AtomicInteger();
    private static final AtomicInteger NIGHT_OTHER_SPAWNS = new AtomicInteger();
    private static final AtomicInteger NIGHT_NPC_DEATHS = new AtomicInteger();

    private NightLogSummary() {
    }

    public static void countKill() {
        KILLS.incrementAndGet();
        NIGHT_KILLS.incrementAndGet();
        com.chaosstream.overlay.NightSummary.onKill();
    }

    public static void countSpawn() {
        SPAWNS.incrementAndGet();
        NIGHT_SPAWNS.incrementAndGet();
    }

    /** Spawn, der kein Gegner ist (Zuschauer-NPC, Villager, Helfer, TNT). */
    public static void countOtherSpawn() {
        countSpawn();
        NIGHT_OTHER_SPAWNS.incrementAndGet();
    }

    public static void countCommand() {
        COMMANDS.incrementAndGet();
    }

    /** Zählt einen NPC-Tod (Nacht-Tod, nicht Expedition). */
    public static void countNpcDeath() {
        NIGHT_NPC_DEATHS.incrementAndGet();
        com.chaosstream.overlay.NightSummary.onNpcDeath();
    }

    public static int getNightKills() {
        return NIGHT_KILLS.get();
    }

    public static int getNightSpawns() {
        return NIGHT_SPAWNS.get();
    }

    /** Nur die Gegner unter den Spawns der Nacht. */
    public static int getNightEnemySpawns() {
        return NIGHT_SPAWNS.get() - NIGHT_OTHER_SPAWNS.get();
    }

    public static int getNightNpcDeaths() {
        return NIGHT_NPC_DEATHS.get();
    }

    /** Setzt die Telemetrie-Nachtzähler zurück (bei Nachtbeginn). */
    public static void resetNightCounters() {
        NIGHT_KILLS.set(0);
        NIGHT_SPAWNS.set(0);
        NIGHT_OTHER_SPAWNS.set(0);
        NIGHT_NPC_DEATHS.set(0);
    }

    /** Loggt die Werte seit der letzten Zusammenfassung und setzt die Zähler zurück. */
    public static void logAndReset() {
        ChaosMod.LOGGER.info("Nacht-Zusammenfassung: {} Monster-Kills, {} Spawns, {} Commands",
            KILLS.getAndSet(0), SPAWNS.getAndSet(0), COMMANDS.getAndSet(0));
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        KILLS.set(0);
        SPAWNS.set(0);
        COMMANDS.set(0);
        NIGHT_KILLS.set(0);
        NIGHT_SPAWNS.set(0);
        NIGHT_NPC_DEATHS.set(0);
    }
}
