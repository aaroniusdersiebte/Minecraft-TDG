package com.chaosstream.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MP4: atomares Speichern (MB3) + asynchrones Schreiben (MP2).
 */
class DataFilesTest {

    @TempDir
    Path dir;

    @AfterEach
    void restoreAsync() {
        DataFiles.setAsyncEnabled(true);
    }

    private static String read(Reader r) throws Exception {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[256];
        int n;
        while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        return sb.toString();
    }

    @Test
    void writeAtomicKeepsBackupAndLeavesNoTmp() throws Exception {
        File f = dir.resolve("data.json").toFile();
        DataFiles.writeAtomic(f, "{\"v\":1}");
        DataFiles.writeAtomic(f, "{\"v\":2}");

        assertEquals("{\"v\":2}", Files.readString(f.toPath()));
        assertEquals("{\"v\":1}", Files.readString(dir.resolve("data.json.bak")));
        assertFalse(Files.exists(dir.resolve("data.json.tmp")), "tmp-Datei darf nicht liegen bleiben");
    }

    @Test
    void readerFallsBackToBackupWhenMainIsCorrupt() throws Exception {
        File f = dir.resolve("data.json").toFile();
        DataFiles.writeAtomic(f, "{\"v\":1}");
        DataFiles.writeAtomic(f, "{\"v\":2}");
        // Absturz mitten im Schreiben simulieren: Hauptdatei halb
        Files.writeString(f.toPath(), "{\"v\":", StandardCharsets.UTF_8);

        try (Reader r = DataFiles.reader(f)) {
            assertEquals("{\"v\":1}", read(r));
        }
        assertTrue(DataFiles.exists(f));
    }

    @Test
    void readerFallsBackToBackupWhenMainIsMissing() throws Exception {
        File f = dir.resolve("data.json").toFile();
        DataFiles.writeAtomic(f, "{\"v\":1}");
        DataFiles.writeAtomic(f, "{\"v\":2}");
        Files.delete(f.toPath());

        assertTrue(DataFiles.exists(f), "exists() berücksichtigt .bak");
        try (Reader r = DataFiles.reader(f)) {
            assertEquals("{\"v\":1}", read(r));
        }
    }

    @Test
    void atomicWriterWritesAsyncAndFlushWaits() throws Exception {
        File f = dir.resolve("async.json").toFile();
        for (int i = 0; i < 50; i++) {
            try (Writer w = DataFiles.atomicWriter(f)) {
                w.write("{\"v\":" + i + "}");
            }
        }
        DataFiles.flush();
        assertEquals("{\"v\":49}", Files.readString(f.toPath()), "nur der neueste Stand zählt");
        assertEquals(0, DataFiles.pendingWrites());
    }

    @Test
    void readerSeesPendingAsyncWrite() throws Exception {
        File f = dir.resolve("pending.json").toFile();
        DataFiles.writeAsync(f, "{\"v\":7}");
        try (Reader r = DataFiles.reader(f)) {
            assertEquals("{\"v\":7}", read(r));
        }
    }

    @Test
    void syncModeWritesImmediately() throws Exception {
        DataFiles.setAsyncEnabled(false);
        File f = dir.resolve("sync.json").toFile();
        DataFiles.writeAsync(f, "{\"v\":3}");
        assertEquals("{\"v\":3}", Files.readString(f.toPath()));
    }
}
