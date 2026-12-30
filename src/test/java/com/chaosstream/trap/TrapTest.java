package com.chaosstream.trap;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrapTest {

    @Test
    void parsesChatDirections() {
        assertEquals(TrapSector.NORTH, TrapSector.parse(" Nord "));
        assertEquals(TrapSector.SOUTH, TrapSector.parse("Süden"));
        assertEquals(TrapSector.SOUTHWEST, TrapSector.parse("SW"));
        assertNull(TrapSector.parse("oben"));
        assertNull(TrapSector.parse(null));
        assertEquals(TrapSector.NORTHWEST, TrapSector.ofAngle(-Math.PI / 4));
    }

    @Test
    void planStaysInsideItsSectorAndOutsideTheRadius() {
        for (TrapSector sector : TrapSector.values()) {
            List<TrapPlan.Unit> units = TrapPlan.units(sector, 18);
            assertTrue(units.size() >= 16, sector + ": " + units.size());
            for (TrapPlan.Unit unit : units) {
                assertEquals(sector, TrapSector.ofAngle(Math.atan2(unit.dx(), -unit.dz())), unit.toString());
                assertTrue(Math.hypot(unit.dx(), unit.dz()) >= 17, unit.toString());
            }
            assertEquals(units.size(), units.stream().map(u -> u.dx() + "/" + u.dz()).distinct().count());
        }
    }

    @Test
    void lastVoteCountsAndTieKeepsCurrentSector() {
        TrapVotes votes = new TrapVotes();
        assertNull(votes.leader(null));
        votes.vote("Bob", TrapSector.EAST);
        votes.vote("bob", TrapSector.WEST);
        assertEquals(0, votes.count(TrapSector.EAST));
        assertEquals(TrapSector.WEST, votes.leader(null));
        votes.vote("Anna", TrapSector.NORTH);
        assertEquals(TrapSector.WEST, votes.leader(TrapSector.WEST));
        votes.clear();
        assertEquals(TrapSector.SOUTH, votes.leader(TrapSector.SOUTH));
    }
}
