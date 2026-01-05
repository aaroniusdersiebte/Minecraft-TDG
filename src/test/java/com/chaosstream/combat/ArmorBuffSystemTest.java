package com.chaosstream.combat;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Collections;
import java.util.UUID;

import static org.mockito.Mockito.*;

public class ArmorBuffSystemTest {

    @Test
    public void testDeactivateArmorBuffsWithNullEntity() {
        MinecraftServer server = mock(MinecraftServer.class);
        NPCManager npcManager = mock(NPCManager.class);
        WorkerNPC worker = mock(WorkerNPC.class);
        UUID entityUUID = UUID.randomUUID();

        when(worker.hasArmorBuff()).thenReturn(true);
        when(worker.getEntityUUID()).thenReturn(entityUUID);
        when(npcManager.getAllWorkers()).thenReturn(Collections.singletonList(worker));
        when(npcManager.getEntity(entityUUID)).thenReturn(null);

        try (MockedStatic<NPCManager> mockedNPCManager = mockStatic(NPCManager.class)) {
            mockedNPCManager.when(NPCManager::getInstance).thenReturn(npcManager);
            
            // This should not crash even if getEntity returns null
            ArmorBuffSystem.deactivateArmorBuffs(server);
            
            verify(worker).setArmorBuff(false);
        }
    }
}
