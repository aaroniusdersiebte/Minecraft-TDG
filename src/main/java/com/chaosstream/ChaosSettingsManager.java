package com.chaosstream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;

public class ChaosSettingsManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosSettingsManager");
    private static final String SETTINGS_FILE = "chaos-settings.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static ChaosSettingsManager instance;

    private boolean wavesEnabled = true;
    private boolean speedModeEnabled = false;
    private double speedBaseline = 5.0;
    private boolean autoDropEnabled = false;
    // Pause (MS8): friert Wellen, Chaos-Check, Auto-Drop und Speed-Effekte ein
    private boolean paused = false;
    // Gesamt-Cap an Viewer-NPCs (MZ6), weitere !spawn landen in der Warteschlange
    private int maxActiveNpcs = 40;

    private ChaosSettingsManager() {
        load();
    }

    public static ChaosSettingsManager getInstance() {
        if (instance == null) {
            instance = new ChaosSettingsManager();
        }
        return instance;
    }

    public boolean isWavesEnabled() {
        return wavesEnabled;
    }

    public boolean isSpeedModeEnabled() {
        return speedModeEnabled;
    }

    public void setWavesEnabled(boolean enabled) {
        this.wavesEnabled = enabled;
        save();
        LOGGER.info("Waves: {}", enabled ? "AKTIVIERT" : "DEAKTIVIERT");
    }

    public void setSpeedModeEnabled(boolean enabled) {
        this.speedModeEnabled = enabled;
        save();
        LOGGER.info("Speed-Modus: {}", enabled ? "AKTIVIERT" : "DEAKTIVIERT");
    }

    public boolean isAutoDropEnabled() {
        return autoDropEnabled;
    }

    public void setAutoDropEnabled(boolean enabled) {
        this.autoDropEnabled = enabled;
        save();
        LOGGER.info("Auto-Drop: {}", enabled ? "AKTIVIERT" : "DEAKTIVIERT");
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        save();
        LOGGER.info("Pause: {}", paused ? "AKTIV" : "AUFGEHOBEN");
    }

    public int getMaxActiveNpcs() {
        return maxActiveNpcs;
    }

    public double getSpeedBaseline() {
        return speedBaseline;
    }

    public void setSpeedBaseline(double baseline) {
        this.speedBaseline = Math.max(0.1, baseline);
        save();
        LOGGER.info("Speed-Baseline gesetzt: {}/min", this.speedBaseline);
    }

    public void save() {
        try {
            JsonObject root = new JsonObject();
            root.addProperty("waves_enabled", wavesEnabled);
            root.addProperty("speed_mode_enabled", speedModeEnabled);
            root.addProperty("speed_baseline", speedBaseline);
            root.addProperty("auto_drop_enabled", autoDropEnabled);
            root.addProperty("paused", paused);
            root.addProperty("max_active_npcs", maxActiveNpcs);
            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(SETTINGS_FILE)) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Chaos-Settings", e);
        }
    }

    public void load() {
        File file = new File(SETTINGS_FILE);
        if (!file.exists()) return;
        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root != null && root.has("waves_enabled")) {
                wavesEnabled = root.get("waves_enabled").getAsBoolean();
            }
            if (root != null && root.has("speed_mode_enabled")) {
                speedModeEnabled = root.get("speed_mode_enabled").getAsBoolean();
            }
            if (root != null && root.has("speed_baseline")) {
                speedBaseline = root.get("speed_baseline").getAsDouble();
            }
            if (root != null && root.has("auto_drop_enabled")) {
                autoDropEnabled = root.get("auto_drop_enabled").getAsBoolean();
            }
            if (root != null && root.has("paused")) {
                paused = root.get("paused").getAsBoolean();
            }
            if (root != null && root.has("max_active_npcs")) {
                maxActiveNpcs = Math.max(1, root.get("max_active_npcs").getAsInt());
            }
            LOGGER.info("Chaos-Settings geladen: waves={}, speedMode={}, autoDrop={}", wavesEnabled, speedModeEnabled, autoDropEnabled);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Chaos-Settings", e);
        }
    }
}
