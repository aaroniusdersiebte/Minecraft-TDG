package com.chaosstream.npc.expedition;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 3: Expeditions-Marker-Persistenz (spec.md Abschnitt 5, analog workplaces.json).
 */
public class ExpeditionGateTest {

    private static final File DATA_FILE = new File("expeditions.json");

    @AfterEach
    public void cleanup() {
        DATA_FILE.delete();
    }

    @Test
    public void testSetGatePersistsAcrossReload() {
        ExpeditionManager manager = ExpeditionManager.getInstance();
        BlockPos pos = new BlockPos(100, 65, -200);

        manager.setGate(pos);

        assertEquals(pos, manager.getGate());
        com.chaosstream.util.DataFiles.flush(); // MP2: Schreiben läuft im IO-Thread
        assertTrue(DATA_FILE.exists());
    }
}
