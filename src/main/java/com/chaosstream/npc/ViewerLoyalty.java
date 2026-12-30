package com.chaosstream.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Treue-Belohnung: zählt pro Zuschauer die Streams mit eigenem NPC (viewer-loyalty.json).
 * Bewusst getrennt von npcs.json, damit der Zähler den Permadeath überlebt.
 * Nur vom Server-Thread aufrufen.
 */
public final class ViewerLoyalty {
    private static final Logger LOGGER = LoggerFactory.getLogger("ViewerLoyalty");
    private static final Path FILE = com.chaosstream.util.DataFiles.world("viewer-loyalty.json").toPath();
    private static final Path TMP_FILE = com.chaosstream.util.DataFiles.world("viewer-loyalty.json.tmp").toPath();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // Erst nach dieser Pause zählt ein Beitritt als neuer Stream (Server-Neustarts zählen nicht doppelt)
    private static final long NEW_STREAM_GAP_MS = 6L * 60 * 60 * 1000;
    // Ab so vielen Streams gibt es 1, 2 bzw. 3 Veteranen-Sterne
    private static final int[] STAR_THRESHOLDS = {3, 5, 10};

    private static JsonObject viewers;

    private ViewerLoyalty() {
    }

    /**
     * Vermerkt, dass der Zuschauer im laufenden Stream dabei ist.
     *
     * @param viewerName Name des Zuschauers
     */
    public static void recordAttendance(String viewerName) {
        String key = viewerName.toLowerCase(Locale.ROOT);
        JsonObject entry = load().getAsJsonObject(key);
        if (entry == null) {
            entry = new JsonObject();
            load().add(key, entry);
        }
        long now = System.currentTimeMillis();
        long lastSeen = entry.has("last_seen") ? entry.get("last_seen").getAsLong() : 0L;
        int streams = getStreams(viewerName);
        if (now - lastSeen > NEW_STREAM_GAP_MS) {
            streams++;
        }
        entry.addProperty("streams", streams);
        entry.addProperty("last_seen", now);
        save();
    }

    /**
     * @param viewerName Name des Zuschauers
     * @return Anzahl Streams, in denen der Zuschauer dabei war
     */
    public static int getStreams(String viewerName) {
        JsonObject entry = load().getAsJsonObject(viewerName.toLowerCase(Locale.ROOT));
        return entry != null && entry.has("streams") ? entry.get("streams").getAsInt() : 0;
    }

    /**
     * @param viewerName Name des Zuschauers
     * @return Veteranen-Sterne 0-3
     */
    public static int getStars(String viewerName) {
        int streams = getStreams(viewerName);
        int stars = 0;
        for (int threshold : STAR_THRESHOLDS) {
            if (streams >= threshold) stars++;
        }
        return stars;
    }

    private static JsonObject load() {
        if (viewers != null) return viewers;
        if (Files.exists(FILE)) {
            try {
                viewers = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), JsonObject.class);
            } catch (Exception e) {
                LOGGER.error("viewer-loyalty.json konnte nicht gelesen werden", e);
            }
        }
        if (viewers == null) viewers = new JsonObject();
        return viewers;
    }

    private static void save() {
        try {
            Files.writeString(TMP_FILE, GSON.toJson(viewers), StandardCharsets.UTF_8);
            Files.move(TMP_FILE, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("viewer-loyalty.json konnte nicht geschrieben werden: {}", e.getMessage());
        }
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        viewers = null;
    }
}
