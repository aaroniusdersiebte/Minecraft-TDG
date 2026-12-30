package com.chaosstream.command;

import com.chaosstream.viewer.CommandResultManager;
import com.google.gson.JsonObject;

/**
 * Ein eingegangener Command samt JSON-Daten.
 *
 * @param data      Command-JSON
 * @param commandId Visualizer-ID für command-results.json (MZ1), sonst null
 */
public record CommandCall(JsonObject data, String commandId) {

    /** Liest {@code command_id} aus den Daten. */
    public static CommandCall of(JsonObject data) {
        String id = data.has("command_id") && !data.get("command_id").isJsonNull()
                ? data.get("command_id").getAsString() : null;
        return new CommandCall(data, id);
    }

    /** @return Feld als Text, {@code fallback} wenn es fehlt */
    public String str(String key, String fallback) {
        return data.has(key) ? data.get(key).getAsString() : fallback;
    }

    /** @return Feld als Zahl, {@code fallback} wenn es fehlt */
    public int integer(String key, int fallback) {
        return data.has(key) ? data.get(key).getAsInt() : fallback;
    }

    /** MZ1: Ergebnis-Meldungen an den Visualizer. */
    public CommandResultManager results() {
        return CommandResultManager.getInstance();
    }
}
