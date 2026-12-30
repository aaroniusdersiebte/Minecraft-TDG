package com.chaosstream.viewer;

import com.chaosstream.GameContext;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Rückmeldung je Zuschauer-Command (MZ1).
 *
 * Schreibt {@code command-results.json} (Mod -> Visualizer): pro Command-ID ein Ergebnis
 * mit Status ({@code ok} / {@code failed} / {@code queued}), Fehlergrund-Code und
 * fertiger Chat-Nachricht. Der Visualizer antwortet damit im Chat und erstattet bei
 * {@code failed} die Punkte. {@code queued} ist ein Zwischenstand (z. B. Warteschlange),
 * danach folgt noch ein {@code ok}/{@code failed} für dieselbe ID.
 *
 * Commands ohne {@code command_id} (Streamerbot, Test-Skripte) werden ignoriert.
 * Thread-sicher: wird vom FileWatcher-Thread und vom Server-Thread aufgerufen.
 */
public class CommandResultManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Datei im Server-Verzeichnis (neben pending-levelups.json) */
    private static final String RESULTS_FILE = "command-results.json";
    /** Maximal gehaltene Ergebnisse (älteste fallen raus) */
    private static final int MAX_RESULTS = 100;
    /** Ergebnisse älter als 10 Minuten werden verworfen */
    private static final long MAX_AGE_MS = 10 * 60 * 1000L;

    public static final String STATUS_OK = "ok";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_QUEUED = "queued";


    private final Deque<JsonObject> results = new ArrayDeque<>();

    private CommandResultManager() {
    }

    public static CommandResultManager getInstance() {
        return GameContext.get(CommandResultManager.class, CommandResultManager::new);
    }

    /**
     * Command erfolgreich ausgeführt.
     * @param commandId ID aus der Command-Datei (null = keine Rückmeldung)
     * @param command Command-Name, z. B. "levelup_choice"
     * @param viewerName Zuschauer
     * @param message Chat-Text ohne "@User"-Präfix
     */
    public void success(String commandId, String command, String viewerName, String message) {
        report(commandId, command, viewerName, STATUS_OK, null, message);
    }

    /**
     * Command fehlgeschlagen – Visualizer erstattet Punkte.
     * @param reason maschinenlesbarer Grund, z. B. "no_pending_levelup"
     * @param message Chat-Text ohne "@User"-Präfix
     */
    public void fail(String commandId, String command, String viewerName, String reason, String message) {
        report(commandId, command, viewerName, STATUS_FAILED, reason, message);
    }

    /**
     * Zwischenstand (Command angenommen, aber noch nicht ausgeführt, z. B. Warteschlange).
     * Für dieselbe ID muss später success/fail folgen.
     */
    public void queued(String commandId, String command, String viewerName, String message) {
        report(commandId, command, viewerName, STATUS_QUEUED, null, message);
    }

    private synchronized void report(String commandId, String command, String viewerName,
                                     String status, String reason, String message) {
        if (commandId == null || commandId.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();

        JsonObject entry = new JsonObject();
        entry.addProperty("command_id", commandId);
        entry.addProperty("command", command);
        if (viewerName != null) {
            entry.addProperty("viewer_name", viewerName);
        }
        entry.addProperty("status", status);
        entry.addProperty("success", STATUS_OK.equals(status));
        if (reason != null) {
            entry.addProperty("reason", reason);
        }
        if (message != null) {
            entry.addProperty("message", message);
        }
        entry.addProperty("timestamp", now);

        results.addLast(entry);
        Iterator<JsonObject> it = results.iterator();
        while (it.hasNext()) {
            JsonObject e = it.next();
            if (now - e.get("timestamp").getAsLong() > MAX_AGE_MS) {
                it.remove();
            }
        }
        while (results.size() > MAX_RESULTS) {
            results.removeFirst();
        }

        LOGGER.debug("Command-Ergebnis {} [{}] {} -> {} ({})", commandId, command, viewerName, status, reason);
        writeFile();
    }

    /** Atomar schreiben (DataFiles, Exchange-Root), damit der Visualizer nie halbe Dateien liest. */
    private void writeFile() {
        JsonObject root = new JsonObject();
        JsonArray array = new JsonArray();
        for (JsonObject e : results) {
            array.add(e);
        }
        root.add("results", array);
        root.addProperty("updated_at", System.currentTimeMillis());

        // MP2: Schreiben im IO-Thread (Snapshot = fertiger JSON-String)
        DataFiles.writeAsync(DataFiles.exchange(RESULTS_FILE), GSON.toJson(root));
    }
}
