package com.chaosstream.npc;

import com.chaosstream.GameContext;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Warteschlange für !spawn, wenn das Gesamt-Cap an Viewer-NPCs erreicht ist (MZ6).
 * Nur im RAM (gilt für den laufenden Stream), Zugriff ausschließlich vom Server-Thread.
 * Ein Eintrag pro Viewer.
 */
public class WorkerSpawnQueue {

    /** Wartender Spawn-Wunsch */
    public record Entry(String viewerName, String className, String playerName, String commandId) {}


    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public static WorkerSpawnQueue getInstance() {
        return GameContext.get(WorkerSpawnQueue.class, WorkerSpawnQueue::new);
    }

    /**
     * Belegte Slots: nur lebende NPCs. Gefallene geben ihren Slot frei, damit Wartende
     * bei Tagesanbruch nachrücken; eine spätere Wiederbelebung darf das Cap kurz überschreiten.
     */
    public static int countOccupiedSlots(Collection<WorkerNPC> workers) {
        int count = 0;
        for (WorkerNPC worker : workers) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                count++;
            }
        }
        return count;
    }

    /**
     * Stellt einen Viewer an. Erneutes Anstellen ändert nur die Klasse, nicht den Platz.
     *
     * @return Platz in der Schlange (ab 1)
     */
    public int enqueue(String viewerName, String className, String playerName, String commandId) {
        entries.put(viewerName, new Entry(viewerName, className, playerName, commandId));
        int position = 1;
        for (String name : entries.keySet()) {
            if (name.equals(viewerName)) break;
            position++;
        }
        return position;
    }

    /** @return vorderster Eintrag (wird entfernt) oder null */
    public Entry poll() {
        Iterator<Entry> iterator = entries.values().iterator();
        if (!iterator.hasNext()) return null;
        Entry entry = iterator.next();
        iterator.remove();
        return entry;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public void clear() {
        entries.clear();
    }
}
