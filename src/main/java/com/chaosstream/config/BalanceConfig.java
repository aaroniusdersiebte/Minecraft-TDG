package com.chaosstream.config;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MP8: Balancing-Zahlen aus {@code chaos-balance.json} im Server-Root (Wellen, Klassen, Türme, Kosten, Themen).
 *
 * <p>Die Standardwerte stehen nur in {@code resources/chaos-balance.default.json}. Jede Instanz ist
 * unveränderlich; {@link #load(File)} tauscht sie als Ganzes aus. Wer über längere Zeit konsistente Werte
 * braucht (eine Nacht), hält sich die Referenz von {@link #get()} fest.</p>
 *
 * <p>Ohne Minecraft-Abhängigkeit: Item-/Mob-IDs bleiben Strings (Prüfung in {@code BalanceRegistry}).</p>
 */
public final class BalanceConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String FILE_NAME = "chaos-balance.json";

    private static final JsonObject DEFAULTS = readDefaults();
    private static volatile BalanceConfig current = new BalanceConfig(DEFAULTS);

    private final JsonObject root;

    private BalanceConfig(JsonObject root) {
        this.root = root;
    }

    /** @return aktive Konfiguration (vor dem ersten Laden: Standardwerte) */
    public static BalanceConfig get() {
        return current;
    }

    /** @return Standardwerte aus chaos-balance.default.json */
    static BalanceConfig defaults() {
        return new BalanceConfig(DEFAULTS);
    }

    /** Ergebnis eines Ladevorgangs: bei {@code ok == false} gilt weiter die vorherige Konfiguration. */
    public record LoadResult(boolean ok, List<String> warnings) {}

    /** Liest die Datei aus dem Server-Root (Server-Start und /chaos reload). */
    public static LoadResult reload() {
        return load(DataFiles.exchange(FILE_NAME));
    }

    /**
     * Lädt die Datei. Fehlt sie, wird sie mit Standardwerten angelegt; fehlende Schlüssel werden ergänzt,
     * vorhandene Nutzerwerte nie ersetzt. Eine unlesbare Datei bleibt unangetastet.
     */
    static synchronized LoadResult load(File file) {
        DataFiles.flush();
        List<String> warnings = new ArrayList<>();
        JsonObject user = null;
        if (file.exists()) {
            // Bewusst nicht DataFiles.reader(): der fiele bei Tippfehlern still auf die .bak zurück
            try {
                user = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8))
                        .getAsJsonObject();
            } catch (IOException | RuntimeException e) {
                LOGGER.error("{} nicht lesbar: {}", file.getName(), e.getMessage());
                warnings.add(file.getName() + " nicht lesbar: " + e.getMessage());
                return new LoadResult(false, warnings);
            }
        }

        boolean migrated = false;
        if (user != null && isPreMg10(user)) {
            try {
                Files.copy(file.toPath(), new File(file.getPath() + ".pre-mg10").toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.error("{} konnte nicht gesichert werden: {}", file.getName(), e.getMessage());
                warnings.add(file.getName() + " nicht gesichert: " + e.getMessage());
                return new LoadResult(false, warnings);
            }
            dropPreMg10(user);
            migrated = true;
            warnings.add("Alte Klassen/Rezepte/Upgrade-Kosten ersetzt (MG10), Sicherung: "
                    + file.getName() + ".pre-mg10");
        }

        JsonObject effective = merge(DEFAULTS, user == null ? new JsonObject() : user, "", warnings);
        checkOrder(effective, warnings);
        current = new BalanceConfig(effective);

        boolean write = user == null || migrated;
        if (user != null) write |= addMissing(DEFAULTS, user, "");
        if (write) {
            try (Writer writer = DataFiles.atomicWriter(file)) {
                GSON.toJson(user == null ? DEFAULTS : user, writer);
            } catch (IOException e) {
                LOGGER.warn("{} konnte nicht geschrieben werden: {}", file.getName(), e.getMessage());
            }
        }
        warnings.forEach(w -> LOGGER.warn("Balancing: {}", w));
        return new LoadResult(true, warnings);
    }

    // ==================== Migration ====================

    /** Vor MG10: 12 Klassen und Sammel-Ketten. */
    private static boolean isPreMg10(JsonObject user) {
        return hasKey(user, "classes", "stone_miner") || hasKey(user, "recipes", "cooked_food");
    }

    private static boolean hasKey(JsonObject user, String section, String key) {
        return user.has(section) && user.get(section).isJsonObject() && user.getAsJsonObject(section).has(key);
    }

    /** Entfernt alles, was auf alten Klassen/Ressourcen beruht; addMissing setzt die neuen Standards ein. */
    private static void dropPreMg10(JsonObject user) {
        user.remove("classes");
        user.remove("recipes");
        if (user.has("costs") && user.get("costs").isJsonObject()) {
            user.getAsJsonObject("costs").remove("revival_food");
        }
        if (user.has("towers") && user.get("towers").isJsonObject()) {
            user.getAsJsonObject("towers").entrySet().forEach(tower -> {
                if (tower.getValue().isJsonObject()) tower.getValue().getAsJsonObject().remove("upgrade_cost");
            });
        }
    }

    // ==================== Zugriff ====================

    /** @param path Punkt-getrennter Pfad, z. B. {@code "waves.warning_ticks"} */
    public int getInt(String path) {
        return element(path).getAsInt();
    }

    public double getDouble(String path) {
        return element(path).getAsDouble();
    }

    public double getDouble(String path, int index) {
        return element(path).getAsJsonArray().get(index).getAsDouble();
    }

    public int[] getInts(String path) {
        JsonArray array = element(path).getAsJsonArray();
        int[] result = new int[array.size()];
        for (int i = 0; i < result.length; i++) result[i] = array.get(i).getAsInt();
        return result;
    }

    public List<String> getStrings(String path) {
        List<String> result = new ArrayList<>();
        element(path).getAsJsonArray().forEach(e -> result.add(e.getAsString()));
        return result;
    }

    /** @return Name → Zahl (Kosten-Tabellen, Kern-Schaden) */
    public Map<String, Integer> getIntMap(String path) {
        Map<String, Integer> result = new LinkedHashMap<>();
        element(path).getAsJsonObject().entrySet()
                .forEach(e -> result.put(e.getKey(), e.getValue().getAsInt()));
        return result;
    }

    /** @return Kosten in Dorf-Ressourcen */
    public Map<ResourceType, Integer> getResourceCost(String path) {
        Map<ResourceType, Integer> result = new EnumMap<>(ResourceType.class);
        getIntMap(path).forEach((name, amount) -> result.merge(ResourceType.fromString(name), amount, Integer::sum));
        return Collections.unmodifiableMap(result);
    }

    private JsonElement element(String path) {
        JsonElement element = root;
        for (String key : path.split("\\.")) {
            element = element.getAsJsonObject().get(key);
            if (element == null) throw new IllegalArgumentException("Unbekannter Balancing-Pfad: " + path);
        }
        return element;
    }

    // ==================== Prüfen & Zusammenführen ====================

    /** Tabellen mit frei wählbaren Schlüsseln: der Nutzerwert ersetzt die ganze Tabelle. */
    private static boolean isFreeMap(String path) {
        return path.equals("waves.core_damage") || path.equals("costs.watchtower")
                || (path.startsWith("traps.") && path.endsWith(".cost"))
                || (path.startsWith("towers.") && (path.endsWith(".cost")
                || path.endsWith(".level2") || path.endsWith(".level3")));
    }

    private static double minimum(String path) {
        String key = path.substring(path.lastIndexOf('.') + 1);
        return switch (key) {
            case "stock_limit", "max_batches", "spawn_locations", "min_spawn_distance", "max_spawn_distance", "warning_ticks",
                 "cooldown_ticks", "interval_ticks", "nights", "input", "ammo_per_shot", "tower_reload_ammo" -> 1;
            case "max_multiplier" -> 1;
            default -> path.startsWith("tower_levels.") ? 0.05 : 0;
        };
    }

    private static double maximum(String path) {
        if (path.endsWith("chance")) return 1;
        if (path.endsWith(".ammo_per_shot")) return 20; // Turm-Magazin (Tower.MAX_AMMO)
        if (path.endsWith(".spawn_locations")) return 8;
        if (path.endsWith("_distance")) return 200;
        if (path.endsWith(".max_wave_mobs")) return 300;
        return 1_000_000;
    }

    private static JsonObject merge(JsonObject defaults, JsonObject user, String path, List<String> warnings) {
        JsonObject result = defaults.deepCopy();
        for (Map.Entry<String, JsonElement> entry : user.entrySet()) {
            String key = entry.getKey();
            String childPath = path.isEmpty() ? key : path + "." + key;
            JsonElement fallback = defaults.get(key);
            if (fallback == null) {
                warnings.add("Unbekannter Schlüssel " + childPath + " (Tippfehler?)");
                continue;
            }
            JsonElement value = entry.getValue();
            if (isFreeMap(childPath)) {
                if (isValidMap(value, childPath, warnings)) result.add(key, value.deepCopy());
            } else if (fallback.isJsonObject()) {
                if (value.isJsonObject()) {
                    result.add(key, merge(fallback.getAsJsonObject(), value.getAsJsonObject(), childPath, warnings));
                } else {
                    warnings.add(childPath + " muss ein Objekt { } sein");
                }
            } else if (fallback.isJsonArray()) {
                if (isValidArray(fallback.getAsJsonArray(), value, childPath, warnings)) {
                    result.add(key, value.deepCopy());
                }
            } else if (isValidNumber(fallback.getAsJsonPrimitive(), value, childPath, warnings)) {
                result.add(key, value.deepCopy());
            }
        }
        return result;
    }

    /** Ganzzahl-Felder erkennt man am Standardwert (ohne Punkt geschrieben). */
    private static boolean isValidNumber(JsonPrimitive fallback, JsonElement value, String path,
                                         List<String> warnings) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            warnings.add(path + " muss eine Zahl sein, nutze " + fallback);
            return false;
        }
        double number = value.getAsDouble();
        boolean integral = !fallback.getAsString().contains(".") && !isDecimalField(path);
        if (integral && number != Math.rint(number)) {
            warnings.add(path + " muss eine ganze Zahl sein, nutze " + fallback);
            return false;
        }
        if (number < minimum(path) || number > maximum(path)) {
            warnings.add(path + "=" + value + " außerhalb " + minimum(path) + "–" + maximum(path)
                    + ", nutze " + fallback);
            return false;
        }
        return true;
    }

    /** Felder, deren Standardwert glatt ist, die aber Kommazahlen erlauben. */
    private static boolean isDecimalField(String path) {
        return path.startsWith("towers.") && (path.endsWith(".range") || path.endsWith(".damage")
                || path.endsWith(".aoe_radius"));
    }

    private static boolean isValidArray(JsonArray fallback, JsonElement value, String path, List<String> warnings) {
        if (!value.isJsonArray() || value.getAsJsonArray().isEmpty()) {
            warnings.add(path + " muss eine nicht leere Liste [ ] sein");
            return false;
        }
        JsonArray array = value.getAsJsonArray();
        JsonPrimitive sample = fallback.get(0).getAsJsonPrimitive();
        if (sample.isString()) {
            for (JsonElement element : array) {
                if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                    warnings.add(path + " darf nur Texte enthalten");
                    return false;
                }
            }
            return true;
        }
        if (array.size() != fallback.size()) {
            warnings.add(path + " braucht genau " + fallback.size() + " Zahlen");
            return false;
        }
        for (int i = 0; i < array.size(); i++) {
            if (!isValidNumber(fallback.get(i).getAsJsonPrimitive(), array.get(i), path, warnings)) return false;
        }
        return true;
    }

    private static boolean isValidMap(JsonElement value, String path, List<String> warnings) {
        if (!value.isJsonObject()) {
            warnings.add(path + " muss ein Objekt { } sein");
            return false;
        }
        boolean resources = path.endsWith(".level2") || path.endsWith(".level3");
        for (Map.Entry<String, JsonElement> e : value.getAsJsonObject().entrySet()) {
            JsonElement amount = e.getValue();
            if (!amount.isJsonPrimitive() || !amount.getAsJsonPrimitive().isNumber()
                    || amount.getAsDouble() < 0 || amount.getAsDouble() > 10_000 || amount.getAsDouble() != Math.rint(amount.getAsDouble())) {
                warnings.add(path + "." + e.getKey() + " muss eine ganze Zahl von 0 bis 10000 sein");
                return false;
            }
            if (resources && !isResource(e.getKey())) {
                warnings.add(path + ": unbekannte Ressource " + e.getKey());
                return false;
            }
        }
        if (path.equals("waves.core_damage") && !value.getAsJsonObject().has("default")) {
            warnings.add(path + " braucht den Eintrag \"default\"");
            return false;
        }
        return true;
    }

    private static boolean isResource(String name) {
        for (ResourceType type : ResourceType.values()) {
            if (type.name().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** Zusammengehörige Werte (min ≤ max, Schwellen aufsteigend); sonst gelten beide Standards. */
    private static void checkOrder(JsonObject effective, List<String> warnings) {
        JsonObject waves = effective.getAsJsonObject("waves");
        JsonObject def = DEFAULTS.getAsJsonObject("waves");
        requireOrder(waves, def, "min_spawn_distance", "max_spawn_distance", "waves", warnings);
        requireOrder(waves, def, "elite_wave_chaos", "boss_wave_chaos", "waves", warnings);
        requireOrder(waves.getAsJsonObject("reinforcement"), def.getAsJsonObject("reinforcement"),
                "min", "max", "waves.reinforcement", warnings);
        requireOrder(waves.getAsJsonObject("chaos_multiplier"), def.getAsJsonObject("chaos_multiplier"),
                "start_chaos", "full_chaos", "waves.chaos_multiplier", warnings);

        JsonArray thresholds = waves.getAsJsonArray("tier_chaos_thresholds");
        for (int i = 1; i < thresholds.size(); i++) {
            if (thresholds.get(i).getAsInt() <= thresholds.get(i - 1).getAsInt()) {
                warnings.add("waves.tier_chaos_thresholds muss aufsteigend sein");
                waves.add("tier_chaos_thresholds", def.get("tier_chaos_thresholds").deepCopy());
                break;
            }
        }
    }

    private static void requireOrder(JsonObject object, JsonObject defaults, String low, String high,
                                     String path, List<String> warnings) {
        if (object.get(low).getAsDouble() > object.get(high).getAsDouble()) {
            warnings.add(path + "." + low + " ist größer als " + high + ", nutze Standardwerte");
            object.add(low, defaults.get(low).deepCopy());
            object.add(high, defaults.get(high).deepCopy());
        }
    }

    /** Ergänzt fehlende Schlüssel in der Nutzerdatei. @return true wenn etwas dazukam */
    private static boolean addMissing(JsonObject defaults, JsonObject user, String path) {
        boolean added = false;
        for (Map.Entry<String, JsonElement> entry : defaults.entrySet()) {
            String key = entry.getKey();
            String childPath = path.isEmpty() ? key : path + "." + key;
            if (!user.has(key)) {
                user.add(key, entry.getValue().deepCopy());
                added = true;
            } else if (!isFreeMap(childPath) && entry.getValue().isJsonObject() && user.get(key).isJsonObject()) {
                added |= addMissing(entry.getValue().getAsJsonObject(), user.getAsJsonObject(key), childPath);
            }
        }
        return added;
    }

    private static JsonObject readDefaults() {
        try (InputStream in = BalanceConfig.class.getResourceAsStream("/chaos-balance.default.json");
             Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | NullPointerException e) {
            throw new IllegalStateException("chaos-balance.default.json fehlt im Mod-JAR", e);
        }
    }
}
