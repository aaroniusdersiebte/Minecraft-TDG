package com.chaosstream.quest;

/** MG12: Arten von Tagesaufträgen. Zahlen stehen unter {@code quests.<id>} in chaos-balance.json. */
public enum QuestType {
    /** Eine beschädigte Mauerseite auf 100 % bringen. */
    WALL_SIDE("wall_side"),
    /** Bis zum nächsten Morgen stirbt kein NPC. */
    NO_NPC_DEATH("no_npc_death"),
    /** Bis zum nächsten Morgen verliert der Dorfkern keine HP. */
    CORE_UNTOUCHED("core_untouched"),
    /** N Monster besiegen. */
    KILLS("kills"),
    /** Lagerbestand eines Rohstoffs erreichen. */
    STOCK("stock");

    private final String id;

    QuestType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** @return true, wenn der Auftrag erst am nächsten Morgen als geschafft zählt */
    public boolean succeedsAtDawn() {
        return this == NO_NPC_DEATH || this == CORE_UNTOUCHED;
    }
}
