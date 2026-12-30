package com.chaosstream;

import com.chaosstream.bridge.CommandDedupe;
import com.chaosstream.bridge.CommandInbox;
import com.chaosstream.command.CommandCall;
import com.chaosstream.command.ViewerCommandRegistry;
import com.chaosstream.viewer.CommandResultManager;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

import java.io.File;
import java.nio.file.*;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class FileWatcher {
    private static final String COMMANDS_DIR = "chaos-commands";

    private Thread watcherThread;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private final CommandDedupe dedupe = new CommandDedupe(new File("chaos-commands-seen.json"));

    // MB13: angenommene Commands, die noch auf den Server-Thread warten
    private final Queue<Runnable> pending = new ConcurrentLinkedQueue<>();

    public FileWatcher() {

        // Create commands directory if it doesn't exist
        File dir = new File(COMMANDS_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
            ChaosMod.LOGGER.info("Created commands directory: {}", dir.getAbsolutePath());
        }
    }

    public void start() {
        if (running.get()) {
            ChaosMod.LOGGER.warn("File watcher already running");
            return;
        }

        running.set(true);

        watcherThread = new Thread(this::watchDirectory, "ChaosStream-FileWatcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
        ChaosMod.LOGGER.info("File watcher started, monitoring: {}", new File(COMMANDS_DIR).getAbsolutePath());
    }

    public void stop() {
        running.set(false);
        if (watcherThread != null) {
            watcherThread.interrupt();
            try {
                watcherThread.join(2000); // MP9: kein Command darf in den nächsten GameContext rutschen
                if (watcherThread.isAlive()) {
                    ChaosMod.LOGGER.warn("File watcher hat nach 2 s noch nicht beendet");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (this) {
            // MP9: auf einen noch laufenden dispatch() (Bridge-Thread) warten, bevor gespeichert wird
        }
        // Läuft auf dem Server-Thread: Angenommenes noch vor dem Speichern ausführen
        runPending();
        ChaosMod.LOGGER.info("File watcher stopped");
    }

    private static final long IDLE_SCAN_MS = 1000;
    private static final long RETRY_SCAN_MS = 100;
    private static final long STALE_FILE_MS = 5 * 60 * 1000L;

    /**
     * MB17: läuft komplett im Watcher-Thread (auch der Start-Scan). Watch-Events wecken nur auf,
     * verarbeitet wird immer der ganze Ordner – so gehen auch bei OVERFLOW keine Dateien verloren.
     */
    private void watchDirectory() {
        Path path = Paths.get(COMMANDS_DIR);
        CommandInbox inbox = new CommandInbox(path.toFile(), this::dispatch);
        try (WatchService watchService = FileSystems.getDefault().newWatchService()) {
            // CREATE + MODIFY, weil Windows CMD "echo > file" manchmal MODIFY statt CREATE auslöst
            path.register(watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY);

            inbox.deleteStale(System.currentTimeMillis(), STALE_FILE_MS);
            while (running.get()) {
                boolean retry = inbox.scan(System.currentTimeMillis(), running::get);
                WatchKey key = watchService.poll(retry ? RETRY_SCAN_MS : IDLE_SCAN_MS, TimeUnit.MILLISECONDS);
                if (key != null) {
                    key.pollEvents();
                    key.reset();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // Server-Stop
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Error in file watcher", e);
        }
    }

    /**
     * Gemeinsamer Weg für Commands aus Datei und WebSocket-Bridge (MP6): Duplikat-Schutz hier,
     * Stream-Sicherheit und Ausführung auf dem Server-Thread (MB13). Synchronisiert, damit beide
     * Quellen nie parallel laufen; darf deshalb nie auf den Server-Thread warten.
     *
     * @param json Command-JSON mit Feld "command"
     */
    public synchronized void dispatch(JsonObject json) {
        String command = json.get("command").getAsString();
        String commandId = json.has("command_id") && !json.get("command_id").isJsonNull()
                ? json.get("command_id").getAsString() : null;
        if (commandId != null && !dedupe.markIfNew(commandId, System.currentTimeMillis())) {
            ChaosMod.LOGGER.debug("Command {} ({}) schon ausgeführt", command, commandId);
            return;
        }

        pending.add(() -> runCommand(command, commandId, json));
        MinecraftServer server = ChaosMod.getServer();
        if (server != null) {
            // MB17: ein Command je Task, damit ein Rückstand nicht in einem Stück läuft
            server.execute(this::runNext); // auf dem Server-Thread selbst: sofort
        } else {
            runPending();
        }
    }

    private void runNext() {
        Runnable task = pending.poll();
        if (task != null) {
            task.run();
        }
    }

    private void runPending() {
        Runnable task;
        while ((task = pending.poll()) != null) {
            task.run();
        }
    }

    private void runCommand(String command, String commandId, JsonObject json) {
        try {
            // MS1/MS2/MS3: Klemmwerte, Pause-Puffer, Schutzschild, Cooldown
            if (com.chaosstream.safety.StreamSafety.intercept(command, json)) {
                return;
            }
            NightLogSummary.countCommand();
            handleCommand(command, json);
        } catch (Exception e) {
            // Nicht weiterwerfen: eine Ausnahme im Server-Task träfe den Server
            ChaosMod.LOGGER.error("Command {} fehlgeschlagen: {}", command, json, e);
            // MZ1: Zuschauer bekommt Rückmeldung + Erstattung statt Funkstille
            if (commandId != null) {
                String viewer = json.has("viewer_name") && !json.get("viewer_name").isJsonNull()
                        ? json.get("viewer_name").getAsString() : null;
                CommandResultManager.getInstance().fail(commandId, command, viewer,
                    "internal_error", "Befehl konnte nicht ausgefuehrt werden.");
            }
        }
    }

    /** Erster nicht-leerer String aus den Feldern (für den Event-Ticker), "unknown" zählt nicht. */
    private static String tickerName(JsonObject data, String... keys) {
        for (String key : keys) {
            if (data.has(key) && data.get(key).isJsonPrimitive()) {
                String value = data.get(key).getAsString();
                if (!value.isBlank() && !value.equalsIgnoreCase("unknown")) return value;
            }
        }
        return null;
    }

    /**
     * MS1: Führt einen nach der Pause nachgespielten Command aus (Server-Thread, ohne erneute Prüfung).
     *
     * @param command Command-Name
     * @param data    Command-JSON
     */
    public void replayCommand(String command, JsonObject data) {
        NightLogSummary.countCommand();
        handleCommand(command, data);
    }

    private void handleCommand(String command, JsonObject data) {
        // MO2 Event-Ticker: Zuschauer-Aktionen fürs Overlay
        try {
            String who = tickerName(data, "viewer_name", "user", "username", "triggered_by", "source");
            int tickerAmount = data.has("amount") && data.get("amount").isJsonPrimitive() ? data.get("amount").getAsInt() : 0;
            com.chaosstream.overlay.EventTicker.onCommand(command.toLowerCase(), who, tickerAmount);
        } catch (Exception e) {
            ChaosMod.LOGGER.debug("Event-Ticker: Command {} nicht abbildbar", command, e);
        }
        // MP9: die Commands selbst stehen in com.chaosstream.command
        if (!ViewerCommandRegistry.get().execute(command, CommandCall.of(data))) {
            ChaosMod.LOGGER.warn("Unknown command: {}", command);
        }
    }
}
