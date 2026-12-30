package com.chaosstream;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.config.BalanceRegistry;
import net.minecraft.entity.EntityType;

/**
 * Nacht-Themen (MG6): zufällige Abwechslung pro Nacht.
 * Ein Thema überschreibt die Mob-Auswahl der Wellen und/oder vergibt Affixe.
 */
public enum NightTheme {
    /** Keine Besonderheit - normale Wellen-Zusammensetzung. */
    NONE("Normale Nacht", "§7", "", false, true),

    /** Nur Untote (Zombie-/Skelett-Varianten), keine Creeper. */
    UNDEAD("Untoten-Nacht", "§2", "Die Toten erheben sich aus ihren Gräbern...", false, false),

    /** Nur Spinnen und Höhlenspinnen, keine Creeper. */
    SPIDERS("Spinnen-Nacht", "§8", "Es krabbelt und wimmelt in der Dunkelheit...", false, false),

    /** Normale Mobs, aber jeder Wellen-Mob bekommt ein zufälliges Affix. */
    BLOOD_MOON("Blutmond", "§4", "Der Mond färbt sich rot - jedes Monster ist verflucht!", true, true);

    private final String displayName;
    private final String color;
    private final String flavorText;
    private final boolean affixForAll;
    private final boolean creepersAllowed;

    NightTheme(String displayName, String color, String flavorText, boolean affixForAll, boolean creepersAllowed) {
        this.displayName = displayName;
        this.color = color;
        this.flavorText = flavorText;
        this.affixForAll = affixForAll;
        this.creepersAllowed = creepersAllowed;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getColor() {
        return color;
    }

    public String getFlavorText() {
        return flavorText;
    }

    /** @return true wenn jeder Wellen-Mob ein Affix bekommen soll (Blutmond) */
    public boolean isAffixForAll() {
        return affixForAll;
    }

    /** @return true wenn die kontrollierten Creeper-Spawns der Wellen erlaubt sind */
    public boolean isCreepersAllowed() {
        return creepersAllowed;
    }

    /**
     * Mob-Pool des Themas für eine Welle ("themes" in chaos-balance.json).
     *
     * @param config     Konfiguration (Stand beim Nachtbeginn)
     * @param waveNumber Welle 1-5
     * @return Mob-Typen oder null, wenn das Thema die Standard-Auswahl nicht überschreibt
     */
    public EntityType<?>[] getMobTypes(BalanceConfig config, int waveNumber) {
        switch (this) {
            case UNDEAD:
                String stage = waveNumber <= 2 ? "early" : waveNumber == 3 ? "mid" : "late";
                return BalanceRegistry.mobPool(config, "themes.undead." + stage);
            case SPIDERS:
                return BalanceRegistry.mobPool(config, waveNumber >= 4 ? "themes.spiders.late" : "themes.spiders.pool");
            default:
                return null;
        }
    }
}
