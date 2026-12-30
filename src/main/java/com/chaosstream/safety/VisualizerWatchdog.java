package com.chaosstream.safety;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.bridge.Bridge;
import com.chaosstream.TickRateManager;
import com.chaosstream.util.DataFiles;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * MS6: Erkennt, wenn der Visualizer {@code chaos-input.json} nicht mehr aktualisiert.
 *
 * <p>Ist die Datei älter als {@code visualizer_timeout_seconds}: Actionbar-Hinweis nur für den
 * Streamer (OPs bzw. erster Spieler), Speed-Modus zurück auf „Normal“ (statt auf dem letzten Wert
 * hängen zu bleiben). Kommt die Datei zurück, gibt es eine Chat-Meldung.</p>
 */
public final class VisualizerWatchdog {
    public static final String INPUT_FILE = "chaos-input.json";

    private static volatile boolean offline = false;
    private static boolean everOnline = false;

    private VisualizerWatchdog() {
    }

    /** @return true wenn der Visualizer als ausgefallen gilt (Speed-Modus nutzt dann „Normal“) */
    public static boolean isOffline() {
        return offline;
    }

    /**
     * Alter der letzten Visualizer-Eingabe (Datei oder Bridge-Push, MP6) in Sekunden.
     *
     * @return Sekunden seit letzter Änderung, -1 wenn nie etwas kam
     */
    public static long inputAgeSeconds() {
        File f = DataFiles.exchange(INPUT_FILE);
        long last = Math.max(f.isFile() ? f.lastModified() : 0, Bridge.chaosInputAt());
        if (last == 0) return -1;
        return Math.max(0, (System.currentTimeMillis() - last) / 1000);
    }

    /** Tick jede Sekunde (Server-Thread). */
    static void tick(MinecraftServer server) {
        long age = inputAgeSeconds();
        int timeout = StreamSafetyConfig.get().visualizerTimeoutSeconds;
        boolean nowOffline = age < 0 || age > timeout;
        boolean relevant = everOnline || ChaosSettingsManager.getInstance().isSpeedModeEnabled();

        if (!nowOffline) {
            if (offline && everOnline) {
                notifyStreamer(server, Text.literal("§a[Chaos] Visualizer wieder verbunden."), false);
                ChaosMod.LOGGER.info("Visualizer wieder verbunden (chaos-input.json {} s alt)", age);
            }
            everOnline = true;
            offline = false;
            return;
        }

        if (!offline && relevant) {
            ChaosMod.LOGGER.warn("Visualizer ausgefallen: chaos-input.json {}", age < 0 ? "fehlt" : age + " s alt");
            notifyStreamer(server, Text.literal("§c[Chaos] Visualizer antwortet nicht (chaos-input.json "
                + (age < 0 ? "fehlt" : age + " s alt") + ") - Speed-Modus auf Normal."), false);
            resetSpeed(server);
        }
        offline = true;
        if (relevant && server.getTicks() % 40 == 0) {
            notifyStreamer(server, Text.literal("§c⚠ Visualizer offline §7(" + (age < 0 ? "keine Datei" : age + " s") + ")"), true);
        }
    }

    private static void resetSpeed(MinecraftServer server) {
        TickRateManager trm = TickRateManager.getInstance();
        if (trm.isEnabled() && trm.getCurrentLevel() != 4) {
            // Ratio 1.0 → Stufe 4 (Normal)
            trm.updateFromChatSpeed(ChaosSettingsManager.getInstance().getSpeedBaseline(), server);
        }
    }

    /** Spieler, die als Streamer gelten: OPs; ohne OP online der erste Spieler. */
    static List<ServerPlayerEntity> streamers(MinecraftServer server) {
        List<ServerPlayerEntity> all = server.getPlayerManager().getPlayerList();
        List<ServerPlayerEntity> ops = new ArrayList<>();
        for (ServerPlayerEntity p : all) {
            if (p.hasPermissionLevel(2)) ops.add(p);
        }
        if (ops.isEmpty() && !all.isEmpty()) ops.add(all.get(0));
        return ops;
    }

    private static void notifyStreamer(MinecraftServer server, Text text, boolean actionbar) {
        for (ServerPlayerEntity p : streamers(server)) {
            p.sendMessage(text, actionbar);
        }
    }

    /** Server-Stop: Zustand zurücksetzen. */
    static void reset() {
        offline = false;
        everOnline = false;
    }
}
