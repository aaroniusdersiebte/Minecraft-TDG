package com.chaosstream.bet;

import com.chaosstream.util.DataFiles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NightBetsTest {

    @BeforeEach
    void clean() throws IOException {
        DataFiles.flush();
        Files.deleteIfExists(DataFiles.exchange(NightBets.FILE).toPath());
        Files.deleteIfExists(DataFiles.exchange(NightBets.FILE + ".bak").toPath());
    }

    private static NightBets opened() {
        NightBets bets = new NightBets();
        bets.update(true, true, true, 1000);
        return bets;
    }

    private static NightBets.Result last(NightBets bets) {
        return bets.getResults().get(bets.getResults().size() - 1);
    }

    @Test
    void opensByDayLocksAtNightAndReportsTiedMvps() {
        NightBets bets = opened();
        assertEquals(NightBets.OPEN, bets.getStatus());
        bets.update(false, true, true, 2000);
        assertEquals(NightBets.LOCKED, bets.getStatus());

        bets.resolve(NightBets.HELD, List.of("Bob", "Eve"));
        assertEquals(NightBets.IDLE, bets.getStatus());
        assertEquals(1000, last(bets).roundId());
        assertEquals(NightBets.HELD, last(bets).outcome());
        assertEquals(List.of("Bob", "Eve"), last(bets).mvpNames());
    }

    @Test
    void gameOverAtNightFellButByDayVoid() {
        NightBets bets = opened();
        bets.lock();
        bets.resolve(NightBets.FELL, List.of("Bob"));
        assertEquals(NightBets.FELL, last(bets).outcome());

        bets.update(true, true, true, 2000);
        bets.resolve(NightBets.FELL, List.of("Bob"));
        assertEquals(NightBets.VOID, last(bets).outcome());
        assertTrue(last(bets).mvpNames().isEmpty());
    }

    @Test
    void voidsWhenWavesOffAndIgnoresResolveWithoutRound() {
        NightBets bets = opened();
        bets.update(true, true, false, 2000);
        assertEquals(NightBets.VOID, last(bets).outcome());
        bets.update(true, true, false, 3000);
        bets.resolve(NightBets.HELD, List.of());
        assertEquals(1, bets.getResults().size());
    }

    @Test
    void reloadsLockedRoundAndVoidsItByDay() {
        NightBets bets = opened();
        bets.lock();
        DataFiles.flush();

        NightBets loaded = new NightBets();
        assertEquals(NightBets.LOCKED, loaded.getStatus());
        assertEquals(1000, loaded.getRoundId());
        loaded.update(true, true, true, 5000);
        assertEquals(NightBets.VOID, last(loaded).outcome());
    }

    @Test
    void restartDuringNightDropsMvps() {
        NightBets bets = opened();
        bets.lock();
        DataFiles.flush();

        NightBets loaded = new NightBets();
        loaded.resolve(NightBets.HELD, List.of("Bob"));
        assertEquals(NightBets.HELD, last(loaded).outcome());
        assertTrue(last(loaded).mvpNames().isEmpty());
    }

    @Test
    void keepsFiveResultsAndRoundIdsRise() {
        NightBets bets = new NightBets();
        for (int i = 0; i < 7; i++) {
            bets.update(true, true, true, 10);
            bets.lock();
            bets.resolve(NightBets.HELD, List.of());
        }
        assertEquals(5, bets.getResults().size());
        assertEquals(16, bets.getRoundId());
    }
}
