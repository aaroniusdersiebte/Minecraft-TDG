package com.chaosstream;

import com.google.gson.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager für Klassen-Wechsel Cooldowns
 */
public class ClassChangeManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ClassChangeManager");
    private static final String DATA_FILE = "class-changes.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long COOLDOWN_DURATION = 10 * 60 * 1000;  // 10 Minuten

    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();

    private ClassChangeManager() {
        loadCooldowns();
    }

    public static ClassChangeManager getInstance() {
        return GameContext.get(ClassChangeManager.class, ClassChangeManager::new);
    }

    /**
     * Check ob Viewer Klasse wechseln kann
     */
    public boolean canChangeClass(String viewerName) {
        if (!cooldowns.containsKey(viewerName)) return true;

        long cooldownEnd = cooldowns.get(viewerName);
        long now = System.currentTimeMillis();
        return now >= cooldownEnd;
    }

    /**
     * Wende Cooldown an nach Klassen-Wechsel
     */
    public void applyClassChange(String viewerName) {
        cooldowns.put(viewerName, System.currentTimeMillis() + COOLDOWN_DURATION);
        saveCooldowns();
        LOGGER.info("Cooldown angewandt für {}: 60 Minuten", viewerName);
    }

    // === Persistenz ===

    public void saveCooldowns() {
        try {
            JsonObject root = new JsonObject();
            JsonObject cooldownsObj = new JsonObject();

            for (Map.Entry<String, Long> entry : cooldowns.entrySet()) {
                cooldownsObj.addProperty(entry.getKey(), entry.getValue());
            }

            root.add("cooldowns", cooldownsObj);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Cooldowns", e);
        }
    }

    private void loadCooldowns() {
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) {
            LOGGER.info("Keine class-changes.json gefunden");
            return;
        }

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonObject cooldownsObj = root.getAsJsonObject("cooldowns");

            for (Map.Entry<String, JsonElement> entry : cooldownsObj.entrySet()) {
                cooldowns.put(entry.getKey(), entry.getValue().getAsLong());
            }

            LOGGER.info("Cooldowns geladen: {}", cooldowns.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Cooldowns", e);
        }
    }
}
