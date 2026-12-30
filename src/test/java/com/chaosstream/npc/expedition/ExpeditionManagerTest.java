package com.chaosstream.npc.expedition;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public class ExpeditionManagerTest {

    private final ExpeditionManager manager = ExpeditionManager.getInstance();

    @BeforeEach
    public void resetPool() {
        manager.resetVolunteerPool();
    }

    @Test
    public void testAddVolunteerSucceedsForActiveWorker() {
        UUID workerUuid = UUID.randomUUID();

        boolean added = manager.addVolunteer("Alice", workerUuid, true);

        assertTrue(added);
        assertEquals(1, manager.getVolunteers().size());
        assertTrue(manager.isVolunteer(workerUuid));
    }

    @Test
    public void testAddVolunteerRejectsInactiveWorker() {
        boolean added = manager.addVolunteer("Bob", UUID.randomUUID(), false);

        assertFalse(added);
        assertTrue(manager.getVolunteers().isEmpty());
    }

    @Test
    public void testAddVolunteerRejectsNullFields() {
        assertFalse(manager.addVolunteer(null, UUID.randomUUID(), true));
        assertFalse(manager.addVolunteer("Carol", null, true));
        assertTrue(manager.getVolunteers().isEmpty());
    }

    @Test
    public void testAddVolunteerRejectsDuplicate() {
        UUID workerUuid = UUID.randomUUID();

        assertTrue(manager.addVolunteer("Carol", workerUuid, true));
        assertFalse(manager.addVolunteer("Carol", workerUuid, true));
        assertEquals(1, manager.getVolunteers().size());
    }

    @Test
    public void testResetVolunteerPoolClearsEntries() {
        manager.addVolunteer("Dave", UUID.randomUUID(), true);
        manager.addVolunteer("Eve", UUID.randomUUID(), true);

        manager.resetVolunteerPool();

        assertTrue(manager.getVolunteers().isEmpty());
    }

    @Test
    public void testScaleSuccessChanceUnchangedAtFullParty() {
        assertEquals(0.65, ExpeditionManager.scaleSuccessChance(0.65, 3), 0.0001);
    }

    @Test
    public void testScaleSuccessChanceIncreasesForSmallerParty() {
        assertEquals(0.75, ExpeditionManager.scaleSuccessChance(0.65, 2), 0.0001);
        assertEquals(0.85, ExpeditionManager.scaleSuccessChance(0.65, 1), 0.0001);
    }

    @Test
    public void testScaleSuccessChanceCapsAt95Percent() {
        assertEquals(0.95, ExpeditionManager.scaleSuccessChance(0.90, 1), 0.0001);
    }

    @Test
    public void testScaleDeathChanceDecreasesForSmallerParty() {
        assertEquals(0.08, ExpeditionManager.scaleDeathChance(0.08, 3), 0.0001);
        assertEquals(0.05, ExpeditionManager.scaleDeathChance(0.08, 2), 0.0001);
        assertEquals(0.02, ExpeditionManager.scaleDeathChance(0.08, 1), 0.0001);
    }

    @Test
    public void testScaleDeathChanceFloorsAt1Percent() {
        assertEquals(0.01, ExpeditionManager.scaleDeathChance(0.03, 1), 0.0001);
    }
}
