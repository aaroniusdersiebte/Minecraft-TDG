package com.chaosstream.util;

import com.chaosstream.ChaosSettingsManager;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Partikel-Qualitätsstufe (MO5) aus chaos-settings.json: low | medium | high.
 * <ul>
 *   <li>high: alles wie bisher</li>
 *   <li>medium: Partikelmengen halbiert, Dauer-Effekte seltener</li>
 *   <li>low: Mengen auf 25 %, keine Dauer-Portalpartikel und keine NPC-Dauerfunken</li>
 * </ul>
 * Die Mengen-Skalierung greift über ServerWorldParticleMixin für alle serverseitig
 * gesendeten Partikel (auch Vanilla), damit OBS-Encoding bei viel Chaos nicht einbricht.
 */
public final class ParticleBudget {
    private ParticleBudget() {}

    public enum Quality { LOW, MEDIUM, HIGH }

    public static Quality quality() {
        return switch (ChaosSettingsManager.getInstance().getParticleQuality()) {
            case "low" -> Quality.LOW;
            case "medium" -> Quality.MEDIUM;
            default -> Quality.HIGH;
        };
    }

    /** Faktor für Partikelmengen. */
    public static double factor() {
        return switch (quality()) {
            case LOW -> 0.25;
            case MEDIUM -> 0.5;
            case HIGH -> 1.0;
        };
    }

    /**
     * Skaliert eine Partikelmenge. 0 und 1 bleiben unverändert, größere Mengen bleiben mindestens 2 –
     * sonst würde der Mixin eine skalierte 1 noch einmal über {@link #keep()} ausdünnen.
     * @return neue Menge
     */
    public static int scale(int count) {
        if (count <= 1) return count;
        double f = factor();
        if (f >= 1.0) return count;
        return Math.max(2, (int) Math.round(count * f));
    }

    /**
     * Für Einzelpartikel mit Richtung (count == 0) bzw. Partikel-Schleifen:
     * zufällig auslassen, damit im Schnitt nur {@link #factor()} übrig bleibt.
     * @return true, wenn der Partikel gesendet werden soll
     */
    public static boolean keep() {
        double f = factor();
        return f >= 1.0 || ThreadLocalRandom.current().nextDouble() < f;
    }

    /** Dauer-Effekte (Portalpartikel an Spawn-Markern, NPC-Funken): auf low aus. */
    public static boolean ambientEnabled() {
        return quality() != Quality.LOW;
    }

    /** Intervall-Multiplikator für Dauer-Effekte (medium: halb so oft). */
    public static int ambientIntervalMultiplier() {
        return quality() == Quality.MEDIUM ? 2 : 1;
    }
}
