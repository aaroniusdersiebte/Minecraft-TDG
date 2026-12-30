package com.chaosstream.util;

import com.google.gson.JsonParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Zentrale Datei-Hilfen für alle JSON-Persistenzen der Mod.
 *
 * <ul>
 *   <li><b>MB3 – atomare Writes:</b> {@link #atomicWriter(File)} schreibt erst in {@code .tmp} und
 *       ersetzt die Zieldatei dann per {@code ATOMIC_MOVE}. Die vorherige Version bleibt als
 *       {@code .bak}. Ein Absturz mitten im Schreiben hinterlässt nie eine halbe Datei.</li>
 *   <li><b>MB3 – Fallback beim Laden:</b> {@link #reader(File)} liest die {@code .bak}, wenn die
 *       Hauptdatei fehlt, leer oder kein gültiges JSON ist.</li>
 *   <li><b>MB9 – Daten pro Welt:</b> {@link #world(String)} liegt in {@code <level-name>/chaosstream/}
 *       (Dedicated Server: {@code level-name} aus {@code server.properties}). Austauschdateien mit
 *       Visualizer/Streamerbot bleiben im Server-Root ({@link #exchange(String)}).</li>
 *   <li><b>MP2 – IO abseits des Server-Threads:</b> {@link #atomicWriter(File)} und
 *       {@link #writeAsync(File, String)} serialisieren auf dem aufrufenden Thread (= Snapshot)
 *       und schreiben auf der Platte in einem Single-Thread-Executor. Mehrere ausstehende
 *       Schreibvorgänge derselben Datei werden zusammengefasst (nur der neueste Inhalt wird
 *       geschrieben). {@link #flush()} wartet, bis alles auf der Platte ist (Server-Stop).</li>
 * </ul>
 */
public final class DataFiles {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");

    // Unterordner im Weltordner für Mod-Daten
    private static final String WORLD_SUBDIR = "chaosstream";

    // Welt-gebundene Spielstände (werden beim ersten Start aus dem Root migriert)
    private static final List<String> WORLD_FILES = List.of(
        "chaos-data.json", "village-data.json", "tower-data.json", "watchtower-data.json",
        "wall-blueprint.json", "gravestones.json", "base-upgrade.json", "resources.json",
        "workplaces.json", "npcs.json", "expeditions.json", "revival-queue.json",
        "player-stats.json", "class-changes.json", "viewer-loyalty.json"
    );

    private static File worldDir = null;

    // MP2: Datei-IO-Thread (daemon; beim Server-Stop + JVM-Ende per flush() geleert)
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ChaosStream-IO");
        t.setDaemon(true);
        return t;
    });
    // Ausstehende Inhalte je Zielpfad (Zusammenfassen mehrfacher Writes)
    private static final Map<Path, String> PENDING = new LinkedHashMap<>();
    // Gerade im IO-Thread geschriebene Pfade (Lock: PENDING)
    private static final java.util.Set<Path> IN_FLIGHT = new java.util.HashSet<>();
    private static volatile boolean asyncEnabled = true;
    // MP6: bekommt jeden neuen Stand einer Austauschdatei (Dateiname, Inhalt)
    private static volatile BiConsumer<String, String> exchangeListener;

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(DataFiles::flush, "ChaosStream-IO-Flush"));
    }

    private DataFiles() {
    }

    /**
     * Datei, die zum Spielstand der aktuellen Welt gehört.
     *
     * @param name Dateiname, z.B. "npcs.json"
     * @return Datei im Weltordner (Fallback: Server-Root)
     */
    public static synchronized File world(String name) {
        if (worldDir == null) {
            worldDir = resolveWorldDir();
        }
        return worldDir == null ? new File(name) : new File(worldDir, name);
    }

    /**
     * Austauschdatei mit Visualizer/Streamerbot – bleibt immer im Server-Root.
     *
     * @param name Dateiname
     * @return Datei im Arbeitsordner
     */
    public static File exchange(String name) {
        return new File(name);
    }

    /**
     * Writer, der den Inhalt erst beim {@code close()} atomar in die Zieldatei schreibt.
     *
     * @param target Zieldatei
     * @return Writer (in try-with-resources verwenden)
     */
    public static Writer atomicWriter(File target) {
        return new StringWriter() {
            private boolean closed = false;

            @Override
            public void close() throws IOException {
                if (closed) return;
                closed = true;
                writeAsync(target, toString());
            }
        };
    }

    /** @see #atomicWriter(File) */
    public static Writer atomicWriter(String target) {
        return atomicWriter(new File(target));
    }

    /**
     * Schreibt Text atomar im IO-Thread (MP2). Kehrt sofort zurück; Fehler werden geloggt.
     * Folgt vor dem Schreiben ein neuerer Inhalt für dieselbe Datei, wird nur dieser geschrieben.
     *
     * @param target  Zieldatei
     * @param content Inhalt (UTF-8)
     */
    public static void writeAsync(File target, String content) {
        BiConsumer<String, String> listener = exchangeListener;
        // Austauschdateien = relativ zum Server-Root (ohne Ordner)
        if (listener != null && target.getParent() == null) {
            listener.accept(target.getName(), content);
        }
        if (!asyncEnabled) {
            try {
                writeAtomic(target, content);
            } catch (IOException e) {
                LOGGER.error("Schreiben von {} fehlgeschlagen: {}", target.getName(), e.getMessage());
            }
            return;
        }
        Path key = target.toPath().toAbsolutePath();
        boolean schedule;
        synchronized (PENDING) {
            schedule = PENDING.put(key, content) == null;
        }
        if (schedule) {
            IO.execute(() -> {
                String latest;
                synchronized (PENDING) {
                    latest = PENDING.remove(key);
                    if (latest == null) return;
                    IN_FLIGHT.add(key);
                }
                try {
                    writeAtomic(key.toFile(), latest);
                } catch (Exception e) {
                    LOGGER.error("Schreiben von {} fehlgeschlagen: {}", key.getFileName(), e.getMessage());
                } finally {
                    synchronized (PENDING) {
                        IN_FLIGHT.remove(key);
                    }
                }
            });
        }
    }

    /**
     * MP6: Empfänger für neue Inhalte von Austauschdateien; darf nicht blockieren.
     *
     * @param listener (Dateiname, Inhalt) oder null
     */
    public static void setExchangeListener(BiConsumer<String, String> listener) {
        exchangeListener = listener;
    }

    /**
     * Wartet (max. 10 s), bis alle ausstehenden Schreibvorgänge auf der Platte sind.
     * Aufrufen beim Server-Stop nach dem letzten Speichern.
     */
    public static void flush() {
        try {
            Future<?> marker = IO.submit(() -> { });
            marker.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("Datei-IO-Flush unvollständig: {}", e.getMessage());
        }
    }

    /**
     * Schaltet das asynchrone Schreiben ab/an (Tests: synchron und deterministisch).
     *
     * @param enabled false = alle Writes synchron auf dem aufrufenden Thread
     */
    public static void setAsyncEnabled(boolean enabled) {
        asyncEnabled = enabled;
    }

    /**
     * @return Anzahl Dateien, die noch auf das Schreiben warten (für /chaos perf)
     */
    public static int pendingWrites() {
        synchronized (PENDING) {
            return PENDING.size();
        }
    }

    /**
     * Schreibt Text atomar (tmp + ATOMIC_MOVE), alte Version bleibt als .bak.
     *
     * @param target  Zieldatei
     * @param content Inhalt (UTF-8)
     * @throws IOException bei Schreibfehler
     */
    public static void writeAtomic(File target, String content) throws IOException {
        Path targetPath = target.toPath().toAbsolutePath();
        Path parent = targetPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = targetPath.resolveSibling(targetPath.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);

        // Letzte gültige Version als Backup behalten
        if (Files.exists(targetPath) && Files.size(targetPath) > 0) {
            Path bak = targetPath.resolveSibling(targetPath.getFileName() + ".bak");
            try {
                Files.copy(targetPath, bak, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.warn("Backup von {} fehlgeschlagen: {}", target.getName(), e.getMessage());
            }
        }

        try {
            Files.move(tmp, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, targetPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Öffnet eine JSON-Datei zum Lesen (UTF-8). Fällt auf {@code .bak} zurück, wenn die
     * Hauptdatei fehlt, leer oder kaputt ist.
     *
     * @param file Datei
     * @return Reader
     * @throws IOException wenn weder Datei noch Backup lesbar sind
     */
    public static Reader reader(File file) throws IOException {
        // MP2: ausstehenden Write derselben Datei erst abschließen (kein Lesen veralteter Stände)
        boolean pending;
        Path key = file.toPath().toAbsolutePath();
        synchronized (PENDING) {
            pending = PENDING.containsKey(key) || IN_FLIGHT.contains(key);
        }
        if (pending) {
            flush();
        }
        File source = readable(file);
        return new InputStreamReader(new FileInputStream(source), StandardCharsets.UTF_8);
    }

    /** @see #reader(File) */
    public static Reader reader(String file) throws IOException {
        return reader(new File(file));
    }

    /**
     * Prüft, ob Datei oder ihr Backup existiert (für bestehende {@code exists()}-Checks).
     *
     * @param file Datei
     * @return true wenn Datei oder .bak vorhanden
     */
    public static boolean exists(File file) {
        return file.exists() || backupOf(file).exists();
    }

    private static File readable(File file) {
        if (isValidJson(file)) {
            return file;
        }
        File bak = backupOf(file);
        if (isValidJson(bak)) {
            LOGGER.warn("{} fehlt oder ist beschädigt – lade Backup {}", file.getName(), bak.getName());
            return bak;
        }
        return file;
    }

    private static File backupOf(File file) {
        return new File(file.getPath() + ".bak");
    }

    private static boolean isValidJson(File file) {
        if (!file.isFile() || file.length() == 0) {
            return false;
        }
        try (Reader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            JsonParser.parseReader(r);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Ermittelt den Weltordner aus server.properties (Dedicated Server) und migriert
     * einmalig vorhandene Spielstände aus dem Root (Original wird zu *.migrated).
     */
    private static File resolveWorldDir() {
        File props = new File("server.properties");
        if (!props.isFile()) {
            // Singleplayer/Dev-Client: kein Dedicated Server → Daten bleiben im Arbeitsordner
            LOGGER.info("Keine server.properties gefunden – Mod-Daten bleiben im Arbeitsordner");
            return null;
        }
        String levelName = "world";
        try (Reader r = new InputStreamReader(new FileInputStream(props), StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(r);
            levelName = p.getProperty("level-name", "world").trim();
            if (levelName.isEmpty()) levelName = "world";
        } catch (IOException e) {
            LOGGER.warn("server.properties nicht lesbar ({}), nutze Welt 'world'", e.getMessage());
        }

        File dir = new File(new File(levelName), WORLD_SUBDIR);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            LOGGER.error("Konnte Datenordner {} nicht anlegen – nutze Arbeitsordner", dir.getAbsolutePath());
            return null;
        }
        migrateFromRoot(dir);
        LOGGER.info("Mod-Spielstand pro Welt: {}", dir.getAbsolutePath());
        return dir;
    }

    private static void migrateFromRoot(File dir) {
        for (String name : WORLD_FILES) {
            File oldFile = new File(name);
            File newFile = new File(dir, name);
            if (!oldFile.isFile() || newFile.exists()) continue;
            try {
                Files.copy(oldFile.toPath(), newFile.toPath());
                Files.move(oldFile.toPath(), new File(name + ".migrated").toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
                LOGGER.info("Migriert: {} -> {}", name, newFile.getPath());
            } catch (IOException e) {
                LOGGER.error("Migration von {} fehlgeschlagen: {}", name, e.getMessage());
            }
        }
    }
}
