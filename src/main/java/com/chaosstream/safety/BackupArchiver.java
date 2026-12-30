package com.chaosstream.safety;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * MS7: Reine Datei-Logik für Welt-Backups (ohne Minecraft-Abhängigkeiten, daher testbar und im
 * PreLaunch nutzbar).
 *
 * <p>ZIP-Aufbau: {@code world/...} = Inhalt des Weltordners, Einträge ohne Ordner = JSON-Dateien aus
 * dem Server-Root (Settings, Austausch, Alt-Daten). {@code restore-pending.json} im Backup-Ordner
 * markiert eine Wiederherstellung für den nächsten Start.</p>
 */
public final class BackupArchiver {
    public static final String WORLD_PREFIX = "world/";
    public static final String PENDING_FILE = "restore-pending.json";
    private static final Gson GSON = new Gson();
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private BackupArchiver() {
    }

    /** @return Dateiname für ein neues Backup, z. B. backup-20261207-193000-nacht.zip */
    public static String newName(String reason, LocalDateTime time) {
        String r = reason == null ? "manuell" : reason.toLowerCase().replaceAll("[^a-z0-9]+", "-");
        return "backup-" + time.format(STAMP) + "-" + r + ".zip";
    }

    /**
     * Packt Weltordner + Root-JSONs in eine ZIP (erst .tmp, dann umbenannt).
     *
     * @param worldDir Weltordner
     * @param rootDir  Server-Root (dessen *.json werden mitgesichert)
     * @param target   Ziel-ZIP
     */
    public static void createZip(Path worldDir, Path rootDir, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
            Path world = worldDir.toAbsolutePath().normalize();
            Files.walkFileTree(world, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    String rel = world.relativize(file).toString().replace('\\', '/');
                    if (rel.equals("session.lock")) return FileVisitResult.CONTINUE; // vom Server gesperrt
                    zip.putNextEntry(new ZipEntry(WORLD_PREFIX + rel));
                    try {
                        Files.copy(file, zip);
                    } catch (IOException e) {
                        // einzelne gesperrte Datei nicht das ganze Backup kosten lassen
                    }
                    zip.closeEntry();
                    return FileVisitResult.CONTINUE;
                }
            });
            try (DirectoryStream<Path> jsons = Files.newDirectoryStream(rootDir, "*.json")) {
                for (Path json : jsons) {
                    if (!Files.isRegularFile(json)) continue;
                    // MP6: Bridge-Tokens nicht ins Backup
                    if (json.getFileName().toString().equals("chaos-bridge.json")) continue;
                    zip.putNextEntry(new ZipEntry(json.getFileName().toString()));
                    Files.copy(json, zip);
                    zip.closeEntry();
                }
            }
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** @return Backups, neueste zuerst */
    public static List<Path> list(Path backupDir) throws IOException {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(backupDir)) return result;
        try (DirectoryStream<Path> s = Files.newDirectoryStream(backupDir, "backup-*.zip")) {
            for (Path p : s) result.add(p);
        }
        result.sort(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed());
        return result;
    }

    /**
     * Löscht alles über {@code keep} hinaus (älteste zuerst).
     *
     * @return Anzahl gelöschter Backups
     */
    public static int rotate(Path backupDir, int keep) throws IOException {
        List<Path> all = list(backupDir);
        int deleted = 0;
        for (int i = Math.max(1, keep); i < all.size(); i++) {
            Files.deleteIfExists(all.get(i));
            deleted++;
        }
        return deleted;
    }

    /** Merkt eine Wiederherstellung für den nächsten Start vor. */
    public static void markPending(Path backupDir, Path zip, Path worldDir) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("zip", zip.toAbsolutePath().normalize().toString());
        o.addProperty("world_dir", worldDir.toAbsolutePath().normalize().toString());
        o.addProperty("requested_at", System.currentTimeMillis());
        Files.createDirectories(backupDir);
        try (Writer w = Files.newBufferedWriter(backupDir.resolve(PENDING_FILE), StandardCharsets.UTF_8)) {
            GSON.toJson(o, w);
        }
    }

    public static boolean cancelPending(Path backupDir) throws IOException {
        return Files.deleteIfExists(backupDir.resolve(PENDING_FILE));
    }

    public static JsonObject readPending(Path backupDir) {
        Path f = backupDir.resolve(PENDING_FILE);
        if (!Files.isRegularFile(f)) return null;
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            return GSON.fromJson(r, JsonObject.class);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Führt eine vorgemerkte Wiederherstellung aus (vor dem Laden der Welt!). Der aktuelle Weltordner
     * und überschriebene Root-JSONs wandern nach {@code backups/pre-rollback-<zeit>/}.
     *
     * @return Beschreibung fürs Log, null wenn nichts vorgemerkt war
     * @throws IOException wenn die Wiederherstellung scheitert (Pending-Datei bleibt dann liegen)
     */
    public static String restorePending(Path backupDir, Path rootDir) throws IOException {
        JsonObject pending = readPending(backupDir);
        if (pending == null) return null;
        Path zip = Path.of(pending.get("zip").getAsString());
        Path worldDir = Path.of(pending.get("world_dir").getAsString());
        if (!Files.isRegularFile(zip)) {
            Files.deleteIfExists(backupDir.resolve(PENDING_FILE));
            throw new IOException("Backup fehlt: " + zip);
        }
        Path safety = backupDir.resolve("pre-rollback-" + LocalDateTime.now().format(STAMP));
        Files.createDirectories(safety);
        if (Files.exists(worldDir)) {
            Files.move(worldDir, safety.resolve(worldDir.getFileName()));
        }
        Files.createDirectories(worldDir);
        Path worldNorm = worldDir.toAbsolutePath().normalize();
        Path rootNorm = rootDir.toAbsolutePath().normalize();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                Path dest;
                if (e.getName().startsWith(WORLD_PREFIX)) {
                    dest = worldNorm.resolve(e.getName().substring(WORLD_PREFIX.length())).normalize();
                    if (!dest.startsWith(worldNorm)) continue; // Zip-Slip
                } else {
                    dest = rootNorm.resolve(e.getName()).normalize();
                    if (!dest.startsWith(rootNorm) || !dest.getParent().equals(rootNorm)) continue;
                    if (Files.exists(dest)) {
                        Files.copy(dest, safety.resolve(dest.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                Files.createDirectories(dest.getParent());
                copy(in, dest);
            }
        }
        Files.deleteIfExists(backupDir.resolve(PENDING_FILE));
        return zip.getFileName() + " → " + worldDir + " (alter Stand in " + safety + ")";
    }

    private static void copy(InputStream in, Path dest) throws IOException {
        try (OutputStream out = Files.newOutputStream(dest)) {
            in.transferTo(out);
        }
    }
}
