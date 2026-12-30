package com.chaosstream.trap;

/** MG11: Fallen-Arten. {@code key} ist der Abschnitt unter {@code traps} in chaos-balance.json. */
public enum TrapType {
    SPIKES("spikes", "Stacheln"),
    BARRICADE("barricade", "Barrikade"),
    TAR("tar", "Teerfeld");

    private final String key;
    private final String title;

    TrapType(String key, String title) {
        this.key = key;
        this.title = title;
    }

    public String key() {
        return key;
    }

    public String title() {
        return title;
    }
}
