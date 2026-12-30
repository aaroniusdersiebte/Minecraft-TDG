package com.chaosstream.bridge;

import com.chaosstream.util.DataFiles;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class BridgeTest {
    @TempDir
    File dir;

    private final List<JsonObject> commands = new CopyOnWriteArrayList<>();
    private JsonObject config;

    @BeforeEach
    void start() throws Exception {
        // Port 0 = freier Port
        Files.writeString(new File(dir, Bridge.CONFIG_FILE).toPath(), "{\"port\":0}");
        Files.writeString(new File(dir, "pending-levelups.json").toPath(), "{\"pending_levelups\":[]}");
        Bridge.start(dir, commands::add);
        assertTrue(Bridge.port() > 0);
        config = JsonParser.parseString(Files.readString(new File(dir, Bridge.CONFIG_FILE).toPath())).getAsJsonObject();
    }

    @AfterEach
    void stop() {
        Bridge.stop();
    }

    private static final class Client implements WebSocket.Listener {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final StringBuilder part = new StringBuilder();
        WebSocket socket;

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                messages.add(part.toString());
                part.setLength(0);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            messages.add("closed");
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            messages.add("closed");
        }

        JsonObject next() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            assertNotNull(message, "keine Nachricht");
            assertNotEquals("closed", message);
            return JsonParser.parseString(message).getAsJsonObject();
        }

        void send(String text) {
            socket.sendText(text, true).join();
        }
    }

    private Client connect(String token) {
        Client client = new Client();
        client.socket = HttpClient.newHttpClient().newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .buildAsync(URI.create("ws://127.0.0.1:" + Bridge.port()), client).join();
        client.send("{\"type\":\"auth\",\"token\":\"" + token + "\"}");
        return client;
    }

    private String token(String key) {
        return config.get(key).getAsString();
    }

    @Test
    void generatesTokens() {
        assertEquals(48, token("token").length());
        assertNotEquals(token("token"), token("overlay_token"));
    }

    @Test
    void wrongTokenIsClosed() throws Exception {
        Client client = connect("falsch");
        assertEquals("closed", client.messages.poll(5, TimeUnit.SECONDS));
    }

    @Test
    void fullClientGetsSnapshotPushAndAck() throws Exception {
        Client client = connect(token("token"));
        assertEquals("full", client.next().get("role").getAsString());
        assertEquals("levelups", client.next().get("type").getAsString());

        DataFiles.writeAsync(new File("command-results.json"), "{\"results\":[]}");
        assertEquals("results", client.next().get("type").getAsString());

        client.send("{\"type\":\"command\",\"data\":{\"command\":\"add_chaos\",\"command_id\":\"1_001\"}}");
        JsonObject ack = client.next();
        assertTrue(ack.get("accepted").getAsBoolean());
        assertEquals("1_001", ack.get("command_id").getAsString());
        assertEquals("add_chaos", commands.get(0).get("command").getAsString());

        Bridge.stopAccepting();
        client.send("{\"type\":\"command\",\"data\":{\"command\":\"add_chaos\",\"command_id\":\"1_002\"}}");
        assertFalse(client.next().get("accepted").getAsBoolean());
        assertEquals(1, commands.size());
        DataFiles.flush();
        new File("command-results.json").delete();
    }

    @Test
    void overlayMayOnlyReadOverlayState() throws Exception {
        Client overlay = connect(token("overlay_token"));
        assertEquals("overlay", overlay.next().get("role").getAsString());
        overlay.send("{\"type\":\"command\",\"data\":{\"command\":\"reset_chaos\",\"command_id\":\"2_001\"}}");
        // Weder Level-Ups noch Ack – nur der Overlay-Stand
        Bridge.publish("command-results.json", "{}");
        Bridge.publish("overlay-state.json", "{\"version\":1}");
        assertEquals("overlay", overlay.next().get("type").getAsString());
        assertTrue(commands.isEmpty());
    }

    @Test
    void chaosInputAndLargeMessages() throws Exception {
        Client client = connect(token("token"));
        client.next();
        client.next();
        client.send("{\"type\":\"chaos_input\",\"data\":{\"viewers\":7,\"pad\":\"" + "x".repeat(1000) + "\"}}");
        Bridge.publish("viewer-npcs.json", "{\"pad\":\"" + "y".repeat(70_000) + "\"}");
        assertEquals("viewer_npcs", client.next().get("type").getAsString());
        for (int i = 0; i < 50 && Bridge.chaosInput() == null; i++) Thread.sleep(20);
        assertEquals(7, Bridge.chaosInput().get("viewers").getAsInt());
        assertTrue(Bridge.chaosInputAt() > 0);
    }

    @Test
    void dedupeSurvivesRestart() {
        File file = new File(dir, "seen.json");
        CommandDedupe first = new CommandDedupe(file);
        assertTrue(first.markIfNew("a", 1000));
        assertFalse(first.markIfNew("a", 2000));
        DataFiles.flush();
        assertFalse(new CommandDedupe(file).markIfNew("a", 3000));
        assertTrue(new CommandDedupe(file).markIfNew("a", 1000 + 11 * 60 * 1000));
        DataFiles.flush();
    }
}
