package com.chaosstream;

import com.chaosstream.bridge.Bridge;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;

/**
 * Liest Stream-Statistiken aus JSON-Dateien.
 * Unterstützt zwei Formate:
 * 1. chaos-input.json (neu) - von Visualizer geschrieben
 * 2. stream-stats-input.json (legacy) - von Streamerbot geschrieben
 */
public class StreamStatsReader {
    private static final Logger LOGGER = LoggerFactory.getLogger("StreamStatsReader");
    private static final String STATS_FILE = "stream-stats-input.json";
    private static final String CHAOS_INPUT_FILE = "chaos-input.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // Maximales Alter der Stats in Millisekunden (5 Minuten)
    private static final long MAX_STATS_AGE_MS = 5 * 60 * 1000;


    private StreamStatsReader() {}

    public static StreamStatsReader getInstance() {
        return GameContext.get(StreamStatsReader.class, StreamStatsReader::new);
    }

    /**
     * Datenklasse für Stream-Statistiken
     */
    public static class StreamStats {
        // Feste Werte (werden immer addiert)
        public double streamDurationHours = 0;      // Stream-Dauer in Stunden
        public int viewerCount = 0;                  // Aktuelle Zuschauerzahl
        public double chatMessagesPerMinute = 0;     // Chat-Nachrichten pro Minute

        // Volatile Werte (Würfel entscheidet: +/-/×)
        public int newLikes = 0;                     // Neue Likes seit letztem Check
        public int newSubs = 0;                      // Neue Subscriber
        public double donationsEuros = 0;            // Spenden in Euro

        // Live-Chaos vom Visualizer-ChaosCounter (0 wenn nicht vorhanden).
        // Der naechtliche Chaos-Check nutzt diese Werte NICHT - sie sind rein
        // informativ (Overlay / kuenftige Live-Features).
        public double chaosLevel = 0;                 // ungedeckelter Live-Chaos-Wert
        public int chaosDisplay = 0;                  // gerundeter Anzeigewert
        public int chaosTier = 0;                     // 1..4 (0 = kein Chaos-Counter aktiv)
        public String chaosTierName = "";            // Tier-Bezeichnung
        public int chaosStreak = 0;                   // Combo-Zaehler
        public int chaosEffectLevel = 0;              // 0..5

        // Metadaten
        public long timestamp = 0;                   // Zeitstempel der Daten
        public String platform = "unknown";          // Plattform (twitch, youtube, etc.)
        public String streamer = "unknown";          // Streamer-Name

        public boolean hasLiveChaos() {
            return chaosTier > 0;
        }

        @Override
        public String toString() {
            return String.format(
                "StreamStats[duration=%.1fh, viewers=%d, chat=%.1f/min, likes=%d, subs=%d, donations=%.2f€, liveChaos=%d(T%d)]",
                streamDurationHours, viewerCount, chatMessagesPerMinute,
                newLikes, newSubs, donationsEuros, chaosDisplay, chaosTier
            );
        }
    }

    /**
     * Liest Stream-Stats. Versucht zuerst chaos-input.json (neues Format),
     * dann stream-stats-input.json (Legacy-Format).
     *
     * @return StreamStats-Objekt oder null wenn keine Datei gefunden
     */
    public StreamStats readStats() {
        // Zuerst neues Format versuchen
        StreamStats stats = readChaosInputStats();
        if (stats != null) {
            return stats;
        }

        // Fallback auf Legacy-Format
        return readLegacyStats();
    }

    /**
     * Liest chaos-input.json (neues flaches Format von Visualizer).
     * Format:
     * {
     *   "duration_hours": 1.5,
     *   "viewers": 42,
     *   "chat_speed": 3.5,
     *   "likes": 15,
     *   "subs": 2,
     *   "donations_euros": 5.00,
     *   "timestamp": "2026-01-17T15:30:00"
     * }
     *
     * @return StreamStats oder null
     */
    public StreamStats readChaosInputStats() {
        File file = new File(CHAOS_INPUT_FILE);

        // MP6: per Bridge gepushter Stand, wenn er neuer ist als die Datei
        JsonObject pushed = Bridge.chaosInput();
        boolean usePush = pushed != null && (!file.exists() || Bridge.chaosInputAt() >= file.lastModified());

        if (!usePush && !file.exists()) {
            return null;
        }

        try {
            JsonObject root = pushed;
            if (!usePush) {
                try (FileReader reader = new FileReader(file)) {
                    root = GSON.fromJson(reader, JsonObject.class);
                }
            }

            if (root == null) {
                LOGGER.warn("chaos-input.json ist leer oder ungueltig");
                return null;
            }

            StreamStats stats = new StreamStats();

            // Flache Felder direkt mappen
            if (root.has("duration_hours")) {
                stats.streamDurationHours = root.get("duration_hours").getAsDouble();
            }
            if (root.has("viewers")) {
                stats.viewerCount = root.get("viewers").getAsInt();
            }
            if (root.has("chat_speed")) {
                stats.chatMessagesPerMinute = root.get("chat_speed").getAsDouble();
            }
            if (root.has("likes")) {
                stats.newLikes = root.get("likes").getAsInt();
            }
            if (root.has("subs")) {
                stats.newSubs = root.get("subs").getAsInt();
            }
            if (root.has("donations_euros")) {
                stats.donationsEuros = root.get("donations_euros").getAsDouble();
            }

            // Live-Chaos vom Visualizer-ChaosCounter (optional, rein informativ)
            if (root.has("chaos_level")) {
                stats.chaosLevel = root.get("chaos_level").getAsDouble();
            }
            if (root.has("chaos_display")) {
                stats.chaosDisplay = root.get("chaos_display").getAsInt();
            }
            if (root.has("chaos_tier")) {
                stats.chaosTier = root.get("chaos_tier").getAsInt();
            }
            if (root.has("chaos_tier_name")) {
                stats.chaosTierName = root.get("chaos_tier_name").getAsString();
            }
            if (root.has("chaos_streak")) {
                stats.chaosStreak = root.get("chaos_streak").getAsInt();
            }
            if (root.has("chaos_effect_level")) {
                stats.chaosEffectLevel = root.get("chaos_effect_level").getAsInt();
            }

            // Timestamp (ISO-String oder Unix-Timestamp)
            if (root.has("timestamp")) {
                try {
                    // Versuche als Long (Unix-Timestamp)
                    stats.timestamp = root.get("timestamp").getAsLong();
                } catch (Exception e) {
                    // ISO-String -> aktuelle Zeit als Fallback
                    stats.timestamp = System.currentTimeMillis();
                }
            } else {
                stats.timestamp = System.currentTimeMillis();
            }

            stats.platform = "visualizer";
            stats.streamer = "stream";

            LOGGER.info("chaos-input.json geladen: {}", stats);
            return stats;

        } catch (Exception e) {
            LOGGER.error("Fehler beim Lesen von chaos-input.json", e);
            return null;
        }
    }

    /**
     * Liest stream-stats-input.json (Legacy-Format von Streamerbot).
     *
     * @return StreamStats oder null
     */
    public StreamStats readLegacyStats() {
        File file = new File(STATS_FILE);

        if (!file.exists()) {
            LOGGER.warn("Stream-Stats-Datei nicht gefunden: {}", STATS_FILE);
            return null;
        }

        try (FileReader reader = new FileReader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);

            if (root == null) {
                LOGGER.error("JSON-Datei ist leer oder ungueltig");
                return null;
            }

            StreamStats stats = new StreamStats();

            // Timestamp
            if (root.has("timestamp")) {
                stats.timestamp = root.get("timestamp").getAsLong();
            } else {
                stats.timestamp = System.currentTimeMillis();
            }

            // Stream-Daten (feste Werte)
            if (root.has("stream")) {
                JsonObject stream = root.getAsJsonObject("stream");

                if (stream.has("duration_hours")) {
                    stats.streamDurationHours = stream.get("duration_hours").getAsDouble();
                }
                if (stream.has("viewers")) {
                    stats.viewerCount = stream.get("viewers").getAsInt();
                }
                if (stream.has("chat_messages_per_minute")) {
                    stats.chatMessagesPerMinute = stream.get("chat_messages_per_minute").getAsDouble();
                }
            }

            // Volatile Daten (Wuerfel-Werte)
            if (root.has("volatile")) {
                JsonObject volatile_ = root.getAsJsonObject("volatile");

                if (volatile_.has("new_likes")) {
                    stats.newLikes = volatile_.get("new_likes").getAsInt();
                }
                if (volatile_.has("new_subs")) {
                    stats.newSubs = volatile_.get("new_subs").getAsInt();
                }
                if (volatile_.has("donations_euros")) {
                    stats.donationsEuros = volatile_.get("donations_euros").getAsDouble();
                }
            }

            // Metadaten
            if (root.has("meta")) {
                JsonObject meta = root.getAsJsonObject("meta");

                if (meta.has("platform")) {
                    stats.platform = meta.get("platform").getAsString();
                }
                if (meta.has("streamer")) {
                    stats.streamer = meta.get("streamer").getAsString();
                }
            }

            LOGGER.info("Legacy Stream-Stats geladen: {}", stats);
            return stats;

        } catch (Exception e) {
            LOGGER.error("Fehler beim Lesen der Stream-Stats", e);
            return null;
        }
    }

    /**
     * Erstellt Test-Stats für Offline-Testing.
     * REDUZIERTE Werte für besseres Anfangs-Balancing.
     *
     * @return StreamStats mit niedrigen Anfangswerten
     */
    public StreamStats createTestStats() {
        StreamStats stats = new StreamStats();

        // REDUZIERTE Werte für Tag 1 Balance
        stats.streamDurationHours = 1.0;   // 10 Punkte
        stats.viewerCount = 10;             // 10 Punkte
        stats.chatMessagesPerMinute = 2.0;  // 20 Punkte
        stats.newLikes = 10;                // 20 Punkte
        stats.newSubs = 0;                  // 0 Punkte
        stats.donationsEuros = 0.0;         // 0 Punkte
        stats.timestamp = System.currentTimeMillis();
        stats.platform = "test";
        stats.streamer = "TestStreamer";
        // = ~40-60 Chaos ohne NPCs (Tier 1-2)

        LOGGER.info("Test-Stats erstellt: {}", stats);
        return stats;
    }

    /**
     * Erstellt High-Chaos Test-Stats.
     *
     * @return StreamStats mit hohen Werten
     */
    public StreamStats createHighChaosTestStats() {
        StreamStats stats = new StreamStats();

        stats.streamDurationHours = 5.0;
        stats.viewerCount = 100;
        stats.chatMessagesPerMinute = 20.0;
        stats.newLikes = 500;
        stats.newSubs = 10;
        stats.donationsEuros = 100.0;
        stats.timestamp = System.currentTimeMillis();
        stats.platform = "test";
        stats.streamer = "TestStreamer";

        return stats;
    }

    /**
     * Erstellt Low-Chaos Test-Stats.
     *
     * @return StreamStats mit niedrigen Werten
     */
    public StreamStats createLowChaosTestStats() {
        StreamStats stats = new StreamStats();

        stats.streamDurationHours = 0.5;
        stats.viewerCount = 5;
        stats.chatMessagesPerMinute = 1.0;
        stats.newLikes = 5;
        stats.newSubs = 0;
        stats.donationsEuros = 0.0;
        stats.timestamp = System.currentTimeMillis();
        stats.platform = "test";
        stats.streamer = "TestStreamer";

        return stats;
    }

    /**
     * Prüft ob die Stats noch aktuell sind (nicht älter als 5 Minuten).
     *
     * @param stats Die zu prüfenden Stats
     * @return true wenn Stats aktuell sind
     */
    public boolean isStatsValid(StreamStats stats) {
        if (stats == null) return false;

        long age = System.currentTimeMillis() - stats.timestamp;
        boolean valid = age <= MAX_STATS_AGE_MS;

        if (!valid) {
            LOGGER.warn("Stream-Stats sind veraltet (Alter: {} Minuten)", age / 60000);
        }

        return valid;
    }

    /**
     * Prueft ob eine Stats-Datei existiert (chaos-input.json oder stream-stats-input.json).
     *
     * @return true wenn mindestens eine Datei existiert
     */
    public boolean hasStatsFile() {
        return new File(CHAOS_INPUT_FILE).exists() || new File(STATS_FILE).exists();
    }

    /**
     * Prueft ob chaos-input.json existiert (neues Format).
     *
     * @return true wenn chaos-input.json existiert
     */
    public boolean hasChaosInputFile() {
        return new File(CHAOS_INPUT_FILE).exists();
    }
}
