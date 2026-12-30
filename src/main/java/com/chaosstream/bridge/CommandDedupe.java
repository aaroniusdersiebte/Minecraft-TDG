package com.chaosstream.bridge;

import com.chaosstream.util.DataFiles;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.Reader;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Merkt sich ausgeführte {@code command_id}s (10 min, über Neustarts hinweg): kommt ein Command
 * per WebSocket und – mangels Ack – noch einmal als Datei, läuft er nur einmal.
 */
public final class CommandDedupe {
    private static final long TTL_MS = 10 * 60 * 1000L;

    private final File file;
    private final Map<String, Long> seen = new LinkedHashMap<>();

    public CommandDedupe(File file) {
        this.file = file;
        if (!DataFiles.exists(file)) return;
        try (Reader reader = DataFiles.reader(file)) {
            JsonParser.parseReader(reader).getAsJsonObject().entrySet()
                .forEach(e -> seen.put(e.getKey(), e.getValue().getAsLong()));
        } catch (Exception e) {
            seen.clear();
        }
    }

    /** @return true beim ersten Auftreten der ID */
    public synchronized boolean markIfNew(String commandId, long nowMs) {
        seen.values().removeIf(at -> nowMs - at > TTL_MS);
        if (seen.putIfAbsent(commandId, nowMs) != null) return false;
        JsonObject json = new JsonObject();
        seen.forEach(json::addProperty);
        DataFiles.writeAsync(file, json.toString());
        return true;
    }
}
