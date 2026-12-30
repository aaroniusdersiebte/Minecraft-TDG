package com.chaosstream;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class GameContextTest {
    private static final class Counter {
    }

    private static final class Cycle {
    }

    @Test
    void oneInstancePerContextAndFreshAfterReset() {
        GameContext.reset();
        AtomicInteger created = new AtomicInteger();
        Counter first = GameContext.get(Counter.class, () -> {
            created.incrementAndGet();
            return new Counter();
        });
        assertSame(first, GameContext.get(Counter.class, Counter::new));
        assertEquals(1, created.get());

        GameContext.reset();
        assertNotSame(first, GameContext.get(Counter.class, Counter::new));
    }

    @Test
    void cycleIsReportedAndContextStaysUsable() {
        GameContext.reset();
        assertThrows(IllegalStateException.class,
                () -> GameContext.get(Cycle.class, () -> GameContext.get(Cycle.class, Cycle::new)));
        assertNotNull(GameContext.get(Cycle.class, Cycle::new));
    }
}
