package com.chaosstream.safety;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.TickRateManager;
import com.chaosstream.viewer.CommandResultManager;
import com.chaosstream.viewer.StreamEventRewards;
import com.google.gson.JsonObject;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiConsumer;

/**
 * MS1: Pause-/BRB-Modus.
 *
 * <p>Pause-Flag liegt (persistent) in {@link ChaosSettingsManager}; Wellen, Chaos-Check, Auto-Drop
 * und Speed-Effekte prüfen es bereits (MS8). Hier dazu: Zuschauer-Commands werden während der Pause
 * gepuffert (Visualizer bekommt {@code queued}), eine gelbe Bossbar „⏸ PAUSE“ ist für alle sichtbar,
 * und nach {@code /chaos resume} wird der Puffer gedrosselt (1 Command je {@code replay_interval_ticks})
 * nachgespielt.</p>
 */
public final class PauseController {

    /** Commands, die auch in der Pause sofort laufen (harmlos bzw. mit eigenem Timeout). */
    private static final Set<String> PASS_THROUGH = Set.of(
        "levelup_choice", "change_class", "specialize", "get_chaos", "reset_chaos", "award_xp", "trigger_chaos_check",
        "raid_join", // MZ9: nur Anmeldung, gespawnt wird erst in laufenden Wellen
        "card_vote", // MG9: Countdown steht in der Pause, Stimmen zählen trotzdem
        "trap_vote", // MG11: Baumeister bauen in der Pause nicht, die Wahl darf weiterlaufen
        "stream_event" // Glücksrad-Drop verfällt in der Pause; Sub/Gift/Raid werden trotzdem gepuffert
    );

    /** Commands, die ihr Ergebnis selbst an den CommandResultManager melden. */
    private static final Set<String> SELF_REPORTING = Set.of(
        "spawn_worker", "change_class", "specialize", "levelup_choice", "viewer_revive", "viewer_surprise",
        "viewer_support", "viewer_push", "expedition_volunteer",
        "raid_join", "npc_say"
    );

    private record Buffered(String command, JsonObject data) {
    }

    private static final ConcurrentLinkedQueue<Buffered> BUFFER = new ConcurrentLinkedQueue<>();
    private static ServerBossBar bossBar;
    private static int replayCooldown = 0;
    private static BiConsumer<String, JsonObject> dispatcher;

    private PauseController() {
    }

    /** @param commandDispatcher führt einen Command endgültig aus (FileWatcher.replayCommand) */
    static void setDispatcher(BiConsumer<String, JsonObject> commandDispatcher) {
        dispatcher = commandDispatcher;
    }

    public static boolean isPaused() {
        return ChaosSettingsManager.getInstance().isPaused();
    }

    public static int bufferedCount() {
        return BUFFER.size();
    }

    /**
     * Puffert den Command, falls pausiert. Läuft auf dem FileWatcher-Thread.
     *
     * @return true = gepuffert (nicht ausführen)
     */
    static boolean bufferIfPaused(String command, JsonObject data) {
        if (!isPaused()) return false;
        boolean reward = "stream_event".equals(command) && StreamEventRewards.isTyped(data); // MZ7
        if (PASS_THROUGH.contains(command) && !reward) return false;
        String commandId = StreamSafety.str(data, "command_id");
        String viewer = StreamSafety.viewerOf(data);
        if (BUFFER.size() >= StreamSafetyConfig.get().maxBufferedCommands) {
            CommandResultManager.getInstance().fail(commandId, command, viewer, "paused_buffer_full",
                "Stream ist pausiert und die Warteschlange ist voll - bitte spaeter erneut.");
            return true;
        }
        BUFFER.add(new Buffered(command, data));
        CommandResultManager.getInstance().queued(commandId, command, viewer,
            "Stream ist kurz pausiert - dein Befehl wird danach ausgefuehrt.");
        return true;
    }

    /**
     * Setzt/hebt die Pause auf (Server-Thread).
     *
     * @param server Server
     * @param paused neuer Zustand
     */
    public static void setPaused(MinecraftServer server, boolean paused) {
        ChaosSettingsManager.getInstance().setPaused(paused);
        if (paused) {
            if (server != null && TickRateManager.getInstance().isEnabled()) {
                TickRateManager.getInstance().removeAllEffects(server);
            }
        } else {
            replayCooldown = 0;
            removeBossBar();
        }
    }

    /** Tick (Server-Thread): Bossbar pflegen, nach Resume Puffer gedrosselt abspielen. */
    static void tick(MinecraftServer server) {
        if (isPaused()) {
            if (server.getTicks() % 20 == 0) updateBossBar(server);
            return;
        }
        removeBossBar();
        if (BUFFER.isEmpty() || dispatcher == null) return;
        if (replayCooldown-- > 0) return;
        replayCooldown = StreamSafetyConfig.get().replayIntervalTicks;
        Buffered next = BUFFER.poll();
        if (next == null) return;
        replay(next);
    }

    private static void replay(Buffered b) {
        String commandId = StreamSafety.str(b.data(), "command_id");
        String viewer = StreamSafety.viewerOf(b.data());
        // Schutzregeln gelten zum Ausführungszeitpunkt (z. B. HP inzwischen niedrig)
        String blocked = StreamSafety.checkProtection(b.command(), b.data());
        if (blocked != null) {
            CommandResultManager.getInstance().fail(commandId, b.command(), viewer, "streamer_protected", blocked);
            return;
        }
        try {
            dispatcher.accept(b.command(), b.data());
            if (!SELF_REPORTING.contains(b.command())) {
                CommandResultManager.getInstance().success(commandId, b.command(), viewer,
                    "Dein Befehl wurde nach der Pause ausgefuehrt.");
            }
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Gepufferter Command {} fehlgeschlagen", b.command(), e);
            CommandResultManager.getInstance().fail(commandId, b.command(), viewer, "internal_error",
                "Befehl konnte nicht ausgefuehrt werden.");
        }
    }

    /** Server-Stop: offene Puffer-Einträge als fehlgeschlagen melden (Visualizer erstattet Punkte). */
    static void failAllBuffered(String reason, String message) {
        Buffered b;
        while ((b = BUFFER.poll()) != null) {
            CommandResultManager.getInstance().fail(StreamSafety.str(b.data(), "command_id"), b.command(),
                StreamSafety.viewerOf(b.data()), reason, message);
        }
        removeBossBar();
    }

    /** /chaos panic: Puffer verwerfen (Punkte zurück). */
    static int discardBuffer() {
        int n = BUFFER.size();
        failAllBuffered("panic", "Not-Aus im Stream - dein Befehl wurde abgebrochen, Punkte zurueck.");
        return n;
    }

    private static void updateBossBar(MinecraftServer server) {
        if (bossBar == null) {
            bossBar = new ServerBossBar(Text.empty(), BossBar.Color.YELLOW, BossBar.Style.PROGRESS);
            bossBar.setPercent(1.0f);
        }
        int n = BUFFER.size();
        bossBar.setName(Text.literal("§6⏸ PAUSE §7– gleich geht's weiter"
            + (n > 0 ? " §8(§e" + n + "§7 Befehle warten§8)" : "")));
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            bossBar.addPlayer(p);
        }
    }

    private static void removeBossBar() {
        if (bossBar != null) {
            bossBar.clearPlayers();
            bossBar = null;
        }
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        BUFFER.clear();
        bossBar = null;
        replayCooldown = 0;
    }
}
