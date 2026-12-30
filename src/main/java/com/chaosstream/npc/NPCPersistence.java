package com.chaosstream.npc;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.stats.StatContainer;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * MP3: Persistenz der Worker-NPCs ({@code npcs.json}), aus {@link NPCManager} herausgelöst.
 * Reine JSON-Umwandlung ohne Welt-/Entity-Zugriff → testbar.
 */
public final class NPCPersistence {
    private static final Logger LOGGER = LoggerFactory.getLogger("NPCManager");
    static final String DATA_FILE = "npcs.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private NPCPersistence() {
    }

    /**
     * Wandelt Worker in das npcs.json-Format. DEAD-Worker werden ausgelassen, State immer INACTIVE.
     *
     * @param workers alle Worker
     * @return Wurzelobjekt {"npcs": [...]}
     */
    public static JsonObject toJson(Collection<WorkerNPC> workers) {
        JsonObject root = new JsonObject();
        JsonArray npcsArray = new JsonArray();

        for (WorkerNPC worker : workers) {
            // ⚠️ DEAD Workers werden NICHT gespeichert (fresh start beim Server-Neustart)
            if (worker.getState() == WorkerNPC.WorkerState.DEAD) {
                LOGGER.debug("Überspringe DEAD Worker: {}", worker.getViewerName());
                continue;
            }

            JsonObject npcJson = new JsonObject();
            npcJson.addProperty("uuid", worker.getUuid().toString());
            npcJson.addProperty("viewer_name", worker.getViewerName());
            npcJson.addProperty("class", worker.getNpcClass().name());
            npcJson.addProperty("class_version", 2);
            npcJson.addProperty("entity_uuid", worker.getEntityUUID() != null ? worker.getEntityUUID().toString() : null);
            npcJson.addProperty("state", "INACTIVE");  // ⭐ Immer INACTIVE beim Speichern
            npcJson.addProperty("kills", worker.getKills());
            npcJson.addProperty("damage_dealt", worker.getDamageDealt());

            if (worker.getLastPosition() != null) {
                JsonObject posJson = new JsonObject();
                posJson.addProperty("x", worker.getLastPosition().getX());
                posJson.addProperty("y", worker.getLastPosition().getY());
                posJson.addProperty("z", worker.getLastPosition().getZ());
                npcJson.add("last_position", posJson);
            }

            npcJson.addProperty("spawn_time", worker.getSpawnTime());
            npcJson.addProperty("days_survived", worker.getDaysSurvived());

            // XP & Level-System
            npcJson.addProperty("xp", worker.getXP());
            npcJson.addProperty("level", worker.getLevel());
            npcJson.add("stats", worker.getStats().toJson());

            // Follower-System
            npcJson.addProperty("followerOf", worker.getFollowerOf() != null ? worker.getFollowerOf().toString() : null);

            // Expeditions-System
            npcJson.addProperty("on_expedition", worker.isOnExpedition());

            JsonObject inventoryJson = new JsonObject();
            for (Map.Entry<ResourceType, Integer> entry : worker.getFollowerInventory().entrySet()) {
                inventoryJson.addProperty(entry.getKey().name(), entry.getValue());
            }
            npcJson.add("followerInventory", inventoryJson);

            npcsArray.add(npcJson);
        }

        root.add("npcs", npcsArray);
        return root;
    }

    /**
     * Liest Worker aus dem npcs.json-Format (fehlende Felder alter Saves → Defaults).
     *
     * @param root Wurzelobjekt
     * @return geladene Worker (immer INACTIVE)
     */
    public static List<WorkerNPC> fromJson(JsonObject root) {
        List<WorkerNPC> result = new ArrayList<>();
        JsonArray npcsArray = root == null ? null : root.getAsJsonArray("npcs");
        if (npcsArray == null) return result;

        for (int i = 0; i < npcsArray.size(); i++) {
            JsonObject npcJson = npcsArray.get(i).getAsJsonObject();

            UUID uuid = UUID.fromString(npcJson.get("uuid").getAsString());
            String viewerName = npcJson.get("viewer_name").getAsString();
                        UUID entityUUID = npcJson.has("entity_uuid") && !npcJson.get("entity_uuid").isJsonNull()
                ? UUID.fromString(npcJson.get("entity_uuid").getAsString())
                : null;
            int kills = npcJson.get("kills").getAsInt();
            int damageDealt = npcJson.get("damage_dealt").getAsInt();

            BlockPos lastPosition = null;
            if (npcJson.has("last_position")) {
                JsonObject posJson = npcJson.getAsJsonObject("last_position");
                lastPosition = new BlockPos(
                    posJson.get("x").getAsInt(),
                    posJson.get("y").getAsInt(),
                    posJson.get("z").getAsInt()
                );
            }

            long spawnTime = npcJson.get("spawn_time").getAsLong();

            // XP & Level-System laden (mit Defaults für alte Saves)
            int xp = npcJson.has("xp") ? npcJson.get("xp").getAsInt() : 0;
            int level = npcJson.has("level") ? npcJson.get("level").getAsInt() : 1;
            NPCClass npcClass = NPCClass.fromSave(npcJson.get("class").getAsString(),
                npcJson.has("class_version") ? npcJson.get("class_version").getAsInt() : 0, level);
            StatContainer stats = npcJson.has("stats")
                ? StatContainer.fromJson(npcJson.getAsJsonObject("stats"))
                : new StatContainer();

            // Follower-System laden (mit Defaults für alte Saves)
            UUID followerOf = npcJson.has("followerOf") && !npcJson.get("followerOf").isJsonNull()
                ? UUID.fromString(npcJson.get("followerOf").getAsString())
                : null;

            Map<ResourceType, Integer> followerInventory = new EnumMap<>(ResourceType.class);
            if (npcJson.has("followerInventory")) {
                JsonObject invJson = npcJson.getAsJsonObject("followerInventory");
                for (String key : invJson.keySet()) {
                    ResourceType type = ResourceType.fromString(key);
                    if (type != null) {
                        followerInventory.merge(type, invJson.get(key).getAsInt(), Integer::sum);
                    } else {
                        LOGGER.warn("Unbekannter ResourceType in followerInventory: {}", key);
                    }
                }
            }

            // State aus JSON lesen (default: INACTIVE)
            WorkerNPC.WorkerState state = WorkerNPC.WorkerState.INACTIVE;
            if (npcJson.has("state")) {
                try {
                    state = WorkerNPC.WorkerState.valueOf(npcJson.get("state").getAsString());
                } catch (IllegalArgumentException e) {
                    LOGGER.warn("Unbekannter State für Worker {}: {}, nutze INACTIVE",
                        viewerName, npcJson.get("state").getAsString());
                }
            }

            // Expeditions-Flag laden (mit Default für alte Saves) - überlebt Neustart bewusst
            boolean onExpedition = npcJson.has("on_expedition") && npcJson.get("on_expedition").getAsBoolean();

            // Erstelle Worker (immer INACTIVE beim Laden)
            WorkerNPC worker = new WorkerNPC(uuid, viewerName, npcClass, entityUUID,
                kills, damageDealt, lastPosition, spawnTime, WorkerNPC.WorkerState.INACTIVE,
                xp, level, stats, followerOf, followerInventory, onExpedition);

            worker.setDaysSurvived(npcJson.has("days_survived") ? npcJson.get("days_survived").getAsInt() : 0);

            result.add(worker);
        }
        return result;
    }

    /**
     * Speichert die Worker atomar (Serialisierung hier, Schreiben im IO-Thread, MP2).
     *
     * @param workers alle Worker
     * @throws java.io.IOException bei Serialisierungsfehler
     */
    public static void save(Collection<WorkerNPC> workers) throws java.io.IOException {
        JsonObject root = toJson(workers);
        try (Writer writer = DataFiles.atomicWriter(DataFiles.world(DATA_FILE))) {
            GSON.toJson(root, writer);
        }
    }

    /**
     * Lädt alle Worker aus npcs.json (oder .bak).
     *
     * @return Worker; leer wenn keine Datei vorhanden
     * @throws java.io.IOException bei Lesefehler
     */
    public static List<WorkerNPC> load() throws java.io.IOException {
        File file = DataFiles.world(DATA_FILE);
        if (!DataFiles.exists(file)) {
            LOGGER.info("Keine npcs.json gefunden - starte mit leerem NPC-System");
            return new ArrayList<>();
        }
        try (Reader reader = DataFiles.reader(file)) {
            return fromJson(GSON.fromJson(reader, JsonObject.class));
        }
    }
}
