package com.chaosstream.cards;

/** MG9: Wirkungen der Upgrade-Karten. */
public enum CardEffect {
    TOWER_FIRE("Türme setzen Gegner %d s in Brand", false),
    TOWER_DAMAGE("Turm-Schaden %+d%%", true),
    TOWER_RANGE("Turm-Reichweite %+d%%", true),
    TOWER_COOLDOWN("Turm-Nachladezeit %+d%%", true),
    CREEPER_SPEED("Creeper-Tempo %+d%%", true),
    MOB_SPEED("Monster-Tempo %+d%%", true),
    MOB_HEALTH("Monster-Leben %+d%%", true),
    WAVE_MOBS("Monster je Welle %+d%%", true),
    RESOURCE_YIELD("Rohstoff-Ertrag %+d%%", true),
    CREEPER_QUOTA("Creeper je Nacht %+d", false),
    CORE_MAX_HP("Kern-HP %+d", false),
    CORE_DAMAGE_TAKEN("Schaden am Kern %+d%%", true),
    CORE_DAWN_HEAL("Kern heilt morgens %d HP", false);

    private final String format;
    private final boolean percent;

    CardEffect(String format, boolean percent) {
        this.format = format;
        this.percent = percent;
    }

    public String describe(double value) {
        return String.format(format, (int) Math.round(percent ? value * 100 : value));
    }
}
