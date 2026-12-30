package com.chaosstream.overlay;

import com.google.gson.JsonArray;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EventTickerTest {

    @BeforeEach
    void reset() {
        EventTicker.clear();
    }

    @Test
    void keepsOnlyNewestFiveEventsNewestFirst() {
        for (int i = 1; i <= 7; i++) {
            EventTicker.add("viewer", "*", "Event " + i);
        }
        JsonArray events = EventTicker.toJson();
        assertEquals(EventTicker.MAX_EVENTS, events.size());
        assertEquals("Event 7", events.get(0).getAsJsonObject().get("text").getAsString());
        assertEquals("Event 3", events.get(4).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void stripsFormattingCodes() {
        EventTicker.add("death", "x", "§cBob §7ist gefallen");
        assertEquals("Bob ist gefallen", EventTicker.toJson().get(0).getAsJsonObject().get("text").getAsString());
    }

    @Test
    void mapsCommandsAndIgnoresUnknown() {
        EventTicker.onCommand("spawn_tnt", "Alice", 0);
        EventTicker.onCommand("levelup_choice", "Alice", 0);
        EventTicker.onCommand("add_chaos", null, 0);
        JsonArray events = EventTicker.toJson();
        assertEquals(1, events.size());
        assertEquals("Alice hat TNT gespawnt", events.get(0).getAsJsonObject().get("text").getAsString());
    }
}
