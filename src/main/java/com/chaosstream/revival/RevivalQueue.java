package com.chaosstream.revival;

import com.chaosstream.npc.WorkerNPC;
import net.minecraft.util.math.BlockPos;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * FIFO-Queue für verstorbene NPCs
 */
public class RevivalQueue {
    private final Queue<RevivalEntry> queue = new ConcurrentLinkedQueue<>();

    public void add(WorkerNPC npc, long deathTime, BlockPos deathPos) {
        queue.add(new RevivalEntry(npc, deathTime, deathPos));
    }

    public RevivalEntry poll() {
        return queue.poll();
    }

    public int size() {
        return queue.size();
    }

    public Queue<RevivalEntry> getAll() {
        return queue;
    }

    /**
     * Leert die Queue vollständig
     */
    public void clear() {
        queue.clear();
    }

    /**
     * Entfernt einen spezifischen Eintrag aus der Queue (für Instant-Revive)
     * @param entry Der zu entfernende Eintrag
     * @return true wenn erfolgreich entfernt
     */
    public boolean remove(RevivalEntry entry) {
        return queue.remove(entry);
    }

    // ===== GUI Getter-Methoden =====

    /**
     * Alias für size() für GUI-Konsistenz
     */
    public int getQueueSize() {
        return queue.size();
    }

    /**
     * Gibt die nächsten N NPCs in der Queue zurück (für GUI)
     */
    public java.util.List<WorkerNPC> getNextRevivals(int count) {
        java.util.List<WorkerNPC> nextRevivals = new java.util.ArrayList<>();
        int i = 0;
        for (RevivalEntry entry : queue) {
            if (i >= count) break;
            nextRevivals.add(entry.npc);
            i++;
        }
        return nextRevivals;
    }

    public static class RevivalEntry {
        public final WorkerNPC npc;
        public final long deathTime;
        public final BlockPos deathPos;

        public RevivalEntry(WorkerNPC npc, long deathTime, BlockPos deathPos) {
            this.npc = npc;
            this.deathTime = deathTime;
            this.deathPos = deathPos;
        }
    }
}
