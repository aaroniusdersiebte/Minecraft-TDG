package com.chaosstream.util;

import com.chaosstream.ChaosSettingsManager;

/**
 * Globale Lautstärke für alle Mod-Sounds (MO4).
 * Jeder playSound-Aufruf der Mod reicht seine Volume durch {@link #v(float)}.
 *
 * Hinweis: Minecraft macht Volume &gt; 1.0 nicht lauter, sondern nur weiter hörbar.
 * Unter 100 % wird die Volume deshalb erst auf 1.0 begrenzt und dann skaliert –
 * sonst würde z.B. ein Raid-Horn mit 2.0 bei 50 % genauso laut bleiben.
 * Dadurch sinkt die Hörweite solcher Sounds auf 16 Blöcke.
 */
public final class SoundMix {
    private SoundMix() {}

    /**
     * @param volume ursprüngliche Volume des Aufrufs
     * @return Volume nach globalem Lautstärke-Faktor aus chaos-settings.json
     */
    public static float v(float volume) {
        float factor = ChaosSettingsManager.getInstance().getSoundVolume();
        if (factor >= 0.999f) return volume;
        return Math.min(volume, 1.0f) * factor;
    }

    /** Ob der Portal-Ambient-Sound an den Spawn-Markern laufen darf. */
    public static boolean ambientPortalEnabled() {
        return ChaosSettingsManager.getInstance().isAmbientPortalSound()
            && ChaosSettingsManager.getInstance().getSoundVolume() > 0f;
    }
}
