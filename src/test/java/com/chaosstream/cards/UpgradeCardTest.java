package com.chaosstream.cards;

import com.chaosstream.config.BalanceConfig;
import com.google.gson.Gson;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** MG9: Abstimmung, Stapel und Effekt-Summen. */
class UpgradeCardTest {

    private final Random random = new Random(1);

    @AfterEach
    void resetEffects() {
        CardEffects.reset();
    }

    private CardState openRound() {
        CardState state = new CardState();
        assertTrue(state.startRound(1, 1000, 3, random));
        return state;
    }

    @Test
    void offerHasThreeDistinctCards() {
        CardState state = openRound();
        assertEquals(3, state.offer.stream().distinct().count());
    }

    @Test
    void oneVotePerViewerLastOneCounts() {
        CardState state = openRound();
        assertTrue(state.vote("Bob", 1));
        assertTrue(state.vote("bob", 2));
        assertTrue(state.vote("Eve", 2));
        assertFalse(state.vote("Mia", 4));
        assertFalse(state.vote(" ", 1));
        assertArrayEquals(new int[]{0, 2, 0}, state.tally());
        String expected = state.offer.get(1);
        assertEquals(expected, state.resolve(random).id());
        assertEquals(1, state.stacks.get(expected));
        assertFalse(state.vote("Bob", 1), "nach Ende zählt nichts mehr");
        assertNull(state.resolve(random), "zweites Auflösen stapelt nicht");
    }

    @Test
    void noVotesDrawsOneOfTheOffer() {
        CardState state = openRound();
        assertTrue(state.offer.contains(state.resolve(random).id()));
    }

    @Test
    void tieIsDecidedAmongLeadersOnly() {
        for (int i = 0; i < 30; i++) {
            CardState state = openRound();
            state.vote("a", 1);
            state.vote("b", 3);
            assertNotEquals(state.offer.get(1), state.resolve(random).id());
        }
    }

    @Test
    void fullStacksAreNoLongerOffered() {
        CardState state = new CardState();
        for (UpgradeCard card : UpgradeCard.values()) state.stacks.put(card.id(), 3);
        assertFalse(state.startRound(1, 1000, 3, random));
        state.stacks.put(UpgradeCard.FORTRESS.id(), 2);
        assertTrue(state.startRound(2, 1000, 3, random));
        assertEquals(java.util.List.of("fortress"), state.offer);
    }

    @Test
    void stateSurvivesSaveAndClear() {
        CardState state = openRound();
        state.vote("bob", 3);
        CardState loaded = new Gson().fromJson(new Gson().toJson(state), CardState.class);
        assertArrayEquals(state.tally(), loaded.tally());
        assertTrue(loaded.open);
        loaded.clear();
        assertTrue(loaded.stacks.isEmpty());
        assertFalse(loaded.open);
    }

    @Test
    void effectsStackAndAreNeutralByDefault() {
        assertEquals(1.0, CardEffects.factor(CardEffect.TOWER_DAMAGE));
        assertEquals(0, CardEffects.flat(CardEffect.TOWER_FIRE));
        BalanceConfig config = BalanceConfig.get();
        for (UpgradeCard card : UpgradeCard.values()) {
            assertFalse(card.bonusText(config).isBlank());
            assertFalse(card.malusText(config).isBlank());
        }
        CardEffects.apply(Map.of("flame_towers", 2, "rapid_fire", 1, "unbekannt", 1), config);
        assertEquals(6, CardEffects.flat(CardEffect.TOWER_FIRE));
        assertEquals(1.3, CardEffects.factor(CardEffect.CREEPER_SPEED), 1e-9);
        assertEquals(0.85, CardEffects.factor(CardEffect.TOWER_COOLDOWN), 1e-9);
    }
}
