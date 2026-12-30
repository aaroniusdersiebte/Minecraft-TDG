package com.chaosstream.util;

import com.chaosstream.ChaosSettingsManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Partikel-Budget (MO5): Mengen und Dauer-Effekte je Qualitätsstufe. */
class ParticleBudgetTest {

    private static void quality(String q) {
        ChaosSettingsManager.getInstance().setParticleQuality(q);
    }

    @AfterEach
    void reset() {
        quality("high");
        DataFiles.flush();
    }

    @Test
    void highLaesstAllesUnveraendert() {
        quality("high");
        assertEquals(50, ParticleBudget.scale(50));
        assertTrue(ParticleBudget.keep());
        assertTrue(ParticleBudget.ambientEnabled());
        assertEquals(1, ParticleBudget.ambientIntervalMultiplier());
    }

    @Test
    void mediumHalbiertMengeUndTakt() {
        quality("medium");
        assertEquals(25, ParticleBudget.scale(50));
        assertTrue(ParticleBudget.ambientEnabled());
        assertEquals(2, ParticleBudget.ambientIntervalMultiplier());
    }

    @Test
    void lowOhneDauerEffekte() {
        quality("low");
        assertEquals(10, ParticleBudget.scale(40));
        assertFalse(ParticleBudget.ambientEnabled());
    }

    @Test
    void kleineMengenWerdenNichtDoppeltAusgeduennt() {
        quality("low");
        assertEquals(0, ParticleBudget.scale(0));
        assertEquals(1, ParticleBudget.scale(1));
        assertEquals(2, ParticleBudget.scale(3));
    }
}
