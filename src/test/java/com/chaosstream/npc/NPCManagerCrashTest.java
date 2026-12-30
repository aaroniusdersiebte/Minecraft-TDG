package com.chaosstream.npc;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertNull;

public class NPCManagerCrashTest {

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        com.chaosstream.TestBootstrap.init();
    }


    @Test
    public void testGetEntityWithNullKeyReturnsNull() {
        NPCManager manager = NPCManager.getInstance();
        
        // This should return null safely, but currently throws NPE
        CustomWorkerEntity result = manager.getEntity(null);
        assertNull(result, "Should return null for null input");
    }
}