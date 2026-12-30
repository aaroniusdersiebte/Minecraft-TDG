package com.chaosstream.npc.stats;

import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.util.DataFiles;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MP4: Level-Up-Warteschlange (MB1) – mehrere Level-Ups überschreiben sich nicht,
 * die Wahl wirkt aufs vorderste, das nächste rückt nach.
 */
class LevelUpQueueTest {

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        com.chaosstream.TestBootstrap.init();
    }


    private XPManager xp;
    private WorkerNPC worker;


    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        DataFiles.setAsyncEnabled(false);
        Constructor<XPManager> c = XPManager.class.getDeclaredConstructor();
        c.setAccessible(true);
        xp = c.newInstance();
        clearQueues();

        worker = new WorkerNPC("Queue_" + UUID.randomUUID().toString().substring(0, 6), NPCClass.values()[0]);
        Field workers = NPCManager.class.getDeclaredField("workers");
        workers.setAccessible(true);
        ((Map<UUID, WorkerNPC>) workers.get(NPCManager.getInstance())).put(worker.getUuid(), worker);
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void tearDown() throws Exception {
        Field workers = NPCManager.class.getDeclaredField("workers");
        workers.setAccessible(true);
        ((Map<UUID, WorkerNPC>) workers.get(NPCManager.getInstance())).remove(worker.getUuid());
        clearQueues();
        DataFiles.setAsyncEnabled(true);
    }

    private void clearQueues() throws Exception {
        Field f = XPManager.class.getDeclaredField("pendingLevelUps");
        f.setAccessible(true);
        ((Map<?, ?>) f.get(xp)).clear();
    }

    private void triggerLevelUp() throws Exception {
        Method m = XPManager.class.getDeclaredMethod("triggerLevelUp", WorkerNPC.class);
        m.setAccessible(true);
        m.invoke(xp, worker);
    }

    @Test
    void secondLevelUpQueuesBehindFirst() throws Exception {
        triggerLevelUp();
        PendingLevelUp first = xp.getPendingLevelUpForViewer(worker.getViewerName());
        triggerLevelUp();

        assertSame(first, xp.getPendingLevelUpForViewer(worker.getViewerName()),
            "offenes Level-Up darf nicht überschrieben werden");
        assertEquals(2, xp.getQueuedCountForViewer(worker.getViewerName()));
        assertEquals(1, xp.getPendingLevelUps().size(), "nur das vorderste ist aktiv/exportiert");
        assertEquals(3, worker.getLevel());
    }

    @Test
    void choiceAppliesToFrontAndNextMovesUp() throws Exception {
        triggerLevelUp();
        triggerLevelUp();
        PendingLevelUp first = xp.getPendingLevelUpForViewer(worker.getViewerName());
        LevelUpOption chosen = first.getOption(2);
        int before = worker.getStats().getStat(chosen.getStat());

        XPManager.ChoiceResult result = xp.processLevelUpChoiceDetailed(worker.getViewerName(), 2);

        assertTrue(result.success(), result.message());
        assertEquals(before + chosen.getValue(), worker.getStats().getStat(chosen.getStat()));
        PendingLevelUp next = xp.getPendingLevelUpForViewer(worker.getViewerName());
        assertNotNull(next);
        assertEquals(first.getNewLevel() + 1, next.getNewLevel());
        assertFalse(next.isExpired(), "nachrückendes Level-Up bekommt frischen Timeout");
        assertTrue(result.message().contains("Noch 1 offen"));

        assertTrue(xp.processLevelUpChoiceDetailed(worker.getViewerName(), 1).success());
        assertNull(xp.getPendingLevelUpForViewer(worker.getViewerName()));
    }

    @Test
    void invalidChoiceKeepsQueue() throws Exception {
        triggerLevelUp();
        XPManager.ChoiceResult result = xp.processLevelUpChoiceDetailed(worker.getViewerName(), 4);

        assertFalse(result.success());
        assertEquals("invalid_choice", result.reason());
        assertEquals(1, xp.getQueuedCountForViewer(worker.getViewerName()));
    }

    @Test
    void choiceWithoutPendingFails() {
        XPManager.ChoiceResult result = xp.processLevelUpChoiceDetailed("niemand", 1);
        assertFalse(result.success());
        assertEquals("no_pending_levelup", result.reason());
    }
}
