package com.chaosstream.raid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** MZ9: Warteschlange der Raider und ihr Leaderboard (ohne Minecraft-Abhängigkeiten). */
public final class RaidRoster {
    private static final int MAX_NAME_LENGTH = 24;

    public enum Join { JOINED, ALREADY_WAITING, ALREADY_RAIDED, FULL }

    /** Stand eines Zuschauers über alle Nächte. */
    public static final class Score {
        public String name;
        public int kills;
        public int raids;

        Score(String name) {
            this.name = name;
        }
    }

    private final Map<String, String> waiting = new LinkedHashMap<>();
    private final Set<String> raidedTonight = new HashSet<>();
    private final Map<String, Score> scores = new LinkedHashMap<>();

    /** Entfernt Farbcodes und kürzt, der Name landet im Namensschild. */
    public static String cleanName(String viewer) {
        String name = viewer == null ? "" : viewer.replaceAll("§.?", "").trim();
        if (name.isEmpty()) return "Anonym";
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Meldet einen Zuschauer an; jeder läuft höchstens einmal je Nacht mit. */
    public Join join(String viewer, int maxWaiting) {
        String name = cleanName(viewer);
        String key = key(name);
        if (waiting.containsKey(key)) return Join.ALREADY_WAITING;
        if (raidedTonight.contains(key)) return Join.ALREADY_RAIDED;
        if (waiting.size() >= maxWaiting) return Join.FULL;
        waiting.put(key, name);
        return Join.JOINED;
    }

    /** @return nächster Wartender ohne ihn zu entfernen, sonst null */
    public String peek() {
        return waiting.isEmpty() ? null : waiting.values().iterator().next();
    }

    /** Der Raider ist gespawnt: aus der Warteschlange nehmen und Teilnahme zählen. */
    public void started(String name) {
        String key = key(name);
        waiting.remove(key);
        raidedTonight.add(key);
        score(name).raids++;
    }

    public void addKill(String name) {
        score(name).kills++;
    }

    public int kills(String viewer) {
        Score score = scores.get(key(cleanName(viewer)));
        return score == null ? 0 : score.kills;
    }

    public int waitingCount() {
        return waiting.size();
    }

    /** Nacht vorbei: alle dürfen wieder mitlaufen, Wartende bleiben angemeldet. */
    public void nightOver() {
        raidedTonight.clear();
    }

    /** @return beste Raider: meiste Kills zuerst, bei Gleichstand weniger Raids */
    public List<Score> top(int limit) {
        List<Score> list = new ArrayList<>(scores.values());
        list.sort(Comparator.<Score>comparingInt(s -> -s.kills).thenComparingInt(s -> s.raids));
        return list.subList(0, Math.min(limit, list.size()));
    }

    /** @return alle Stände (für die Speicherung) */
    public List<Score> scores() {
        return new ArrayList<>(scores.values());
    }

    /** Übernimmt gespeicherte Stände. */
    public void restore(List<Score> saved) {
        scores.clear();
        for (Score score : saved) {
            if (score != null && score.name != null) scores.put(key(score.name), score);
        }
    }

    public void clearScores() {
        scores.clear();
    }

    private Score score(String name) {
        return scores.computeIfAbsent(key(name), k -> new Score(name));
    }
}
