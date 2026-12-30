package com.chaosstream.npc;

import com.chaosstream.npc.stats.NPCStat;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Export viewer-npcs.json: ein Eintrag pro Zuschauer-NPC für die Chat-Befehle !stats / !mynpc
 * im Visualizer. Geschrieben wird nur bei Änderungen.
 */
public final class ViewerNpcExporter {
    private static final Logger LOGGER = LoggerFactory.getLogger("ViewerNpcExporter");
    private static final Path FILE = Path.of("viewer-npcs.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static String lastContent;

    private ViewerNpcExporter() {
    }

    /**
     * Schreibt den aktuellen Stand aller NPCs. Nur vom Server-Thread aufrufen.
     *
     * @param npcManager Quelle der Worker-Daten
     */
    public static void export(NPCManager npcManager) {
        JsonArray npcs = new JsonArray();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            // Nur der aktuelle NPC des Zuschauers (ältere Einträge überspringen)
            if (npcManager.getWorkerByViewerName(worker.getViewerName()) == worker) {
                npcs.add(toJson(worker));
            }
        }
        JsonObject root = new JsonObject();
        root.add("npcs", npcs);

        String content = GSON.toJson(root);
        if (content.equals(lastContent)) {
            return;
        }

        // MP2: atomar im IO-Thread schreiben, damit der Visualizer nie eine halbe Datei liest
        com.chaosstream.util.DataFiles.writeAsync(FILE.toFile(), content);
        lastContent = content;
    }

    /** MG10: {@code spec_options} = Namen für !spec 1/2, solange der NPC ab Level 10 noch wählen kann. */
    public static void addSpecOptions(JsonObject json, WorkerNPC worker) {
        if (worker == null || worker.getLevel() < NPCClass.SPEC_LEVEL || worker.getNpcClass().isSpecialization()) return;
        com.google.gson.JsonArray options = new com.google.gson.JsonArray();
        worker.getNpcClass().specializations().forEach(c -> options.add(c.getDisplayName()));
        json.add("spec_options", options);
    }

    private static JsonObject toJson(WorkerNPC worker) {
        JsonObject json = new JsonObject();
        json.addProperty("viewer_name", worker.getViewerName());
        json.addProperty("class", worker.getNpcClass().getDisplayName());
        json.addProperty("level", worker.getLevel());
        addSpecOptions(json, worker);
        json.addProperty("xp", worker.getXP());
        json.addProperty("xp_next", worker.getXPForNextLevel());
        json.addProperty("kills", worker.getKills());
        json.addProperty("status", status(worker));
        json.addProperty("days_survived", worker.getDaysSurvived());
        json.addProperty("streams", ViewerLoyalty.getStreams(worker.getViewerName()));
        json.addProperty("veteran_stars", ViewerLoyalty.getStars(worker.getViewerName()));
        json.addProperty("season_wins", com.chaosstream.season.SeasonManager.getInstance().winsOf(worker.getViewerName()));

        NPCStat top = null;
        int topValue = 0;
        for (NPCStat stat : NPCStat.values()) {
            int value = worker.getStats().getStat(stat);
            if (value > topValue) {
                top = stat;
                topValue = value;
            }
        }
        if (top != null) {
            json.addProperty("top_stat", top.getShortCode());
            json.addProperty("top_stat_value", topValue);
        }
        return json;
    }

    private static String status(WorkerNPC worker) {
        WorkerNPC.WorkerState state = worker.getState();
        if (state == WorkerNPC.WorkerState.DEAD || state == WorkerNPC.WorkerState.PENDING_REVIVAL) {
            return "dead";
        }
        if (worker.isOnExpedition()) {
            return "expedition";
        }
        return state == WorkerNPC.WorkerState.INACTIVE ? "inactive" : "alive";
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        lastContent = null;
    }
}
