package com.chaosstream.overlay;

import com.chaosstream.ChaosManager;
import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.NightDirector;
import com.chaosstream.VillageManager;
import com.chaosstream.WaveManager;
import com.chaosstream.bridge.Bridge;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Einheitlicher Overlay-Export (MO1): overlay-state.json im Server-Root, jede Sekunde.
 * Enthält alles, was stream-overlay.html / der Visualizer braucht: Chaos + Tier, Welle +
 * Countdown, Nacht/Thema, Core-HP, NPC-Zahlen, Top-NPCs, Event-Ticker (MO2) und die
 * letzte Nacht-Bilanz (MO3). Die alten Einzeldateien (stream-stats.json usw.) bleiben.
 * Nur vom Server-Thread aufrufen.
 */
public final class OverlayStateExporter {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    public static final String FILE_NAME = "overlay-state.json";
    public static final int FORMAT_VERSION = 1;
    private static final int TOP_NPCS = 5;
    private static final long NIGHT_START = 13000;
    private static final long DAY_START = 23000;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static String lastWritten = null;
    private static long lastWriteMs = 0;
    /** Spätestens dann neu schreiben, damit das Overlay (10 s Grenze) die Verbindung nicht für tot hält. */
    private static final long HEARTBEAT_MS = 5000;

    private OverlayStateExporter() {}

    /** Alle 20 Ticks aufrufen. */
    public static void export(MinecraftServer server) {
        try {
            JsonObject root = build(server);
            // Unverändert (ohne timestamp) → nur als Heartbeat neu schreiben
            String compare = GSON.toJson(root);
            long now = System.currentTimeMillis();
            if (compare.equals(lastWritten) && now - lastWriteMs < HEARTBEAT_MS) return;
            lastWritten = compare;
            lastWriteMs = now;

            root.addProperty("timestamp", now);
            File file = DataFiles.exchange(FILE_NAME);
            try (Writer writer = DataFiles.atomicWriter(file)) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Export von {}: {}", FILE_NAME, e.getMessage());
        }
    }

    static JsonObject build(MinecraftServer server) {
        JsonObject root = new JsonObject();
        root.addProperty("version", FORMAT_VERSION);
        root.addProperty("paused", ChaosSettingsManager.getInstance().isPaused());
        // MP6: Nur-Lese-Zugang, damit das Overlay auf Push umschalten kann
        JsonObject ws = Bridge.overlayAccess();
        if (ws != null) root.add("ws", ws);

        // ===== Chaos =====
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        int chaosLevel = chaosManager != null ? chaosManager.getChaosLevel() : 0;
        JsonObject chaos = new JsonObject();
        chaos.addProperty("level", chaosLevel);
        chaos.addProperty("multiplier", chaosManager != null
            ? Math.round(chaosManager.getSpawnMultiplier() * 10) / 10.0 : 1.0);
        chaos.addProperty("tier", WaveManager.getTierFromChaos(chaosLevel));
        root.add("chaos", chaos);

        // ===== Welle =====
        WaveManager waveManager = ChaosMod.getWaveManager();
        JsonObject wave = new JsonObject();
        wave.addProperty("number", waveManager != null ? waveManager.getCurrentWaveNumber() : 0);
        wave.addProperty("max", 5);
        wave.addProperty("phase", waveManager != null ? waveManager.getCurrentPhase() : "INACTIVE");
        wave.addProperty("active", waveManager != null && waveManager.isWaveActive());
        wave.addProperty("countdown_seconds", waveManager != null ? waveManager.getCooldownSeconds() : 0);
        wave.addProperty("enabled", ChaosSettingsManager.getInstance().isWavesEnabled());
        root.add("wave", wave);

        // ===== Tag/Nacht =====
        JsonObject night = new JsonObject();
        long timeOfDay = server.getOverworld() != null ? server.getOverworld().getTimeOfDay() % 24000 : 0;
        boolean isNight = timeOfDay >= NIGHT_START && timeOfDay <= DAY_START;
        VillageManager vm = ChaosMod.getVillageManager();
        night.addProperty("is_night", isNight);
        night.addProperty("day", vm != null ? vm.getDaysSurvived() : 0);
        NightDirector director = NightDirector.getInstance();
        night.addProperty("theme", isNight && director.getCurrentTheme() != null
            ? director.getCurrentTheme().getDisplayName() : null);
        night.addProperty("warmup", isNight && director.isWarmupTonight());
        root.add("night", night);

        root.add("season", com.chaosstream.season.SeasonManager.getInstance().toOverlayJson()); // MG8
        root.add("cards", com.chaosstream.cards.UpgradeCardManager.getInstance().toJson()); // MG9
        root.add("quest", com.chaosstream.quest.DailyQuestManager.getInstance().toJson()); // MG12
        root.add("raid", com.chaosstream.raid.RaidManager.getInstance().toJson()); // MZ9
        root.add("traps", com.chaosstream.trap.TrapManager.getInstance().toJson()); // MG11

        // ===== Dorfkern =====
        JsonObject core = new JsonObject();
        boolean hasCore = vm != null && vm.hasVillageCore();
        int hp = hasCore ? vm.getCoreHP() : 0;
        int max = hasCore ? vm.getMaxCoreHP() : 0;
        core.addProperty("exists", hasCore);
        core.addProperty("hp", hp);
        core.addProperty("max", max);
        core.addProperty("percent", max > 0 ? Math.round(hp * 1000.0 / max) / 10.0 : 0);
        root.add("core", core);

        // ===== NPCs =====
        int alive = 0;
        int dead = 0;
        List<WorkerNPC> ranked = new ArrayList<>();
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            WorkerNPC.WorkerState state = worker.getState();
            if (state == WorkerNPC.WorkerState.ACTIVE) {
                alive++;
                ranked.add(worker);
            } else if (state == WorkerNPC.WorkerState.PENDING_REVIVAL || state == WorkerNPC.WorkerState.DEAD) {
                dead++;
            }
        }
        ranked.sort(Comparator.comparingInt(WorkerNPC::getLevel).reversed()
            .thenComparing(Comparator.comparingInt(WorkerNPC::getXP).reversed())
            .thenComparing(Comparator.comparingInt(WorkerNPC::getKills).reversed()));
        JsonArray top = new JsonArray();
        for (int i = 0; i < Math.min(TOP_NPCS, ranked.size()); i++) {
            WorkerNPC w = ranked.get(i);
            JsonObject obj = new JsonObject();
            obj.addProperty("rank", i + 1);
            obj.addProperty("name", w.getViewerName());
            obj.addProperty("class", w.getNpcClass().getDisplayName());
            obj.addProperty("level", w.getLevel());
            obj.addProperty("kills", w.getKills());
            top.add(obj);
        }
        JsonObject npcs = new JsonObject();
        npcs.addProperty("alive", alive);
        npcs.addProperty("dead", dead);
        npcs.add("top", top);
        root.add("npcs", npcs);

        // ===== Ticker + Nacht-Bilanz =====
        root.add("events", EventTicker.toJson());
        JsonObject summary = NightSummary.getLastSummary();
        root.add("night_summary", summary != null ? summary.deepCopy() : null);
        return root;
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        lastWritten = null;
        lastWriteMs = 0;
    }
}
