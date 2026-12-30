package com.chaosstream.season;

import com.chaosstream.config.BalanceConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeasonStateTest {

    @Test
    void siegNachSiebenNaechten() {
        SeasonState state = new SeasonState();
        for (int i = 0; i < 6; i++) {
            assertEquals(false, state.completeNight(7));
        }
        assertTrue(state.isFinaleNight(7));
        assertFalse(state.completeNight(7)); // ohne Boss-Welle kein Sieg
        assertEquals(6, state.nightsCompleted);
        state.finaleBossStarted = true;
        assertTrue(state.completeNight(7));

        state.finish(true, List.of("Bob"), List.of("Bob"), 5, 1L);
        assertEquals(1, state.wins);
        assertEquals(1, state.difficulty);
        assertEquals(1, state.winsOf("bob"));
        assertFalse(state.isFinaleNight(7));
        assertFalse(state.completeNight(7));

        state.startNext();
        assertEquals(2, state.number);
        assertEquals(0, state.nightsCompleted);
        assertTrue(state.isRunning());
    }

    @Test
    void niederlageBehaeltStufeUndZaehltNurEinmal() {
        SeasonState state = new SeasonState();
        state.difficulty = 2;
        state.finish(false, List.of(), List.of("Bob"), 5, 1L);
        state.finish(false, List.of(), List.of("Bob"), 5, 2L);
        assertEquals(1, state.played);
        assertEquals(0, state.wins);
        assertEquals(2, state.difficulty);
        assertEquals(0, state.winsOf("Bob"));
        assertEquals(1, state.history.size());
    }

    @Test
    void stufeIstGedeckeltUndHalleBegrenzt() {
        SeasonState state = new SeasonState();
        for (int i = 0; i < SeasonState.HISTORY_LIMIT + 3; i++) {
            state.finish(true, List.of(), List.of(), 5, i);
            state.startNext();
        }
        assertEquals(5, state.difficulty);
        assertEquals(SeasonState.HISTORY_LIMIT, state.history.size());
    }

    @Test
    void freischaltungenBrauchenSaisonsUndSiege() {
        BalanceConfig config = BalanceConfig.get();
        assertEquals(0, SeasonManager.unlockedAmount(config, "start_resources", 0, 0));
        assertTrue(SeasonManager.unlockedAmount(config, "start_resources", 1, 0) > 0);
        assertEquals(0, SeasonManager.unlockedAmount(config, "core_hp", 9, 0));
        assertTrue(SeasonManager.unlockedAmount(config, "core_hp", 1, 1) > 0);
    }
}
