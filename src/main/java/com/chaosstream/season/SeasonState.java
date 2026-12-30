package com.chaosstream.season;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Gespeicherter Saison-Stand und Ruhmeshalle ({@code season.json}, MG8).
 * Reine Logik ohne Minecraft-Abhängigkeiten.
 */
public class SeasonState {
    /** So viele Saisons behält die Ruhmeshalle. */
    public static final int HISTORY_LIMIT = 50;

    public boolean enabled = true;
    /** Nummer der laufenden bzw. gerade beendeten Saison. */
    public int number = 1;
    public int nightsCompleted = 0;
    /** null = läuft, sonst {@link #WON} / {@link #LOST}. */
    public String result = null;
    public int difficulty = 0;
    /** Ist im Finale die Boss-Welle gestartet? Ohne sie zählt die Nacht nicht. */
    public boolean finaleBossStarted = false;
    public int played = 0;
    public int wins = 0;
    /** Zuschauer (klein geschrieben) → gewonnene Saisons. */
    public Map<String, Integer> champions = new LinkedHashMap<>();
    /** Ruhmeshalle, neueste zuletzt. */
    public List<Entry> history = new ArrayList<>();

    public static final String WON = "won";
    public static final String LOST = "lost";

    public static class Entry {
        public int number;
        public boolean won;
        public int nights;
        public int difficulty;
        public long endedAt;
        public List<String> defenders = new ArrayList<>();
    }

    public boolean isRunning() {
        return result == null;
    }

    public boolean isFinaleNight(int nightsPerSeason) {
        return isRunning() && nightsCompleted >= nightsPerSeason - 1;
    }

    /**
     * Zählt eine überlebte Nacht.
     *
     * @return true, wenn damit die Saison gewonnen ist
     */
    public boolean completeNight(int nightsPerSeason) {
        if (!isRunning()) return false;
        if (isFinaleNight(nightsPerSeason) && !finaleBossStarted) return false; // Finale wiederholen
        nightsCompleted++;
        return nightsCompleted >= nightsPerSeason;
    }

    /**
     * Schließt die laufende Saison ab und trägt sie in die Ruhmeshalle ein.
     *
     * @param won            Sieg oder Niederlage
     * @param topDefenders   Anzeigezeilen der besten Verteidiger
     * @param participants   Zuschauer, die bei einem Sieg ein Abzeichen bekommen
     * @param maxDifficulty  höchste Schwierigkeitsstufe
     */
    public void finish(boolean won, List<String> topDefenders, List<String> participants, int maxDifficulty, long now) {
        if (!isRunning()) return;
        result = won ? WON : LOST;
        played++;

        Entry entry = new Entry();
        entry.number = number;
        entry.won = won;
        entry.nights = nightsCompleted;
        entry.difficulty = difficulty;
        entry.endedAt = now;
        entry.defenders = new ArrayList<>(topDefenders);
        history.add(entry);
        while (history.size() > HISTORY_LIMIT) history.remove(0);

        if (won) {
            wins++;
            difficulty = Math.min(maxDifficulty, difficulty + 1);
            for (String viewer : participants) {
                champions.merge(viewer.toLowerCase(Locale.ROOT), 1, Integer::sum);
            }
        }
    }

    public void startNext() {
        if (!isRunning()) number++;
        result = null;
        nightsCompleted = 0;
        finaleBossStarted = false;
    }

    public int winsOf(String viewer) {
        return champions.getOrDefault(viewer.toLowerCase(Locale.ROOT), 0);
    }
}
