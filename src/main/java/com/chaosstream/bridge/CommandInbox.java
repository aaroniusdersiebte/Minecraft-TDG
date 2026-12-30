package com.chaosstream.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Datei-Eingang der Commands (MB17): liest bei jedem {@link #scan} alle {@code *.json} des Ordners in
 * Namensreihenfolge, ohne zu warten. Halb geschriebene Dateien (nicht atomare Schreiber wie Test-.bat)
 * bleiben liegen und werden beim nächsten Scan erneut gelesen. Nicht thread-safe (nur Watcher-Thread).
 */
public final class CommandInbox {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");
    private static final Gson GSON = new Gson();
    /** So lange darf eine Datei unlesbar/unvollständig sein, bevor sie nach error/ wandert. */
    static final long GIVE_UP_MS = 2000;

    private final File dir;
    private final Consumer<JsonObject> sink;
    /** Dateiname → erster Fehlversuch (ms) */
    private final Map<String, Long> failedSince = new HashMap<>();
    /** Schon ausgeführt, aber noch nicht löschbar – nie erneut ausführen */
    private final Set<String> executed = new HashSet<>();

    public CommandInbox(File dir, Consumer<JsonObject> sink) {
        this.dir = dir;
        this.sink = sink;
    }

    /** Löscht beim Start liegengebliebene Dateien, die älter als {@code maxAgeMs} sind. */
    public void deleteStale(long nowMs, long maxAgeMs) {
        int deleted = 0;
        for (File file : commandFiles()) {
            if (file.lastModified() < nowMs - maxAgeMs && file.delete()) deleted++;
        }
        if (deleted > 0) LOGGER.info("{} alte Command-Datei(en) gelöscht", deleted);
    }

    /**
     * @param nowMs     aktuelle Zeit
     * @param keepGoing false bricht zwischen zwei Dateien ab (Server-Stop); Rest bleibt liegen
     * @return true, wenn eine Datei noch unvollständig ist (bald erneut scannen)
     */
    public boolean scan(long nowMs, BooleanSupplier keepGoing) {
        File[] files = commandFiles();
        Set<String> present = new HashSet<>();
        for (File file : files) present.add(file.getName());
        executed.retainAll(present);
        failedSince.keySet().retainAll(present);

        boolean retry = false;
        for (File file : files) {
            if (!keepGoing.getAsBoolean()) break;
            String name = file.getName();
            if (executed.contains(name)) {
                if (file.delete()) executed.remove(name);
                continue;
            }

            JsonObject json = null;
            String error = "kein Feld \"command\"";
            // Zeichensatz wie bisher (FileReader): .bat-Dateien sind nicht zwingend UTF-8
            try (Reader reader = new java.io.FileReader(file, Charset.defaultCharset())) {
                json = GSON.fromJson(reader, JsonObject.class);
            } catch (IOException | RuntimeException e) {
                error = e.getMessage();
            }

            if (json == null || !json.has("command")) {
                if (!file.exists()) continue;
                if (nowMs - failedSince.computeIfAbsent(name, n -> nowMs) < GIVE_UP_MS) {
                    retry = true;
                } else {
                    LOGGER.warn("Command-Datei {} nicht lesbar: {}", name, error);
                    failedSince.remove(name);
                    moveToErrorDir(file);
                }
                continue;
            }

            failedSince.remove(name);
            try {
                sink.accept(json);
            } catch (Exception e) {
                LOGGER.error("Error processing command file: {}", name, e);
                moveToErrorDir(file);
                if (file.exists()) executed.add(name);
                continue;
            }
            if (!file.delete() && file.exists()) {
                LOGGER.warn("Command-Datei {} nicht löschbar", name);
                executed.add(name);
            }
        }
        return retry;
    }

    private File[] commandFiles() {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return new File[0];
        Arrays.sort(files); // Präfix <ms>_<seq> → Sende-Reihenfolge
        return files;
    }

    /** Fehlerhafte Datei zur Analyse nach error/ verschieben statt löschen. */
    private void moveToErrorDir(File file) {
        try {
            File errorDir = new File(dir, "error");
            Files.createDirectories(errorDir.toPath());
            File target = new File(errorDir, System.currentTimeMillis() + "_" + file.getName());
            Files.move(file.toPath(), target.toPath());
            LOGGER.info("Moved failed command file to: {}", target.getPath());
        } catch (IOException e) {
            LOGGER.warn("Could not move file to error dir, deleting: {}", file.getName());
            file.delete();
        }
    }
}
