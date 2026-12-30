package com.chaosstream.safety;

import com.chaosstream.speech.SpeechManager;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MS2/MS3/MS7: Klemmwerte, Cooldowns und Schutz-Einstellungen für Zuschauer-Commands.
 *
 * <p>Liegt als eigene Datei {@code chaos-safety.json} im Server-Root (nicht in chaos-settings.json,
 * weil {@code ChaosSettingsManager.save()} unbekannte Schlüssel überschreiben würde). Fehlt die
 * Datei, wird sie mit Standardwerten angelegt; fehlende Schlüssel behalten ihren Standard.</p>
 */
public final class StreamSafetyConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String FILE_NAME = "chaos-safety.json";

    private static StreamSafetyConfig instance;

    // === MS2 Klemmwerte ===
    public int maxTntCount = 5;
    public int minTntFuseTicks = 40;
    public int maxTntFuseTicks = 120;
    public int minTeleportRadius = 60;
    public int maxTeleportRadius = 300;
    public int maxBuffDurationSeconds = 120;
    public int maxBuffAmplifier = 2;
    public int maxChaosPerCommand = 50;
    /** Globaler Cooldown je Command-Typ in Sekunden (gilt für alle Zuschauer zusammen). */
    public Map<String, Integer> cooldownSeconds = defaultCooldowns();

    // === MZ14 !say ===
    public boolean sayEnabled = true;
    public int sayMaxLength = 60;
    public int sayCooldownSeconds = 30;
    public List<String> sayBlockedWords = SpeechManager.defaultBlockedWords();

    // === MS1 Pause ===
    public int replayIntervalTicks = 40;   // 1 gepufferter Command alle 2 s
    public int maxBufferedCommands = 200;

    // === MS3 Schutzschild ===
    public int shieldTicks = 60;           // 3 s Unverwundbarkeit nach Teleport/TNT
    public float tntMinHealthPercent = 0.30f;

    // === MS6 Visualizer-Watchdog ===
    public int visualizerTimeoutSeconds = 30;

    // === MS7 Backups ===
    public boolean backupsEnabled = true;
    public int backupKeep = 10;

    private StreamSafetyConfig() {
    }

    /** @return geladene Konfiguration (lazy, legt die Datei beim ersten Zugriff an) */
    public static synchronized StreamSafetyConfig get() {
        if (instance == null) {
            instance = load(new File(FILE_NAME));
        }
        return instance;
    }

    /** Liest die Datei neu ein (für /chaos safety reload). */
    public static synchronized StreamSafetyConfig reload() {
        instance = load(new File(FILE_NAME));
        return instance;
    }

    static Map<String, Integer> defaultCooldowns() {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("spawn_tnt", 15);
        map.put("random_teleport", 30);
        map.put("spawn_lightning", 5);
        map.put("change_weather", 30);
        map.put("spawn_creeper", 3);
        return map;
    }

    /**
     * Lädt die Konfiguration; schreibt sie zurück, damit neue Schlüssel in der Datei sichtbar werden.
     */
    static StreamSafetyConfig load(File file) {
        StreamSafetyConfig cfg = new StreamSafetyConfig();
        if (file.exists()) {
            try (Reader reader = DataFiles.reader(file)) {
                JsonObject root = GSON.fromJson(reader, JsonObject.class);
                if (root != null) cfg.apply(root);
            } catch (Exception e) {
                LOGGER.error("chaos-safety.json nicht lesbar – nutze Standardwerte: {}", e.getMessage());
                return cfg;
            }
        }
        try (Writer writer = DataFiles.atomicWriter(file)) {
            GSON.toJson(cfg.toJson(), writer);
        } catch (Exception e) {
            LOGGER.warn("chaos-safety.json konnte nicht geschrieben werden: {}", e.getMessage());
        }
        return cfg;
    }

    void apply(JsonObject root) {
        maxTntCount = intOr(root, "max_tnt_count", maxTntCount, 0, 50);
        minTntFuseTicks = intOr(root, "min_tnt_fuse_ticks", minTntFuseTicks, 1, 400);
        maxTntFuseTicks = intOr(root, "max_tnt_fuse_ticks", maxTntFuseTicks, minTntFuseTicks, 600);
        minTeleportRadius = intOr(root, "min_teleport_radius", minTeleportRadius, 10, 2000);
        maxTeleportRadius = intOr(root, "max_teleport_radius", maxTeleportRadius, minTeleportRadius, 5000);
        maxBuffDurationSeconds = intOr(root, "max_buff_duration_seconds", maxBuffDurationSeconds, 1, 3600);
        maxBuffAmplifier = intOr(root, "max_buff_amplifier", maxBuffAmplifier, 0, 10);
        maxChaosPerCommand = intOr(root, "max_chaos_per_command", maxChaosPerCommand, 1, 10000);
        replayIntervalTicks = intOr(root, "replay_interval_ticks", replayIntervalTicks, 1, 1200);
        maxBufferedCommands = intOr(root, "max_buffered_commands", maxBufferedCommands, 1, 10000);
        shieldTicks = intOr(root, "shield_ticks", shieldTicks, 0, 400);
        if (root.has("tnt_min_health_percent")) {
            tntMinHealthPercent = Math.max(0f, Math.min(1f, root.get("tnt_min_health_percent").getAsFloat()));
        }
        visualizerTimeoutSeconds = intOr(root, "visualizer_timeout_seconds", visualizerTimeoutSeconds, 5, 3600);
        if (root.has("backups_enabled")) backupsEnabled = root.get("backups_enabled").getAsBoolean();
        backupKeep = intOr(root, "backup_keep", backupKeep, 1, 100);
        if (root.has("say_enabled")) sayEnabled = root.get("say_enabled").getAsBoolean();
        sayMaxLength = intOr(root, "say_max_length", sayMaxLength, 10, 120);
        sayCooldownSeconds = intOr(root, "say_cooldown_seconds", sayCooldownSeconds, 0, 3600);
        if (root.has("say_blocked_words") && root.get("say_blocked_words").isJsonArray()) {
            List<String> words = new ArrayList<>();
            root.getAsJsonArray("say_blocked_words").forEach(word -> words.add(word.getAsString()));
            sayBlockedWords = words;
        }
        if (root.has("cooldown_seconds") && root.get("cooldown_seconds").isJsonObject()) {
            Map<String, Integer> map = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("cooldown_seconds").entrySet()) {
                try {
                    map.put(e.getKey().toLowerCase(), Math.max(0, e.getValue().getAsInt()));
                } catch (Exception ignored) {
                    // ungültiger Wert → Eintrag überspringen
                }
            }
            cooldownSeconds = map;
        }
    }

    JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("max_tnt_count", maxTntCount);
        root.addProperty("min_tnt_fuse_ticks", minTntFuseTicks);
        root.addProperty("max_tnt_fuse_ticks", maxTntFuseTicks);
        root.addProperty("min_teleport_radius", minTeleportRadius);
        root.addProperty("max_teleport_radius", maxTeleportRadius);
        root.addProperty("max_buff_duration_seconds", maxBuffDurationSeconds);
        root.addProperty("max_buff_amplifier", maxBuffAmplifier);
        root.addProperty("max_chaos_per_command", maxChaosPerCommand);
        JsonObject cds = new JsonObject();
        cooldownSeconds.forEach(cds::addProperty);
        root.add("cooldown_seconds", cds);
        root.addProperty("replay_interval_ticks", replayIntervalTicks);
        root.addProperty("max_buffered_commands", maxBufferedCommands);
        root.addProperty("shield_ticks", shieldTicks);
        root.addProperty("tnt_min_health_percent", tntMinHealthPercent);
        root.addProperty("visualizer_timeout_seconds", visualizerTimeoutSeconds);
        root.addProperty("backups_enabled", backupsEnabled);
        root.addProperty("backup_keep", backupKeep);
        root.addProperty("say_enabled", sayEnabled);
        root.addProperty("say_max_length", sayMaxLength);
        root.addProperty("say_cooldown_seconds", sayCooldownSeconds);
        JsonArray words = new JsonArray();
        sayBlockedWords.forEach(words::add);
        root.add("say_blocked_words", words);
        return root;
    }

    private static int intOr(JsonObject root, String key, int def, int min, int max) {
        if (!root.has(key)) return def;
        try {
            return Math.max(min, Math.min(max, root.get(key).getAsInt()));
        } catch (Exception e) {
            return def;
        }
    }

    /** Für Tests: frische Instanz mit Standardwerten. */
    static StreamSafetyConfig defaults() {
        return new StreamSafetyConfig();
    }
}
