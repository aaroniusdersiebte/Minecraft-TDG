package com.chaosstream.recap;

import com.chaosstream.GameContext;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;

/**
 * MO8 Stream-Recap: sammelt Nächte, Gefallene und Saisonergebnisse des Streams und schreibt
 * {@code recaps/recap-<Start>.html|.md} im Server-Root. Kein Netzwerk. Nur vom Server-Thread aufrufen.
 * Fehler werden geloggt und nie an die Aufrufer weitergereicht.
 */
public final class RecapManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE = "stream-recap.json";
    private static final String DIR = "recaps";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm");

    private RecapState state = new RecapState();

    private RecapManager() {
        load();
    }

    public static RecapManager getInstance() {
        return GameContext.get(RecapManager.class, RecapManager::new);
    }

    /** Die erzeugten Dateien eines Exports. */
    public record Export(File html, File discord) {}

    /** Beginn des Streams bzw. Lebenszeichen (z.B. Nachtbeginn). */
    public void touch() {
        change(s -> {});
    }

    public void addNight(JsonObject summary, boolean survived) {
        change(s -> s.addNight(RecapState.Night.fromSummary(summary, survived)));
    }

    public void recordDeath(String name, boolean expedition) {
        change(s -> s.recordDeath(name, expedition));
    }

    public void recordRevive() {
        change(s -> s.revives++);
    }

    public void markPermanent(String name) {
        change(s -> s.markPermanent(name));
    }

    public void addSeason(int number, boolean won, int nights, List<String> defenders) {
        change(s -> s.addSeason(number, won, nights, defenders));
    }

    /** Aktuellen Stand exportieren und leeren. */
    public Export startNew() {
        Export export = export();
        state.clear();
        save();
        return export;
    }

    /** @return geschriebene Dateien oder null (nichts zu berichten / Fehler) */
    public Export export() {
        try {
            if (state.isEmpty()) return null;
            String name = DIR + "/recap-"
                + STAMP.format(Instant.ofEpochMilli(state.startedAt).atZone(ZoneId.systemDefault()));
            Export export = new Export(new File(name + ".html"), new File(name + ".md"));
            DataFiles.writeAsync(export.html(), RecapRenderer.html(state));
            DataFiles.writeAsync(export.discord(), RecapRenderer.discord(state));
            return export;
        } catch (Exception e) {
            LOGGER.error("Stream-Recap konnte nicht exportiert werden", e);
            return null;
        }
    }

    public void save() {
        try (Writer writer = DataFiles.atomicWriter(DataFiles.world(FILE))) {
            GSON.toJson(state, writer);
        } catch (Exception e) {
            LOGGER.error("Stream-Recap konnte nicht gespeichert werden: {}", e.getMessage());
        }
    }

    private void change(Consumer<RecapState> action) {
        try {
            long now = System.currentTimeMillis();
            // Alten Stream vor dem Leeren sichern (z.B. nach einem Absturz)
            if (state.isStale(now)) export();
            state.touch(now);
            action.accept(state);
            save();
        } catch (Exception e) {
            LOGGER.error("Stream-Recap: Ereignis verworfen", e);
        }
    }

    private void load() {
        File file = DataFiles.world(FILE);
        if (!DataFiles.exists(file)) return;
        try (Reader reader = DataFiles.reader(file)) {
            RecapState loaded = GSON.fromJson(reader, RecapState.class);
            if (loaded != null) {
                loaded.normalize();
                state = loaded;
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Stream-Recap nicht lesbar, beginne neu: {}", e.getMessage());
        }
    }
}
