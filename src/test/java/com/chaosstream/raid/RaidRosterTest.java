package com.chaosstream.raid;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RaidRosterTest {

    @Test
    void onceQueuedAndOncePerNight() {
        RaidRoster roster = new RaidRoster();
        assertEquals(RaidRoster.Join.JOINED, roster.join("Bob", 2));
        assertEquals(RaidRoster.Join.ALREADY_WAITING, roster.join("bob", 2));
        assertEquals(RaidRoster.Join.JOINED, roster.join("Eve", 2));
        assertEquals(RaidRoster.Join.FULL, roster.join("Max", 2));
        roster.started(roster.peek());
        assertEquals("Eve", roster.peek());
        assertEquals(RaidRoster.Join.ALREADY_RAIDED, roster.join("BOB", 2));
        roster.nightOver();
        assertEquals(RaidRoster.Join.JOINED, roster.join("Bob", 2));
    }

    @Test
    void leaderboardSortsByKillsThenFewerRaids() {
        RaidRoster roster = new RaidRoster();
        for (String name : new String[] {"A", "B", "C"}) roster.started(name);
        roster.started("B");
        roster.addKill("B");
        roster.addKill("C");
        assertEquals("C", roster.top(3).get(0).name);
        assertEquals("B", roster.top(3).get(1).name);
        assertEquals(1, roster.top(1).size());

        RaidRoster restored = new RaidRoster();
        restored.restore(roster.scores());
        assertEquals(1, restored.kills("c"));
    }

    @Test
    void namesAreSanitised() {
        assertEquals("Bob", RaidRoster.cleanName("§cBob "));
        assertEquals("Anonym", RaidRoster.cleanName("  "));
        assertEquals(24, RaidRoster.cleanName("x".repeat(60)).length());
    }
}
