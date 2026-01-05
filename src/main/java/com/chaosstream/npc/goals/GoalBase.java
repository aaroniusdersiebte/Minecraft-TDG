package com.chaosstream.npc.goals;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Basis-Klasse für alle NPC-Goals
 * Enthält shared Utilities und Helper-Methoden
 */
public class GoalBase {
    protected static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-goals");

    /**
     * Death-Detection Helper: Prüft ob Worker tot ist und markiert als DEAD
     * @param worker Der Worker der geprüft werden soll
     * @return true wenn tot (Goal sollte stoppen), false wenn lebt
     */
    public static boolean checkAndHandleDeath(CustomWorkerEntity worker) {
        if (!worker.isAlive() || worker.isRemoved()) {
            // Finde Worker-NPC
            NPCManager npcManager = NPCManager.getInstance();
            WorkerNPC npc = npcManager.getWorkerByEntityUUID(worker.getUuid());
            if (npc != null) {
                npcManager.markWorkerDead(npc.getUuid());
            }
            return true;  // ⚠️ Worker ist tot → Goal stoppen
        }
        return false;  // ✅ Worker lebt → Goal weiterlaufen
    }
}
