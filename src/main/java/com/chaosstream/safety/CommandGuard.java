package com.chaosstream.safety;

import com.google.gson.JsonObject;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MS2: Klemmt Parameter von Zuschauer-Commands auf sichere Werte und erzwingt einen globalen
 * Cooldown je Command-Typ – unabhängig davon, was Visualizer/Streamerbot schicken.
 *
 * <p>Thread-sicher (läuft auf dem Server-Thread).</p>
 */
public final class CommandGuard {

    private final Map<String, Long> lastExecution = new ConcurrentHashMap<>();

    /**
     * Klemmt die Zahlenfelder des Commands in-place.
     *
     * @param command Command-Name (klein geschrieben)
     * @param data    JSON des Commands (wird verändert)
     * @param cfg     Klemmwerte
     */
    public static void clamp(String command, JsonObject data, StreamSafetyConfig cfg) {
        switch (command) {
            case "spawn_tnt" -> {
                clampField(data, "count", 3, 1, Math.max(1, cfg.maxTntCount));
                clampField(data, "fuse", 80, cfg.minTntFuseTicks, cfg.maxTntFuseTicks);
            }
            case "random_teleport" -> clampField(data, "radius", 150, cfg.minTeleportRadius, cfg.maxTeleportRadius);
            case "give_buff" -> {
                clampField(data, "duration", 60, 1, cfg.maxBuffDurationSeconds);
                clampField(data, "amplifier", 0, 0, cfg.maxBuffAmplifier);
            }
            case "add_chaos" -> clampField(data, "amount", 10, -cfg.maxChaosPerCommand, cfg.maxChaosPerCommand);
            case "stream_event" -> { // MZ7
                clampField(data, "count", 1, 1, 100);
                clampField(data, "viewers", 1, 1, 100_000);
            }
            default -> {
                // keine Zahlenfelder
            }
        }
    }

    /** @return true = per Konfig abgeschaltet (z. B. {@code max_tnt_count: 0}), Command abweisen */
    public static boolean isDisabled(String command, StreamSafetyConfig cfg) {
        return "spawn_tnt".equals(command) && cfg.maxTntCount <= 0;
    }

    /**
     * Prüft und belegt den globalen Cooldown.
     *
     * @param command Command-Name (klein)
     * @param nowMs   aktuelle Zeit in ms
     * @param cfg     Cooldown-Tabelle
     * @return verbleibende Sekunden (> 0 = gesperrt), 0 = frei (Cooldown wurde gesetzt)
     */
    public synchronized int tryAcquire(String command, long nowMs, StreamSafetyConfig cfg) {
        Integer seconds = cfg.cooldownSeconds.get(command);
        if (seconds == null || seconds <= 0) return 0;
        Long last = lastExecution.get(command);
        long cooldownMs = seconds * 1000L;
        if (last != null && nowMs - last < cooldownMs) {
            return (int) Math.ceil((cooldownMs - (nowMs - last)) / 1000.0);
        }
        lastExecution.put(command, nowMs);
        return 0;
    }

    /** Setzt alle Cooldowns zurück (z. B. nach /chaos panic). */
    public void reset() {
        lastExecution.clear();
    }

    private static void clampField(JsonObject data, String key, int def, int min, int max) {
        int value = def;
        if (data.has(key) && data.get(key).isJsonPrimitive()) {
            try {
                value = data.get(key).getAsInt();
            } catch (Exception ignored) {
                value = def; // z. B. "abc" oder 1e99
            }
        }
        data.addProperty(key, Math.max(min, Math.min(max, value)));
    }
}
