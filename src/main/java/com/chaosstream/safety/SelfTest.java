package com.chaosstream.safety;

import com.chaosstream.ChaosMod;
import com.chaosstream.bridge.Bridge;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.util.DataFiles;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.Text;

import java.io.File;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * MS5: {@code /chaos selftest} – Generalprobe vor dem Stream, Ergebnis grün/gelb/rot im Chat.
 */
public final class SelfTest {

    enum Level { OK, WARN, FAIL }

    record Check(Level level, String name, String detail) {
        Text toText() {
            String icon = switch (level) {
                case OK -> "§a✔";
                case WARN -> "§e⚠";
                case FAIL -> "§c✖";
            };
            return Text.literal(icon + " §f" + name + " §7" + detail);
        }
    }

    private SelfTest() {
    }

    /** Führt alle Prüfungen aus (Server-Thread). */
    static List<Check> run(MinecraftServer server) {
        List<Check> checks = new ArrayList<>();

        // 1) Command-Ordner
        File cmdDir = DataFiles.exchange("chaos-commands");
        if (cmdDir.isDirectory() && cmdDir.canWrite()) {
            File[] errors = new File(cmdDir, "error").listFiles();
            int errCount = errors == null ? 0 : errors.length;
            checks.add(new Check(errCount > 0 ? Level.WARN : Level.OK, "Command-Ordner",
                cmdDir.getName() + (errCount > 0 ? " (" + errCount + " Dateien in error/)" : " beschreibbar")));
        } else {
            checks.add(new Check(Level.FAIL, "Command-Ordner", "chaos-commands fehlt oder ist schreibgeschützt"));
        }

        // 2) Visualizer-Verbindung
        long age = VisualizerWatchdog.inputAgeSeconds();
        if (age < 0) {
            checks.add(new Check(Level.FAIL, "Visualizer", "chaos-input.json fehlt - Visualizer läuft?"));
        } else if (age > 15) {
            checks.add(new Check(Level.FAIL, "Visualizer", "chaos-input.json ist " + age + " s alt (> 15 s)"));
        } else {
            checks.add(new Check(Level.OK, "Visualizer", "chaos-input.json " + age + " s alt"));
        }

        // WebSocket-Bridge (MP6) – ohne sie läuft die Dateibrücke weiter
        int port = Bridge.port();
        checks.add(port < 0
            ? new Check(Level.WARN, "Bridge", "aus oder Port belegt - nur Dateibrücke")
            : new Check(Level.OK, "Bridge", "Port " + port + ", " + Bridge.fullClients() + " Visualizer verbunden"));

        // 3) Village Core
        var village = ChaosMod.getVillageManager();
        if (village != null && village.hasVillageCore()) {
            checks.add(new Check(Level.OK, "Village Core", village.getVillageCorePos().toShortString()
                + " (" + village.getCoreHP() + "/" + village.getMaxCoreHP() + " HP)"));
        } else {
            checks.add(new Check(Level.FAIL, "Village Core", "nicht gesetzt - /chaos setvillage"));
        }

        // 4) Mauer-Blueprint
        int wall = ChaosMod.getWallBlueprintManager() != null ? ChaosMod.getWallBlueprintManager().getBlueprintSize() : 0;
        checks.add(wall > 0
            ? new Check(Level.OK, "Mauer-Blueprint", wall + " Blöcke")
            : new Check(Level.WARN, "Mauer-Blueprint", "leer - /chaos setwall (NPCs reparieren sonst nichts)"));

        // 5) NPC-Datei
        File npcs = DataFiles.world("npcs.json");
        checks.add(jsonCheck("NPC-Datei", npcs, true));

        // 6) Speed-Baseline
        ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
        if (!settings.isSpeedModeEnabled()) {
            checks.add(new Check(Level.OK, "Speed-Modus", "aus"));
        } else if (Math.abs(settings.getSpeedBaseline() - 5.0) < 0.001) {
            checks.add(new Check(Level.WARN, "Speed-Baseline", "Standardwert 5.0/min - /chaos speed baseline <wert> setzen"));
        } else {
            checks.add(new Check(Level.OK, "Speed-Baseline", settings.getSpeedBaseline() + " Nachrichten/min"));
        }

        // 7) Schalter
        checks.add(settings.isPaused()
            ? new Check(Level.WARN, "Pause", "AKTIV - /chaos resume")
            : new Check(Level.OK, "Pause", "aus"));
        checks.add(settings.isWavesEnabled()
            ? new Check(Level.OK, "Wellen", "an")
            : new Check(Level.WARN, "Wellen", "AUS - /chaos waves on"));

        // 8) Sicherheits-Konfiguration
        checks.add(jsonCheck("chaos-safety.json", DataFiles.exchange(StreamSafetyConfig.FILE_NAME), false));

        // 9) Backups
        try {
            List<Path> backups = BackupManager.list();
            if (!StreamSafetyConfig.get().backupsEnabled) {
                checks.add(new Check(Level.WARN, "Backups", "deaktiviert (backups_enabled=false)"));
            } else if (backups.isEmpty()) {
                checks.add(new Check(Level.WARN, "Backups", "noch keins - /chaos backup"));
            } else {
                long ageMin = (System.currentTimeMillis() - Files.getLastModifiedTime(backups.get(0)).toMillis()) / 60000;
                checks.add(new Check(ageMin > 24 * 60 ? Level.WARN : Level.OK, "Backups",
                    backups.size() + " vorhanden, neuestes vor " + ageMin + " min"));
            }
            if (BackupArchiver.readPending(BackupManager.backupDir()) != null) {
                checks.add(new Check(Level.WARN, "Rollback", "vorgemerkt für den nächsten Start - /chaos rollback cancel"));
            }
        } catch (Exception e) {
            checks.add(new Check(Level.FAIL, "Backups", e.getMessage()));
        }

        // 10) Spieler online
        int players = server.getPlayerManager().getCurrentPlayerCount();
        checks.add(players > 0
            ? new Check(Level.OK, "Spieler", players + " online")
            : new Check(Level.WARN, "Spieler", "niemand online - Troll-Commands haben kein Ziel"));

        return checks;
    }

    private static Check jsonCheck(String name, File file, boolean optional) {
        if (!file.isFile()) {
            return new Check(optional ? Level.WARN : Level.FAIL, name, "fehlt (" + file.getPath() + ")");
        }
        try (Reader r = DataFiles.reader(file)) {
            JsonParser.parseReader(r);
            return new Check(Level.OK, name, "lesbar (" + (file.length() / 1024) + " KB)");
        } catch (Exception e) {
            return new Check(Level.FAIL, name, "nicht lesbar: " + e.getMessage());
        }
    }
}
