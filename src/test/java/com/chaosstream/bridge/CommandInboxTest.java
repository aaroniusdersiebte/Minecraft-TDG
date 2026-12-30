package com.chaosstream.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandInboxTest {
    @TempDir
    Path dir;

    private final List<String> executed = new ArrayList<>();

    private CommandInbox inbox() {
        return new CommandInbox(dir.toFile(), json -> executed.add(json.get("command").getAsString()));
    }

    private Path write(String name, String content) throws Exception {
        return Files.writeString(dir.resolve(name), content);
    }

    @Test
    void verarbeitetInNamensreihenfolgeUndLoescht() throws Exception {
        write("2_b.json", "{\"command\":\"b\"}");
        write("1_a.json", "{\"command\":\"a\"}");
        write("3_c.json.tmp", "{\"command\":\"c\"}");

        assertFalse(inbox().scan(0, () -> true));

        assertEquals(List.of("a", "b"), executed);
        assertEquals(List.of("3_c.json.tmp"), List.of(dir.toFile().list()));
    }

    @Test
    void halbeDateiWirdSpaeterGelesen() throws Exception {
        CommandInbox inbox = inbox();
        Path file = write("1.json", "{\"command\":");

        assertTrue(inbox.scan(0, () -> true));
        Files.writeString(file, "{\"command\":\"a\"}");
        assertFalse(inbox.scan(100, () -> true));

        assertEquals(List.of("a"), executed);
    }

    @Test
    void kaputteDateiLandetImFehlerOrdner() throws Exception {
        CommandInbox inbox = inbox();
        Path file = write("1.json", "kaputt");

        inbox.scan(0, () -> true);
        assertFalse(inbox.scan(CommandInbox.GIVE_UP_MS, () -> true));

        assertFalse(Files.exists(file));
        assertEquals(1, new File(dir.toFile(), "error").list().length);
        assertTrue(executed.isEmpty());
    }

    @Test
    void gleicherNameNachFehlerWirdWiederAusgefuehrt() throws Exception {
        CommandInbox inbox = new CommandInbox(dir.toFile(), json -> {
            if (executed.isEmpty()) {
                executed.add("fehler");
                throw new IllegalStateException();
            }
            executed.add(json.get("command").getAsString());
        });
        write("1.json", "{\"command\":\"a\"}");
        inbox.scan(0, () -> true);
        write("1.json", "{\"command\":\"b\"}");
        inbox.scan(100, () -> true);

        assertEquals(List.of("fehler", "b"), executed);
    }

    @Test
    void alteDateienWerdenBeimStartGeloescht() throws Exception {
        Path alt = write("1.json", "{\"command\":\"alt\"}");
        Path neu = write("2.json", "{\"command\":\"neu\"}");
        long now = System.currentTimeMillis();
        assertTrue(alt.toFile().setLastModified(now - 600_000));

        inbox().deleteStale(now, 300_000);

        assertFalse(Files.exists(alt));
        assertTrue(Files.exists(neu));
    }

    @Test
    void stopBrichtVorDerNaechstenDateiAb() throws Exception {
        Path file = write("1.json", "{\"command\":\"a\"}");

        inbox().scan(0, () -> false);

        assertTrue(Files.exists(file));
        assertTrue(executed.isEmpty());
    }
}
