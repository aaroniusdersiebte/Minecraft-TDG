package com.chaosstream.economy;

import com.chaosstream.GameContext;
import com.chaosstream.npc.NPCClass;
import com.google.gson.*;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton Manager für Arbeitsplatz-Verwaltung
 * Jede NPC-Klasse hat genau 1 Arbeitsplatz (geteilt von allen NPCs dieser Klasse)
 */
public class WorkplaceManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("WorkplaceManager");
    private static final String DATA_FILE = "workplaces.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Map<NPCClass, BlockPos> workplaces = new ConcurrentHashMap<>();

    private WorkplaceManager() {
        loadWorkplaces();
    }

    public static WorkplaceManager getInstance() {
        return GameContext.get(WorkplaceManager.class, WorkplaceManager::new);
    }

    public void setWorkplace(NPCClass npcClass, BlockPos pos) {
        workplaces.put(npcClass.baseClass(), pos);
        saveWorkplaces();
        LOGGER.info("Arbeitsplatz gesetzt: {} bei {}", npcClass.getDisplayName(), pos);
    }

    public BlockPos getWorkplace(NPCClass npcClass) {
        return workplaces.get(npcClass.baseClass());
    }

    public boolean hasWorkplace(NPCClass npcClass) {
        return workplaces.containsKey(npcClass.baseClass());
    }

    public void saveWorkplaces() {
        try {
            JsonObject root = new JsonObject();
            JsonObject workplacesObj = new JsonObject();

            for (Map.Entry<NPCClass, BlockPos> entry : workplaces.entrySet()) {
                JsonObject posJson = new JsonObject();
                posJson.addProperty("x", entry.getValue().getX());
                posJson.addProperty("y", entry.getValue().getY());
                posJson.addProperty("z", entry.getValue().getZ());
                workplacesObj.add(entry.getKey().name().toLowerCase(), posJson);
            }

            root.add("workplaces", workplacesObj);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Arbeitsplätze", e);
        }
    }

    private void loadWorkplaces() {
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) {
            LOGGER.info("Keine workplaces.json gefunden");
            return;
        }

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonObject workplacesObj = root.getAsJsonObject("workplaces");

            // Neue Schlüssel (Rollen) haben Vorrang; sonst gilt der erste passende alte Arbeitsplatz
            List<String> keys = new ArrayList<>();
            for (NPCClass role : NPCClass.baseClasses()) keys.add(role.toCommandString());
            keys.addAll(List.of("stone_miner", "iron_miner", "gold_miner", "wood_collector", "farmer",
                "mushroom_collector", "cook", "blacksmith", "builder", "blaster", "alchemist"));
            for (String key : keys) {
                NPCClass role = NPCClass.parseRole(key);
                if (role != null && workplacesObj.has(key)) {
                    JsonObject posJson = workplacesObj.getAsJsonObject(key);
                    workplaces.putIfAbsent(role, new BlockPos(
                        posJson.get("x").getAsInt(),
                        posJson.get("y").getAsInt(),
                        posJson.get("z").getAsInt()
                    ));
                }
            }

            LOGGER.info("Arbeitsplätze geladen: {}", workplaces.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Arbeitsplätze", e);
        }
    }
}
