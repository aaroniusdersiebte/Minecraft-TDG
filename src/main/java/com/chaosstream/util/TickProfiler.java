package com.chaosstream.util;

import com.mojang.brigadier.context.CommandContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MP1: Leichter Tick-Profiler. Misst die Zeit pro Mod-Bereich (Wellen, Türme, Economy, NPC-KI …)
 * in Sekunden-Buckets über die letzten 60 Sekunden. Abfrage im Spiel mit {@code /chaos perf}.
 *
 * <p>Nur Server-Thread. Kosten: zwei {@code System.nanoTime()} pro gemessenem Bereich.</p>
 */
public final class TickProfiler {
    // Fenstergröße: 60 Sekunden-Buckets
    static final int WINDOW_SECONDS = 60;
    private static final int TICKS_PER_SECOND = 20;

    private static final Map<String, Section> SECTIONS = new LinkedHashMap<>();
    private static long currentSecond = -1;

    private TickProfiler() {
    }

    /** Messwerte eines Bereichs: Summe und Maximum (ns) je Sekunden-Bucket. */
    static final class Section {
        final long[] totalNanos = new long[WINDOW_SECONDS];
        final long[] maxNanos = new long[WINDOW_SECONDS];
        final int[] calls = new int[WINDOW_SECONDS];
    }

    /**
     * Muss einmal pro Server-Tick vor den Messungen aufgerufen werden: rotiert die Buckets.
     *
     * @param serverTicks aktueller Server-Tick-Zähler
     */
    public static void beginTick(int serverTicks) {
        long second = serverTicks / TICKS_PER_SECOND;
        if (second == currentSecond) {
            return;
        }
        // Übersprungene Sekunden (Lag/Pause) leeren, max. ein ganzes Fenster
        long from = currentSecond < 0 ? second : currentSecond + 1;
        if (second - from >= WINDOW_SECONDS) {
            from = second - WINDOW_SECONDS + 1;
        }
        for (long s = from; s <= second; s++) {
            int idx = (int) (s % WINDOW_SECONDS);
            for (Section sec : SECTIONS.values()) {
                sec.totalNanos[idx] = 0;
                sec.maxNanos[idx] = 0;
                sec.calls[idx] = 0;
            }
        }
        currentSecond = second;
    }

    /**
     * Führt einen Bereich aus und misst seine Laufzeit. Exceptions werden weitergereicht.
     *
     * @param name Bereichsname (Anzeige in /chaos perf)
     * @param task auszuführender Code
     */
    public static void run(String name, Runnable task) {
        long start = System.nanoTime();
        try {
            task.run();
        } finally {
            record(name, System.nanoTime() - start);
        }
    }

    /**
     * Trägt eine gemessene Dauer ein (für Messungen, die nicht als Runnable passen, z. B. Entity-Ticks).
     *
     * @param name  Bereichsname
     * @param nanos Dauer in Nanosekunden
     */
    public static void record(String name, long nanos) {
        int idx = (int) (Math.max(currentSecond, 0) % WINDOW_SECONDS);
        Section sec = SECTIONS.computeIfAbsent(name, k -> new Section());
        sec.totalNanos[idx] += nanos;
        sec.calls[idx]++;
        if (nanos > sec.maxNanos[idx]) {
            sec.maxNanos[idx] = nanos;
        }
    }

    /** Auswertung eines Bereichs über das Fenster. */
    record Stat(String name, double avgMsPerTick, double maxMs, double sharePercent) {
    }

    /**
     * Wertet die abgeschlossenen Sekunden des Fensters aus (die laufende Sekunde zählt nicht mit).
     *
     * @return Bereiche sortiert nach Ø ms/Tick, absteigend
     */
    static List<Stat> snapshot() {
        int seconds = (int) Math.min(WINDOW_SECONDS - 1, Math.max(currentSecond, 0));
        List<Stat> stats = new ArrayList<>();
        if (seconds <= 0) {
            return stats;
        }
        int cur = (int) (currentSecond % WINDOW_SECONDS);
        double ticks = (double) seconds * TICKS_PER_SECOND;
        double sumAll = 0;
        List<double[]> raw = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, Section> e : SECTIONS.entrySet()) {
            long total = 0;
            long max = 0;
            for (int i = 0; i < WINDOW_SECONDS; i++) {
                if (i == cur) continue;
                total += e.getValue().totalNanos[i];
                max = Math.max(max, e.getValue().maxNanos[i]);
            }
            double avg = total / 1_000_000.0 / ticks;
            sumAll += avg;
            raw.add(new double[]{avg, max / 1_000_000.0});
            names.add(e.getKey());
        }
        for (int i = 0; i < names.size(); i++) {
            double avg = raw.get(i)[0];
            stats.add(new Stat(names.get(i), avg, raw.get(i)[1], sumAll > 0 ? avg * 100.0 / sumAll : 0));
        }
        stats.sort((a, b) -> Double.compare(b.avgMsPerTick(), a.avgMsPerTick()));
        return stats;
    }

    /** Setzt alle Messwerte zurück (Tests, /chaos perf reset). */
    public static void reset() {
        SECTIONS.clear();
        currentSecond = -1;
    }

    /**
     * {@code /chaos perf}: Top-Bereiche der letzten 60 s im Chat.
     *
     * @param ctx Command-Kontext
     * @return 1
     */
    public static int report(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        MinecraftServer server = source.getServer();
        List<Stat> stats = snapshot();
        double modTotal = stats.stream()
            .filter(s -> !s.name().startsWith("Welt:"))
            .mapToDouble(Stat::avgMsPerTick).sum();

        source.sendFeedback(() -> Text.literal(String.format(
            "§6§l[Chaos-Perf]§r §7letzte 60 s – Server Ø §f%.2f ms§7/Tick (Budget 50 ms), Mod-Anteil §e%.2f ms",
            server.getTickTime(), modTotal)), false);
        if (stats.isEmpty()) {
            source.sendFeedback(() -> Text.literal("§7Noch keine Messwerte – in ein paar Sekunden erneut versuchen."), false);
            return 1;
        }
        int shown = 0;
        for (Stat s : stats) {
            if (shown++ >= 12) break;
            String color = s.avgMsPerTick() >= 5 ? "§c" : s.avgMsPerTick() >= 1 ? "§e" : "§a";
            source.sendFeedback(() -> Text.literal(String.format(
                "%s%6.2f ms§7 Ø  max %6.1f ms  §f%s", color, s.avgMsPerTick(), s.maxMs(), s.name())), false);
        }
        int pending = DataFiles.pendingWrites();
        if (pending > 0) {
            source.sendFeedback(() -> Text.literal("§7Datei-IO: " + pending + " Datei(en) warten aufs Schreiben"), false);
        }
        return 1;
    }
}
