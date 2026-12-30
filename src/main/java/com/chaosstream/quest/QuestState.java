package com.chaosstream.quest;

/**
 * MG12: Stand des Tagesauftrags (Gson, ohne Minecraft-Abhängigkeiten). Ein erledigter oder gescheiterter
 * Auftrag bleibt bis zum nächsten Morgen stehen.
 */
public class QuestState {

    public enum Status { ACTIVE, DONE, FAILED }

    public boolean enabled = true;
    /** null = kein Auftrag */
    public QuestType type;
    public Status status;
    public int target;
    public int progress;
    /** WALL_SIDE: 0=Ost, 1=Süd, 2=West, 3=Nord */
    public int side;
    /** WALL_SIDE: Prüfsumme der Soll-Blöcke, ändert sich mit einem neuen Blueprint */
    public long blueprintHash;
    /** STOCK: Name des ResourceType */
    public String resource;
    public QuestType lastType;

    public void start(QuestType newType, int newTarget) {
        type = newType;
        lastType = newType;
        status = Status.ACTIVE;
        target = newTarget;
        progress = 0;
        side = 0;
        blueprintHash = 0;
        resource = null;
    }

    public void clear() {
        type = null;
        status = null;
        target = 0;
        progress = 0;
        side = 0;
        blueprintHash = 0;
        resource = null;
    }

    public boolean isActive() {
        return type != null && status == Status.ACTIVE;
    }

    public boolean isActive(QuestType expected) {
        return isActive() && type == expected;
    }

    /** Neuer Fortschrittswert. @return true, wenn der Auftrag damit gerade erfüllt wurde */
    public boolean progress(int value) {
        if (!isActive() || type.succeedsAtDawn()) return false;
        progress = value;
        if (value < target) return false;
        status = Status.DONE;
        return true;
    }

    /** @return true, wenn der Auftrag damit gerade gescheitert ist */
    public boolean fail() {
        if (!isActive()) return false;
        status = Status.FAILED;
        return true;
    }

    /**
     * Tagesanbruch: offene Aufträge abschließen.
     *
     * @param villageStands Dorfkern vorhanden und nicht gefallen
     * @return true = gerade geschafft, false = gerade gescheitert, null = nichts offen
     */
    public Boolean resolveAtDawn(boolean villageStands) {
        if (!isActive()) return null;
        boolean success = villageStands && type.succeedsAtDawn();
        status = success ? Status.DONE : Status.FAILED;
        return success;
    }
}
