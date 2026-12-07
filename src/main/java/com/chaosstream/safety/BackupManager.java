package com.chaosstream.safety;

import com.chaosstream.ChaosMod;
import com.chaosstream.util.DataFiles;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MS7: Automatische Welt-Backups (Session-Start + jede Abenddämmerung + manuell), rollierend.
 *
 * <p>Ablauf: auf dem Server-Thread alles speichern und Welt-Saves kurz sperren ({@code savingDisabled}),
 * ZIP im Hintergrund schreiben, danach Saves wieder freigeben. Rollback wird nur vorgemerkt und beim
 * nächsten Start von {@link BackupRestorePreLaunch} eingespielt – eine laufende Welt lässt sich nicht
 * sicher ersetzen.</p>
 */
public final class BackupManager {
    public static final String BACKUP_DIR = "backups";
    private static final int SESSION_BACKUP_DELAY_TICKS = 20 * 30; // 30 s nach Serverstart
    private static final long DUSK_TIME = 12000L;                 // vor Wellenbeginn (13000)

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static int startTick = -1;
    private static boolean sessionBackupDone = false;
    private static long lastDuskDay = -1;
    private static volatile String lastResult = "noch kein Backup in dieser Session";

    private BackupManager() {
    }

    public static Path backupDir() {
        return Path.of(BACKUP_DIR);
    }

    public static Path worldDir(MinecraftServer server) {
        return server.getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize();
    }

    public static String lastResult() {
        return lastResult;
    }

    static void onServerStarted(MinecraftServer server) {
        startTick = server.getTicks();
        sessionBackupDone = false;
        lastDuskDay = -1;
    }

    /** Tick (Server-Thread, 1×/s): Session- und Dämmerungs-Backup auslösen. */
    static void tick(MinecraftServer server) {
        if (!StreamSafetyConfig.get().backupsEnabled) return;
        if (!sessionBackupDone && startTick >= 0 && server.getTicks() - startTick >= SESSION_BACKUP_DELAY_TICKS) {
            sessionBackupDone = true;
            create(server, "session", null);
            return;
        }
        ServerWorld overworld = server.getOverworld();
        if (overworld == null) return;
        long time = overworld.getTimeOfDay();
        long day = time / 24000L;
        long dayTime = time % 24000L;
        if (dayTime >= DUSK_TIME && dayTime < 13000L && day != lastDuskDay) {
            lastDuskDay = day;
            if (sessionBackupDone) create(server, "nacht", null);
        }
    }

    /**
     * Erstellt ein Backup (asynchron). Muss auf dem Server-Thread aufgerufen werden.
     *
     * @param reason  Anlass (im Dateinamen)
     * @param feedback optional: bekommt das Ergebnis als Chat-Text (wird auf dem Server-Thread aufgerufen)
     * @return false wenn bereits ein Backup läuft
     */
    public static boolean create(MinecraftServer server, String reason, java.util.function.Consumer<Text> feedback) {
        if (!RUNNING.compareAndSet(false, true)) return false;
        Path world = worldDir(server);
        Path target = backupDir().resolve(BackupArchiver.newName(reason, LocalDateTime.now()));
        try {
            ChaosMod.saveAll("Backup");
            DataFiles.flush();
            server.saveAll(true, true, true);
        } catch (Exception e) {
            ChaosMod.LOGGER.warn("Backup: Speichern vorab fehlgeschlagen: {}", e.getMessage());
        }
        for (ServerWorld w : server.getWorlds()) w.savingDisabled = true;

        Thread t = new Thread(() -> {
            Text msg;
            long start = System.currentTimeMillis();
            try {
                BackupArchiver.createZip(world, Path.of("."), target);
                int removed = BackupArchiver.rotate(backupDir(), StreamSafetyConfig.get().backupKeep);
                long sizeMb = java.nio.file.Files.size(target) / (1024 * 1024);
                lastResult = target.getFileName() + " (" + sizeMb + " MB)";
                ChaosMod.LOGGER.info("Backup erstellt: {} in {} ms ({} alte entfernt)", lastResult,
                    System.currentTimeMillis() - start, removed);
                msg = Text.literal("§a[Chaos] Backup erstellt: §f" + lastResult);
            } catch (Exception e) {
                lastResult = "FEHLER: " + e.getMessage();
                ChaosMod.LOGGER.error("Backup fehlgeschlagen", e);
                msg = Text.literal("§c[Chaos] Backup fehlgeschlagen: " + e.getMessage());
            }
            final Text done = msg;
            server.execute(() -> {
                for (ServerWorld w : server.getWorlds()) w.savingDisabled = false;
                RUNNING.set(false);
                if (feedback != null) feedback.accept(done);
            });
        }, "ChaosStream-Backup");
        t.setDaemon(true);
        t.start();
        return true;
    }

    public static List<Path> list() throws IOException {
        return BackupArchiver.list(backupDir());
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }
}
