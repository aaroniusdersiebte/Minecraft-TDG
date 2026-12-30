package com.chaosstream.bridge;

import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Lokale WebSocket-Bridge (MP6): Commands kommen als Nachricht, Ergebnisse / Level-Ups /
 * NPC-Liste / Expeditions-Events / Overlay-State gehen als Push raus. Die Dateibrücke bleibt
 * als Fallback bestehen; gepusht wird exakt der Inhalt der jeweiligen Austauschdatei.
 *
 * <p>Konfiguration {@code chaos-bridge.json} im Server-Root (wird mit Zufalls-Tokens angelegt):
 * {@code enabled, port, token} (voll) und {@code overlay_token} (nur overlay-state lesen).</p>
 *
 * <pre>
 * Client → Mod: {"type":"auth","token":"…"}  (erste Nachricht)
 *               {"type":"command","data":{"command":"…","command_id":"…",…}}
 *               {"type":"chaos_input","data":{…}}
 * Mod → Client: {"type":"hello","role":"full|overlay","protocol":1}
 *               {"type":"ack","command_id":"…","accepted":true}
 *               {"type":"results|levelups|viewer_npcs|expeditions|overlay","data":{…}}
 * </pre>
 */
public final class Bridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String CONFIG_FILE = "chaos-bridge.json";
    private static final int DEFAULT_PORT = 25580;
    private static final int PROTOCOL_VERSION = 1;
    private static final int AUTH_TIMEOUT_MS = 5000;
    private static final String ROLE_FULL = "full";
    private static final String ROLE_OVERLAY = "overlay";

    /** Austauschdatei → Nachrichtentyp */
    private static final Map<String, String> CHANNELS = new LinkedHashMap<>();
    static {
        CHANNELS.put("command-results.json", "results");
        CHANNELS.put("pending-levelups.json", "levelups");
        CHANNELS.put("viewer-npcs.json", "viewer_npcs");
        CHANNELS.put("expedition-events.json", "expeditions");
        CHANNELS.put("overlay-state.json", "overlay");
    }

    // Zuletzt veröffentlichter Stand je Typ (Lock: SNAPSHOTS)
    private static final Map<String, String> SNAPSHOTS = new LinkedHashMap<>();

    private static volatile WsServer server;
    private static volatile boolean accepting;
    private static File rootDir;
    private static String token;
    private static String overlayToken;
    private static Consumer<JsonObject> commandSink;

    private static volatile JsonObject chaosInput;
    private static volatile long chaosInputAt;

    private Bridge() {
    }

    /**
     * Startet die Bridge (Server-Start). Fehler sind nicht fatal – die Dateibrücke läuft weiter.
     *
     * @param root Server-Verzeichnis (Konfiguration + Austauschdateien)
     * @param sink führt einen Command aus (FileWatcher.dispatch)
     */
    public static synchronized void start(File root, Consumer<JsonObject> sink) {
        stop();
        rootDir = root;
        commandSink = sink;
        try {
            JsonObject config = loadConfig(new File(root, CONFIG_FILE));
            if (!config.get("enabled").getAsBoolean()) {
                LOGGER.info("Bridge deaktiviert ({})", CONFIG_FILE);
                return;
            }
            token = config.get("token").getAsString();
            overlayToken = config.get("overlay_token").getAsString();
            WsServer ws = new WsServer(Bridge::onMessage, AUTH_TIMEOUT_MS);
            ws.start(config.get("port").getAsInt());
            server = ws;
            accepting = true;
            DataFiles.setExchangeListener(Bridge::publish);
            LOGGER.info("Bridge aktiv: ws://127.0.0.1:{} (Token in {})", ws.port(), CONFIG_FILE);
        } catch (Exception e) {
            LOGGER.warn("Bridge nicht gestartet, nur Dateibrücke aktiv: {}", e.getMessage());
        }
    }

    /** Server-Stop, erster Schritt: keine Commands mehr annehmen (Push läuft weiter). */
    public static void stopAccepting() {
        accepting = false;
    }

    public static synchronized void stop() {
        accepting = false;
        DataFiles.setExchangeListener(null);
        WsServer ws = server;
        server = null;
        if (ws != null) ws.stop();
        synchronized (SNAPSHOTS) {
            SNAPSHOTS.clear();
        }
        chaosInput = null;
        chaosInputAt = 0;
    }

    /** @return Port oder -1, wenn die Bridge nicht läuft */
    public static int port() {
        WsServer ws = server;
        return ws == null ? -1 : ws.port();
    }

    /** @return Anzahl angemeldeter Clients mit Vollzugriff (= Visualizer) */
    public static int fullClients() {
        WsServer ws = server;
        if (ws == null) return 0;
        return (int) ws.connections().stream().filter(c -> ROLE_FULL.equals(c.role())).count();
    }

    /** @return Zugangsdaten fürs Overlay (nur Lesen) für overlay-state.json, null wenn aus */
    public static JsonObject overlayAccess() {
        WsServer ws = server;
        if (ws == null) return null;
        JsonObject json = new JsonObject();
        json.addProperty("port", ws.port());
        json.addProperty("token", overlayToken);
        return json;
    }

    /** @return zuletzt gepushtes chaos-input oder null */
    public static JsonObject chaosInput() {
        return chaosInput;
    }

    /** @return Empfangszeit des letzten chaos_input (ms), 0 = nie */
    public static long chaosInputAt() {
        return chaosInputAt;
    }

    /** Neuer Inhalt einer Austauschdatei (beliebiger Thread, blockiert nicht). */
    static void publish(String fileName, String content) {
        String type = CHANNELS.get(fileName);
        WsServer ws = server;
        if (type == null || ws == null) return;
        String message = envelope(type, content);
        synchronized (SNAPSHOTS) {
            SNAPSHOTS.put(type, message);
            for (WsServer.Connection c : ws.connections()) {
                if (mayReceive(c.role(), type)) c.send(type, message);
            }
        }
    }

    private static String envelope(String type, String content) {
        return "{\"type\":\"" + type + "\",\"data\":" + content + "}";
    }

    private static boolean mayReceive(String role, String type) {
        return ROLE_FULL.equals(role) || (ROLE_OVERLAY.equals(role) && "overlay".equals(type));
    }

    private static void onMessage(WsServer.Connection connection, String text) {
        JsonObject message;
        String type;
        try {
            message = JsonParser.parseString(text).getAsJsonObject();
            type = message.get("type").getAsString();
        } catch (RuntimeException e) {
            LOGGER.debug("Bridge: ungültige Nachricht");
            connection.closeAfterFlush();
            return;
        }

        if (connection.role() == null) {
            authenticate(connection, type, message);
            return;
        }
        if (!ROLE_FULL.equals(connection.role()) || !message.has("data") || !message.get("data").isJsonObject()) {
            return; // Overlay-Rolle ist reiner Leser
        }
        JsonObject data = message.getAsJsonObject("data");
        switch (type) {
            case "command" -> receiveCommand(connection, data);
            case "chaos_input" -> {
                chaosInput = data;
                chaosInputAt = System.currentTimeMillis();
            }
            default -> LOGGER.debug("Bridge: unbekannter Typ {}", type);
        }
    }

    private static void authenticate(WsServer.Connection connection, String type, JsonObject message) {
        String given = "auth".equals(type) && message.has("token") && message.get("token").isJsonPrimitive()
            ? message.get("token").getAsString() : null;
        String role = null;
        // Vollzugriff nie für Browser (Origin-Header)
        if (matches(given, token) && !connection.hasOrigin()) role = ROLE_FULL;
        else if (matches(given, overlayToken)) role = ROLE_OVERLAY;
        if (role == null) {
            LOGGER.warn("Bridge: Anmeldung abgelehnt");
            connection.closeAfterFlush();
            return;
        }
        // Platte außerhalb des Locks lesen: publish() kommt auch vom Server-Thread und darf nicht warten
        Map<String, String> disk = new LinkedHashMap<>();
        for (Map.Entry<String, String> channel : CHANNELS.entrySet()) {
            String channelType = channel.getValue();
            boolean cached;
            synchronized (SNAPSHOTS) {
                cached = SNAPSHOTS.containsKey(channelType);
            }
            if (cached || !mayReceive(role, channelType)) continue;
            String snapshot = fromDisk(channel.getKey(), channelType);
            if (snapshot != null) disk.put(channelType, snapshot);
        }
        synchronized (SNAPSHOTS) {
            connection.authenticated(role);
            connection.send(null, "{\"type\":\"hello\",\"role\":\"" + role + "\",\"protocol\":" + PROTOCOL_VERSION + "}");
            for (String channelType : CHANNELS.values()) {
                if (!mayReceive(role, channelType)) continue;
                // Inzwischen Veröffentlichtes ist neuer als der Stand von der Platte
                String snapshot = SNAPSHOTS.getOrDefault(channelType, disk.get(channelType));
                if (snapshot != null) connection.send(channelType, snapshot);
            }
        }
        LOGGER.info("Bridge: Client verbunden ({})", role);
    }

    private static String fromDisk(String fileName, String type) {
        File file = new File(rootDir, fileName);
        if (!DataFiles.exists(file)) return null;
        try (Reader reader = DataFiles.reader(file)) {
            return envelope(type, JsonParser.parseReader(reader).toString());
        } catch (Exception e) {
            LOGGER.debug("Bridge: {} nicht lesbar: {}", fileName, e.getMessage());
            return null;
        }
    }

    private static void receiveCommand(WsServer.Connection connection, JsonObject data) {
        String commandId = data.has("command_id") && data.get("command_id").isJsonPrimitive()
            ? data.get("command_id").getAsString() : null;
        // Ohne ID weder Bestätigung noch Duplikat-Schutz → nicht ausführen
        if (commandId == null || commandId.isEmpty()) return;
        boolean valid = data.has("command") && data.get("command").isJsonPrimitive();
        boolean accepted = valid && accepting;
        if (accepted) {
            try {
                commandSink.accept(data);
            } catch (Exception e) {
                LOGGER.error("Bridge: Command {} fehlgeschlagen", data.get("command").getAsString(), e);
            }
        }
        JsonObject ack = new JsonObject();
        ack.addProperty("type", "ack");
        ack.addProperty("command_id", commandId);
        ack.addProperty("accepted", accepted);
        connection.send(null, ack.toString());
    }

    private static boolean matches(String given, String expected) {
        return given != null && expected != null && !expected.isEmpty()
            && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
    }

    /** Liest die Konfiguration; fehlende Felder (inkl. Tokens) werden ergänzt und gespeichert. */
    private static JsonObject loadConfig(File file) throws IOException {
        JsonObject config = new JsonObject();
        if (DataFiles.exists(file)) {
            try (Reader reader = DataFiles.reader(file)) {
                config = JsonParser.parseReader(reader).getAsJsonObject();
            } catch (RuntimeException e) {
                LOGGER.warn("{} ungültig, wird neu angelegt", file.getName());
            }
        }
        boolean changed = false;
        if (!config.has("enabled")) {
            config.addProperty("enabled", true);
            changed = true;
        }
        if (!config.has("port")) {
            config.addProperty("port", DEFAULT_PORT);
            changed = true;
        }
        for (String key : new String[] {"token", "overlay_token"}) {
            if (!config.has(key) || config.get(key).getAsString().length() < 16) {
                config.addProperty(key, newToken());
                changed = true;
            }
        }
        if (changed) DataFiles.writeAtomic(file, GSON.toJson(config));
        return config;
    }

    private static String newToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
