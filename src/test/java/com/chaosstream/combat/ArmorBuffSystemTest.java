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

    @Test
    public void testResetTransientBuffs() {
        WorkerNPC worker = mock(WorkerNPC.class);
        
        // We need to use doCallRealMethod if we want to test the actual logic
        doCallRealMethod().when(worker).resetTransientBuffs();
        doCallRealMethod().when(worker).setArmorBuff(anyBoolean());
        doCallRealMethod().when(worker).hasArmorBuff();
        doCallRealMethod().when(worker).setFoodBuff(anyBoolean());
        doCallRealMethod().when(worker).hasFoodBuff();
        doCallRealMethod().when(worker).setAlchemistBuff(anyBoolean());
        doCallRealMethod().when(worker).hasAlchemistBuff();

        worker.setArmorBuff(true);
        worker.setFoodBuff(true);
        worker.setAlchemistBuff(true);
        
        worker.resetTransientBuffs();
        
        org.junit.jupiter.api.Assertions.assertFalse(worker.hasArmorBuff());
        org.junit.jupiter.api.Assertions.assertFalse(worker.hasFoodBuff());
        org.junit.jupiter.api.Assertions.assertFalse(worker.hasAlchemistBuff());
    }
}
