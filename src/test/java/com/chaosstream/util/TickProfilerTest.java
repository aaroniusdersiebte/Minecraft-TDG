package com.chaosstream.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MP1: Fenster-/Bucket-Logik des Tick-Profilers.
 */
class TickProfilerTest {

    @BeforeEach
    void reset() {
        TickProfiler.reset();
    }

    /** 1 ms je Tick für "A", 3 ms je Tick für "B" über n Sekunden. */
    private static void simulate(int fromTick, int seconds) {
        for (int t = fromTick; t < fromTick + seconds * 20; t++) {
            TickProfiler.beginTick(t);
            TickProfiler.record("A", 1_000_000L);
            TickProfiler.record("B", 3_000_000L);
        }
    }

    @Test
    void averagesPerTickAndSortsDescending() {
        simulate(0, 10);
        TickProfiler.beginTick(10 * 20); // laufende Sekunde abschließen

        List<TickProfiler.Stat> stats = TickProfiler.snapshot();
        assertEquals("B", stats.get(0).name());
        assertEquals(3.0, stats.get(0).avgMsPerTick(), 0.3);
        assertEquals(1.0, stats.get(1).avgMsPerTick(), 0.1);
        assertEquals(75.0, stats.get(0).sharePercent(), 1.0);
        assertEquals(3.0, stats.get(0).maxMs(), 0.001);
    }

    @Test
    void oldBucketsFallOutOfWindow() {
        TickProfiler.beginTick(0);
        TickProfiler.record("Spitze", 500_000_000L); // 500 ms Lag-Spitze in Sekunde 0
        simulate(20, 70);                            // 70 s später
        TickProfiler.beginTick(71 * 20);

        boolean spikeVisible = TickProfiler.snapshot().stream()
            .anyMatch(s -> s.name().equals("Spitze") && s.maxMs() > 0);
        assertTrue(!spikeVisible, "Werte älter als 60 s dürfen nicht mehr zählen");
    }

    @Test
    void runMeasuresAndPropagatesExceptions() {
        TickProfiler.beginTick(0);
        try {
            TickProfiler.run("Fehler", () -> {
                throw new IllegalStateException("boom");
            });
        } catch (IllegalStateException expected) {
            // gewollt
        }
        TickProfiler.beginTick(40);
        assertTrue(TickProfiler.snapshot().stream().anyMatch(s -> s.name().equals("Fehler")));
    }
}
