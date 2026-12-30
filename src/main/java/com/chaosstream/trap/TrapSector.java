package com.chaosstream.trap;

import java.util.Locale;

/** MG11: 8 Himmelsrichtungen rund um den Kern (0 = Norden/-Z, im Uhrzeigersinn wie beim WaveDirector). */
public enum TrapSector {
    NORTH("Norden", "nord", "n", "north"),
    NORTHEAST("Nordosten", "nordost", "no", "ne"),
    EAST("Osten", "ost", "o", "e", "east"),
    SOUTHEAST("Südosten", "südost", "suedost", "so", "se"),
    SOUTH("Süden", "süd", "sued", "s", "south"),
    SOUTHWEST("Südwesten", "südwest", "suedwest", "sw"),
    WEST("Westen", "west", "w"),
    NORTHWEST("Nordwesten", "nordwest", "nw");

    private final String title;
    private final String[] aliases;

    TrapSector(String title, String... aliases) {
        this.title = title;
        this.aliases = aliases;
    }

    public String title() {
        return title;
    }

    /** @return Kurzwort für Chat und Befehle, z. B. {@code nordost} */
    public String key() {
        return aliases[0];
    }

    /** @return Mittelwinkel in Radiant (0 = Norden) */
    public double angle() {
        return ordinal() * Math.PI / 4;
    }

    /** @return Sektor zum Chat-Wort ("nord", "süden", "NW") oder null */
    public static TrapSector parse(String text) {
        if (text == null) return null;
        String word = text.trim().toLowerCase(Locale.ROOT);
        for (TrapSector sector : values()) {
            if (word.equals(sector.title.toLowerCase(Locale.ROOT))) return sector;
            for (String alias : sector.aliases) {
                if (word.equals(alias)) return sector;
            }
        }
        return null;
    }

    /** @return Sektor, in dem der Kompass-Winkel (0 = Norden) liegt */
    public static TrapSector ofAngle(double angle) {
        return values()[Math.floorMod((int) Math.round(angle / (Math.PI / 4)), 8)];
    }
}
