package com.chaosstream.safety;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupArchiverTest {

    @TempDir
    Path tmp;

    @Test
    void zipRestoreRoundTripKeepsOldStateAside() throws Exception {
        Path root = Files.createDirectories(tmp.resolve("server"));
        Path world = Files.createDirectories(root.resolve("world/chaosstream"));
        Files.writeString(world.resolve("npcs.json"), "{\"v\":1}");
        Files.writeString(root.resolve("world/session.lock"), "x");
        Files.writeString(root.resolve("chaos-settings.json"), "{\"paused\":false}");
        Path backups = root.resolve("backups");

        Path zip = backups.resolve(BackupArchiver.newName("test", LocalDateTime.of(2026, 12, 7, 19, 0)));
        BackupArchiver.createZip(root.resolve("world"), root, zip);
        assertTrue(Files.isRegularFile(zip));

        // Stand danach ändern
        Files.writeString(world.resolve("npcs.json"), "{\"v\":2}");
        Files.writeString(root.resolve("chaos-settings.json"), "{\"paused\":true}");

        BackupArchiver.markPending(backups, zip, root.resolve("world"));
        assertNotNull(BackupArchiver.readPending(backups));
        String result = BackupArchiver.restorePending(backups, root);
        assertNotNull(result);

        assertEquals("{\"v\":1}", Files.readString(world.resolve("npcs.json")));
        assertEquals("{\"paused\":false}", Files.readString(root.resolve("chaos-settings.json")));
        assertFalse(Files.exists(root.resolve("world/session.lock")));
        assertNull(BackupArchiver.readPending(backups));

        // alter Stand liegt in pre-rollback-*
        try (var dirs = Files.list(backups)) {
            Path pre = dirs.filter(p -> p.getFileName().toString().startsWith("pre-rollback-")).findFirst().orElseThrow();
            assertEquals("{\"v\":2}", Files.readString(pre.resolve("world/chaosstream/npcs.json")));
            assertEquals("{\"paused\":true}", Files.readString(pre.resolve("chaos-settings.json")));
        }
    }

    @Test
    void rotateKeepsNewest() throws Exception {
        Path backups = Files.createDirectories(tmp.resolve("backups"));
        for (int i = 1; i <= 5; i++) {
            Files.writeString(backups.resolve(BackupArchiver.newName("n", LocalDateTime.of(2026, 12, i, 12, 0))), "z");
        }
        assertEquals(2, BackupArchiver.rotate(backups, 3));
        List<Path> left = BackupArchiver.list(backups);
        assertEquals(3, left.size());
        assertTrue(left.get(0).getFileName().toString().contains("20261205"));
    }

    @Test
    void noPendingMeansNoRestore() throws Exception {
        assertNull(BackupArchiver.restorePending(tmp.resolve("backups"), tmp));
    }
}
