package com.chaosstream.viewer;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamEventRewardsTest {
    @Test
    void onlySubGiftAndRaidAreTyped() {
        for (String type : new String[]{"sub", "gift_sub", "raid"}) {
            assertTrue(StreamEventRewards.isTyped(
                    JsonParser.parseString("{\"event_type\":\"" + type + "\"}").getAsJsonObject()));
        }
        assertFalse(StreamEventRewards.isTyped(
                JsonParser.parseString("{\"event_type\":\"DonationModule\"}").getAsJsonObject()));
        assertFalse(StreamEventRewards.isTyped(JsonParser.parseString("{}").getAsJsonObject()));
    }

    @Test
    void allyCountFollowsRaidSizeUpToCap() {
        assertEquals(1, StreamEventRewards.allyCount(0, 20, 0));
        assertEquals(7, StreamEventRewards.allyCount(7, 20, 0));
        assertEquals(20, StreamEventRewards.allyCount(500, 20, 0));
        assertEquals(5, StreamEventRewards.allyCount(500, 20, 15));
        assertEquals(0, StreamEventRewards.allyCount(3, 20, 20));
    }

    @Test
    void buffDurationGrowsWithGiftsUpToCap() {
        assertEquals(60, StreamEventRewards.buffSeconds(1, 60, 15, 600));
        assertEquals(120, StreamEventRewards.buffSeconds(5, 60, 15, 600));
        assertEquals(600, StreamEventRewards.buffSeconds(100, 60, 15, 600));
    }
}
