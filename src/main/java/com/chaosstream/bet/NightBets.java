package com.chaosstream.bet;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.GameContext;
import com.chaosstream.GameOverManager;
import com.chaosstream.VillageManager;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/**
 * Wetten auf die Nacht (MZ11): die Mod meldet nur Runde und Ergebnis in {@code bet-state.json},
 * Einsätze und Punkte hält der Visualizer ({@code !bet}). Eine Runde ist tagsüber offen,
 * ab Nachtbeginn gesperrt und wird bei der Nacht-Bilanz oder beim Game Over ausgewertet.
 * Nur vom Server-Thread aufrufen.
 */
public final class NightBets {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final String FILE = "bet-state.json";
    private static final int KEPT_RESULTS = 5;
    private static final long NIGHT_START_TICK = 13000;
    private static final long DAY_START_TICK = 23000;

    public static final String OPEN = "open";
    public static final String LOCKED = "locked";
    public static final String IDLE = "idle";
    public static final String HELD = "held";
    public static final String FELL = "fell";
    public static final String VOID = "void";

    /** Ergebnis einer Runde, so wie es der Visualizer liest. */
    public static final class Result {
        long round_id;
        String outcome;
        List<String> mvp_names = new ArrayList<>();

        public long roundId() { return round_id; }
        public String outcome() { return outcome; }
        public List<String> mvpNames() { return mvp_names; }
    }

    private static final class State {
        long round_id;
        String status = IDLE;
        List<Result> results = new ArrayList<>();
    }

    private State state = new State();
    /** Neustart mitten in der Nacht: die Kills davor fehlen, der MVP ist nicht mehr bestimmbar. */
    private boolean mvpUnknown;

    NightBets() {
        load();
        mvpUnknown = LOCKED.equals(state.status);
    }

    public static NightBets getInstance() {
        return GameContext.get(NightBets.class, NightBets::new);
    }

    /** Alle 20 Ticks: Runde öffnen, sperren oder verfallen lassen. */
    public void tick(MinecraftServer server) {
        long timeOfDay = server.getOverworld().getTimeOfDay() % 24000;
        boolean isDay = timeOfDay < NIGHT_START_TICK || timeOfDay > DAY_START_TICK;
        VillageManager vm = ChaosMod.getVillageManager();
        boolean villageReady = vm != null && vm.hasVillageCore() && !vm.isGameOver()
            && !GameOverManager.getInstance().isShowActive();
        update(isDay, villageReady, ChaosSettingsManager.getInstance().isWavesEnabled(), System.currentTimeMillis());
    }

    void update(boolean isDay, boolean villageReady, boolean wavesEnabled, long now) {
        if (!wavesEnabled) {
            resolve(VOID, List.of());
        } else if (LOCKED.equals(state.status) && isDay) {
            // Bei Tagesanbruch wertet die Nacht-Bilanz vorher aus; sonst ging die Nacht verloren (Neustart)
            resolve(VOID, List.of());
        } else if (OPEN.equals(state.status) && !isDay) {
            lock();
        } else if (IDLE.equals(state.status) && isDay && villageReady) {
            open(now);
        }
    }

    private void open(long now) {
        state.round_id = Math.max(now, state.round_id + 1);
        state.status = OPEN;
        mvpUnknown = false;
        save();
        EventTicker.add("bet", "🎲", "Wetten offen: !bet hält/fällt/mvp");
    }

    /** Nachtbeginn: keine neuen Einsätze mehr. */
    public void lock() {
        if (!OPEN.equals(state.status)) return;
        state.status = LOCKED;
        save();
    }

    /**
     * Schließt die offene oder gesperrte Runde ab, sonst passiert nichts.
     * Eine noch offene Runde (kein Einsatzschluss) ist immer ungültig.
     *
     * @param outcome  {@link #HELD}, {@link #FELL} oder {@link #VOID}
     * @param mvpNames NPCs mit den meisten Kills der Nacht (Gleichstand: alle)
     */
    public void resolve(String outcome, List<String> mvpNames) {
        if (IDLE.equals(state.status)) return;
        Result result = new Result();
        result.round_id = state.round_id;
        result.outcome = OPEN.equals(state.status) ? VOID : outcome;
        if (!VOID.equals(result.outcome) && !mvpUnknown) result.mvp_names = new ArrayList<>(mvpNames);
        state.results.add(result);
        while (state.results.size() > KEPT_RESULTS) state.results.remove(0);
        state.status = IDLE;
        save();
        if (!VOID.equals(result.outcome)) {
            EventTicker.add("bet", "🎲", "Wetten ausgewertet: Dorfkern " + (HELD.equals(outcome) ? "hält" : "gefallen"));
        }
    }

    public String getStatus() {
        return state.status;
    }

    public long getRoundId() {
        return state.round_id;
    }

    public List<Result> getResults() {
        return state.results;
    }

    public void save() {
        try (Writer writer = DataFiles.atomicWriter(DataFiles.exchange(FILE))) {
            GSON.toJson(state, writer);
        } catch (IOException e) {
            LOGGER.error("{} konnte nicht geschrieben werden: {}", FILE, e.getMessage());
        }
    }

    private void load() {
        File file = DataFiles.exchange(FILE);
        if (!file.exists()) return;
        try (Reader reader = DataFiles.reader(file)) {
            State loaded = GSON.fromJson(reader, State.class);
            if (loaded != null && loaded.status != null && loaded.results != null) state = loaded;
        } catch (Exception e) {
            LOGGER.error("{} konnte nicht gelesen werden", FILE, e);
        }
    }
}
