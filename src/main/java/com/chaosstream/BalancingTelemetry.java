package com.chaosstream;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Balancing-Telemetrie (MG1): eine JSON-Zeile pro Nacht in {@code balancing-log.jsonl}
 * (Server-Arbeitsverzeichnis). Grundlage, um Schwierigkeit sachlich nachzujustieren.
 *
 * Erfasst wird zwischen Nachtbeginn und Wellenende (FINISHED) bzw. spätestens Tagesbeginn.
 * Nur Server-Thread (wird vom NightDirector getickt).
 */
public final class BalancingTelemetry {
    private static final Logger LOGGER = LoggerFactory.getLogger("BalancingTelemetry");
    private static final Path LOG_FILE = Path.of("balancing-log.jsonl");
    private static final Gson GSON = new Gson();

    // === Nacht-Daten ===
    private boolean recording = false;
    private boolean written = false;
    private long nightStartTick;
    private int dayNumber;
    private int sessionNight;
    private int chaos = -1;
    private int baseTier = -1;
    private String theme = NightTheme.NONE.name();
    private boolean warmupCap;
    private boolean comeback;
    private int npcCountStart;
    private int coreStart;
    private int coreMin;
    private int coreMax;
    private int maxWaveReached;
    private JsonArray coreHpPerWave = new JsonArray();

    /**
     * Startet die Aufzeichnung einer neuen Nacht.
     */
    public void startNight(long worldTick, int dayNumber, int sessionNight, NightTheme theme,
                           boolean warmupCap, boolean comeback, int npcCount, int coreHp, int coreMaxHp) {
        this.recording = true;
        this.written = false;
        this.nightStartTick = worldTick;
        this.dayNumber = dayNumber;
        this.sessionNight = sessionNight;
        this.theme = theme.name();
        this.warmupCap = warmupCap;
        this.comeback = comeback;
        this.npcCountStart = npcCount;
        this.coreStart = coreHp;
        this.coreMin = coreHp;
        this.coreMax = coreMaxHp;
        this.chaos = -1;
        this.baseTier = -1;
        this.maxWaveReached = 0;
        this.coreHpPerWave = new JsonArray();
        NightLogSummary.resetNightCounters();
    }

    /** Merkt das Chaos der Nacht (nach Chaos-Check). */
    public void setChaos(int chaosLevel) {
        if (!recording) return;
        this.chaos = chaosLevel;
        this.baseTier = WaveManager.getTierFromChaos(chaosLevel);
    }

    /** Aktualisiert das Core-HP-Minimum (jeden Tick aufrufbar). */
    public void trackCoreHp(int coreHp) {
        if (!recording) return;
        if (coreHp < coreMin) coreMin = coreHp;
    }

    /** Neue Welle erreicht: Core-HP zu Wellenbeginn festhalten. */
    public void onWaveReached(int waveNumber, int coreHp) {
        if (!recording || waveNumber <= maxWaveReached) return;
        maxWaveReached = waveNumber;
        JsonObject entry = new JsonObject();
        entry.addProperty("wave", waveNumber);
        entry.addProperty("core_hp", coreHp);
        coreHpPerWave.add(entry);
    }

    public boolean isRecording() {
        return recording;
    }

    public boolean isWritten() {
        return written;
    }

    public int getCoreLost() {
        return Math.max(0, coreStart - coreMin);
    }

    public int getCoreMax() {
        return coreMax;
    }

    public int getNpcCountStart() {
        return npcCountStart;
    }

    /**
     * Schreibt die Zeile der aktuellen Nacht (einmal pro Nacht).
     *
     * @param worldTick    aktueller Welt-Tick
     * @param finished     true wenn die Wellen regulär beendet wurden (FINISHED)
     * @param coreHpEnd    Core-HP zum Schreibzeitpunkt
     * @param gameOver     Core zerstört
     * @param fallbackChaos Chaos, falls keins gemerkt wurde
     */
    public void writeNight(long worldTick, boolean finished, int coreHpEnd, boolean gameOver, int fallbackChaos) {
        if (!recording || written) return;
        written = true;
        trackCoreHp(coreHpEnd);
        if (chaos < 0) setChaos(fallbackChaos);

        long durationTicks = Math.max(0, worldTick - nightStartTick);

        JsonObject line = new JsonObject();
        line.addProperty("timestamp", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        line.addProperty("day", dayNumber);
        line.addProperty("session_night", sessionNight);
        line.addProperty("chaos", chaos);
        line.addProperty("base_tier", baseTier);
        line.addProperty("theme", theme);
        line.addProperty("warmup_cap", warmupCap);
        line.addProperty("comeback", comeback);
        line.addProperty("spawns_total", NightLogSummary.getNightSpawns());
        line.addProperty("enemy_spawns", NightLogSummary.getNightEnemySpawns());
        line.addProperty("mob_kills", NightLogSummary.getNightKills());
        line.addProperty("core_hp_start", coreStart);
        line.addProperty("core_hp_min", coreMin);
        line.addProperty("core_hp_end", coreHpEnd);
        line.addProperty("core_hp_max", coreMax);
        line.add("core_hp_per_wave", coreHpPerWave);
        line.addProperty("npc_count_start", npcCountStart);
        line.addProperty("npc_deaths", NightLogSummary.getNightNpcDeaths());
        line.addProperty("waves_reached", maxWaveReached);
        line.addProperty("waves_finished", finished);
        line.addProperty("duration_ticks", durationTicks);
        line.addProperty("duration_seconds", durationTicks / 20.0);
        line.addProperty("boss", maxWaveReached >= 5);
        line.addProperty("game_over", gameOver);

        // Eine Zeile per Append: kleiner Einzel-Write, praktisch atomar
        try {
            Files.writeString(LOG_FILE, GSON.toJson(line) + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
            LOGGER.info("Balancing-Telemetrie geschrieben: Tag {}, Chaos {}, Wellen {}, Core {}/{}→{}",
                dayNumber, chaos, maxWaveReached, coreStart, coreMax, coreHpEnd);
        } catch (IOException e) {
            LOGGER.error("Balancing-Telemetrie konnte nicht geschrieben werden: {}", e.getMessage());
        }
    }

    /** Beendet die Aufzeichnung (nach Tagesbeginn). */
    public void stopRecording() {
        recording = false;
    }
}
