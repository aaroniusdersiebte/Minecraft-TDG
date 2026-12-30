package com.chaosstream.recap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * MO8: Gespeicherter Stand des laufenden Streams ({@code stream-recap.json}).
 * Reine Logik ohne Minecraft-Abhängigkeiten.
 */
public class RecapState {
    /** Nach dieser Pause beginnt ein neuer Stream. */
    public static final long NEW_STREAM_GAP_MS = 6L * 60 * 60 * 1000;
    /** Obergrenze je Liste (älteste fallen raus). */
    public static final int LIST_LIMIT = 500;

    public long startedAt;
    public long lastActivity;
    public List<Night> nights = new ArrayList<>();
    public List<Fallen> fallen = new ArrayList<>();
    public int revives;
    public List<Season> seasonResults = new ArrayList<>();

    public static class Night {
        public int night;
        public boolean survived;
        public int kills;
        public int deaths;
        public int revives;
        public String mvpName;
        public String mvpClass;
        public int mvpKills;
        public int chaosStart;
        public int chaosEnd;
        public int coreHp;
        public int coreMax;

        /** Aus dem JSON der Nacht-Bilanz (MO3); mvp_name/mvp_class dürfen null sein. */
        public static Night fromSummary(JsonObject json, boolean survived) {
            Night n = new Night();
            n.survived = survived;
            n.night = number(json, "night");
            n.kills = number(json, "kills");
            n.deaths = number(json, "npc_deaths");
            n.revives = number(json, "revives");
            n.mvpName = text(json, "mvp_name");
            n.mvpClass = text(json, "mvp_class");
            n.mvpKills = number(json, "mvp_kills");
            n.chaosStart = number(json, "chaos_start");
            n.chaosEnd = number(json, "chaos_end");
            n.coreHp = number(json, "core_hp");
            n.coreMax = number(json, "core_max");
            return n;
        }

        private static int number(JsonObject json, String key) {
            JsonElement e = json.get(key);
            return e != null && !e.isJsonNull() ? e.getAsInt() : 0;
        }

        private static String text(JsonObject json, String key) {
            JsonElement e = json.get(key);
            return e != null && !e.isJsonNull() ? e.getAsString() : null;
        }
    }

    public static class Fallen {
        public String name;
        public boolean expedition;
        /** Nicht wiederbelebt: permanent tot. */
        public boolean permanent;
    }

    public static class Season {
        public int number;
        public boolean won;
        public int nights;
        public List<String> defenders = new ArrayList<>();
    }

    /** @return true, wenn die letzte Aktivität zu einem früheren Stream gehört */
    public boolean isStale(long now) {
        return lastActivity > 0 && now - lastActivity > NEW_STREAM_GAP_MS;
    }

    /** Vor jeder Änderung aufrufen: beginnt nach langer Pause einen neuen Stream. */
    public void touch(long now) {
        if (isStale(now)) clear();
        if (startedAt == 0) startedAt = now;
        lastActivity = now;
    }

    public void clear() {
        startedAt = 0;
        lastActivity = 0;
        nights.clear();
        fallen.clear();
        revives = 0;
        seasonResults.clear();
    }

    /** @return true, wenn es nichts zu berichten gibt */
    public boolean isEmpty() {
        return nights.isEmpty() && fallen.isEmpty() && revives == 0 && seasonResults.isEmpty();
    }

    public void addNight(Night night) {
        add(nights, night);
    }

    public void recordDeath(String name, boolean expedition) {
        Fallen f = new Fallen();
        f.name = name;
        f.expedition = expedition;
        add(fallen, f);
    }

    /**
     * Markiert den jüngsten offenen Tod des Namens als endgültig. Fehlt er (Tod in einem früheren
     * Stream), entsteht ein neuer Eintrag.
     */
    public void markPermanent(String name) {
        for (int i = fallen.size() - 1; i >= 0; i--) {
            Fallen f = fallen.get(i);
            if (!f.permanent && f.name != null && f.name.equalsIgnoreCase(name)) {
                f.permanent = true;
                return;
            }
        }
        recordDeath(name, false);
        fallen.get(fallen.size() - 1).permanent = true;
    }

    public void addSeason(int number, boolean won, int nightsCompleted, List<String> defenders) {
        Season s = new Season();
        s.number = number;
        s.won = won;
        s.nights = nightsCompleted;
        s.defenders = new ArrayList<>(defenders);
        add(seasonResults, s);
    }

    /** Fehlende Listen nach dem Laden (alte/kaputte Datei) ersetzen. */
    public void normalize() {
        if (nights == null) nights = new ArrayList<>();
        if (fallen == null) fallen = new ArrayList<>();
        if (seasonResults == null) seasonResults = new ArrayList<>();
    }

    private static <T> void add(List<T> list, T entry) {
        list.add(entry);
        while (list.size() > LIST_LIMIT) list.remove(0);
    }
}
