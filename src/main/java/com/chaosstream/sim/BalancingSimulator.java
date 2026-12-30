package com.chaosstream.sim;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.util.DataFiles;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * MP10: Balancing-Simulator ohne Spiel. Start: {@code ./gradlew balancingSim -PsimArgs="--dir <Server-Ordner>"}.
 * Liest nur; die Konfiguration wird in den Arbeitsordner kopiert, damit die echte Datei unangetastet bleibt.
 */
public final class BalancingSimulator {
    static final String USAGE = """
            Optionen (alle optional):
              --dir <Ordner>       Server-Ordner (balancing-log.jsonl, chaos-balance.json, world/chaosstream/npcs.json)
              --log <Datei>        anderes Log
              --config <Datei>     andere chaos-balance.json (zum Ausprobieren neuer Zahlen)
              --npcs <Datei>       npcs.json für die NPC-Aufstellung
              --workers a=2,b=1    NPC-Aufstellung von Hand (gatherer, miner, farmer, …)
              --towers archer=2    Türme (archer, cannon, healer, armor)
              --chaos 0,100,300    Chaos-Stufen für den Wellen-Testlauf
              --difficulty 0       Saison-Stufe (Chaos-Aufschlag season.chaos_per_difficulty, max. season.max_difficulty)
              --finale false       true = Saison-Finale (Elite- und Boss-Welle erzwungen, keine Aufwärmnacht)
              --days 5  --speed 0  --expertise 0  --yield 0  --deaths 1  --duty 0.3  --core <HP> (Standard: letztes core_hp_max im Log, sonst 100)
              --out <Datei>        Bericht zusätzlich als Markdown speichern""";

    private static final List<String> OPTIONS = List.of("dir", "log", "config", "npcs", "workers", "towers",
            "chaos", "difficulty", "finale", "days", "speed", "expertise", "yield", "deaths", "duty", "core", "out");

    private BalancingSimulator() {}

    public static void main(String[] args) throws IOException {
        try {
            System.out.println(run(parse(args)));
        } catch (IllegalArgumentException e) {
            System.err.println("Fehler: " + e.getMessage() + "\n\n" + USAGE);
            System.exit(1);
        }
    }

    static Map<String, String> parse(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            String name = args[i].startsWith("--") ? args[i].substring(2) : "";
            if (!OPTIONS.contains(name) || i + 1 >= args.length) {
                throw new IllegalArgumentException("Unbekannte oder unvollständige Option: " + args[i]);
            }
            options.put(name, args[i + 1]);
        }
        return options;
    }

    static String run(Map<String, String> options) throws IOException {
        Path dir = Path.of(options.getOrDefault("dir", "."));
        StringBuilder out = new StringBuilder("# Balancing-Simulator\n\n");
        BalanceConfig config = loadConfig(path(options, "config", dir.resolve(BalanceConfig.FILE_NAME)),
                options.containsKey("config"), out);

        Path logFile = path(options, "log", dir.resolve("balancing-log.jsonl"));
        LogAnalysis.Result log = null;
        if (Files.exists(logFile)) {
            log = LogAnalysis.analyze(Files.readAllLines(logFile, StandardCharsets.UTF_8),
                    config.getInt("themes.warmup_max_tier"));
            out.append(LogAnalysis.format(log)).append('\n');
        } else if (options.containsKey("log")) {
            throw new IllegalArgumentException("Log nicht gefunden: " + logFile);
        } else {
            out.append("_Kein ").append(logFile).append(" – Testlauf ohne Messwerte (keine Prognose)._\n\n");
        }

        out.append(WaveSimulator.format(config, chaosLevels(options.getOrDefault("chaos", "0,50,100,200,300,500")),
                number(options, "core", log != null && log.lastCoreMax() > 0 ? log.lastCoreMax() : 100), log,
                season(options, config)));

        Map<String, Integer> workers;
        Path npcs = path(options, "npcs", dir.resolve(levelName(dir)).resolve("chaosstream/npcs.json"));
        if (options.containsKey("workers")) {
            workers = counts(options.get("workers"));
        } else if (Files.exists(npcs)) {
            workers = workersFromNpcs(npcs);
        } else if (options.containsKey("npcs")) {
            throw new IllegalArgumentException("npcs.json nicht gefunden: " + npcs);
        } else {
            out.append("_Keine ").append(npcs).append(" – erfundene Standard-Aufstellung (--workers/--npcs)._\n\n");
            workers = counts("gatherer=3,miner=3,farmer=3,fighter=2,crafter=2,healer=1");
        }
        workers = normalizeClasses(workers);
        Map<String, Integer> towers = counts(options.getOrDefault("towers", "archer=2,cannon=1,healer=1"));
        towers.keySet().forEach(name -> config.getInt("towers." + name + ".cooldown_ticks"));

        double duty;
        try {
            duty = Double.parseDouble(options.getOrDefault("duty", "0.3"));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--duty braucht eine Zahl zwischen 0 und 1");
        }
        EconomySimulator.Setup setup = new EconomySimulator.Setup(workers, number(options, "speed", 0),
                number(options, "expertise", 0), number(options, "yield", 0), towers, duty,
                number(options, "deaths", 1), Math.max(1, number(options, "days", 5)));
        out.append(EconomySimulator.format(config, setup, EconomySimulator.simulate(config, setup)));

        String report = out.toString();
        if (options.containsKey("out")) {
            Files.writeString(Path.of(options.get("out")), report, StandardCharsets.UTF_8);
        }
        return report;
    }

    private static WaveSimulator.Season season(Map<String, String> options, BalanceConfig config) {
        int difficulty = number(options, "difficulty", 0);
        int max = config.getInt("season.max_difficulty");
        if (difficulty < 0 || difficulty > max) {
            throw new IllegalArgumentException("--difficulty braucht eine Stufe von 0 bis " + max);
        }
        String finale = options.getOrDefault("finale", "false");
        if (!finale.equals("true") && !finale.equals("false")) {
            throw new IllegalArgumentException("--finale braucht true oder false");
        }
        return new WaveSimulator.Season(difficulty, finale.equals("true"));
    }

    /** Wie DataFiles: "level-name" aus server.properties, sonst "world". */
    private static String levelName(Path dir) throws IOException {
        Path file = dir.resolve("server.properties");
        if (!Files.exists(file)) return "world";
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        String name = properties.getProperty("level-name", "world").trim();
        return name.isEmpty() ? "world" : name;
    }

    /** Lädt eine Kopie, weil BalanceConfig fehlende Schlüssel in die Datei zurückschreibt. */
    private static BalanceConfig loadConfig(Path source, boolean required, StringBuilder out) throws IOException {
        if (!Files.exists(source)) {
            if (required) throw new IllegalArgumentException("Konfiguration nicht gefunden: " + source);
            out.append("_Keine ").append(source).append(" – Standardwerte._\n\n");
            return BalanceConfig.get();
        }
        Path copy = DataFiles.exchange(BalanceConfig.FILE_NAME).toPath().toAbsolutePath();
        if (!copy.equals(source.toAbsolutePath())) {
            Files.copy(source, copy, StandardCopyOption.REPLACE_EXISTING);
        } else {
            throw new IllegalArgumentException("Nicht im Server-Ordner selbst starten, --dir nutzen");
        }
        BalanceConfig.LoadResult result = BalanceConfig.reload();
        if (!result.ok()) throw new IllegalArgumentException(String.join("; ", result.warnings()));
        DataFiles.flush();
        out.append("Konfiguration: ").append(source).append('\n');
        result.warnings().forEach(w -> out.append("- ⚠ ").append(w).append('\n'));
        out.append('\n');
        return BalanceConfig.get();
    }

    private static Map<String, Integer> workersFromNpcs(Path file) throws IOException {
        Map<String, Integer> workers = new LinkedHashMap<>();
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        root.getAsJsonArray("npcs").forEach(element -> {
            JsonObject npc = element.getAsJsonObject();
            NPCClass npcClass = NPCClass.fromSave(npc.get("class").getAsString(),
                    npc.has("class_version") ? npc.get("class_version").getAsInt() : 0,
                    npc.has("level") ? npc.get("level").getAsInt() : 1);
            workers.merge(npcClass.toCommandString(), 1, Integer::sum);
        });
        return workers;
    }

    /** Alte und deutsche Klassennamen auf die heutigen abbilden; Unbekanntes ist ein Fehler. */
    private static Map<String, Integer> normalizeClasses(Map<String, Integer> workers) {
        Map<String, Integer> result = new LinkedHashMap<>();
        workers.forEach((name, count) -> {
            NPCClass npcClass = NPCClass.parse(name);
            if (npcClass == null) throw new IllegalArgumentException("Unbekannte NPC-Klasse: " + name);
            result.merge(npcClass.toCommandString(), count, Integer::sum);
        });
        return result;
    }

    static Map<String, Integer> counts(String text) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String part : text.split(",")) {
            if (part.isBlank()) continue;
            String[] pair = part.trim().split("=");
            try {
                result.put(pair[0].toLowerCase(Locale.ROOT), pair.length > 1 ? Integer.parseInt(pair[1]) : 1);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Keine Zahl: " + part);
            }
        }
        return result;
    }

    private static int[] chaosLevels(String text) {
        try {
            return java.util.Arrays.stream(text.split(",")).mapToInt(s -> Integer.parseInt(s.trim())).toArray();
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--chaos braucht ganze Zahlen: " + text);
        }
    }

    private static int number(Map<String, String> options, String name, int fallback) {
        try {
            return options.containsKey(name) ? Integer.parseInt(options.get(name)) : fallback;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--" + name + " braucht eine ganze Zahl");
        }
    }

    private static Path path(Map<String, String> options, String name, Path fallback) {
        return options.containsKey(name) ? Path.of(options.get(name)) : fallback;
    }
}
