package com.chaosstream.safety;

import com.chaosstream.ChaosMod;
import com.chaosstream.WaveManager;
import com.chaosstream.viewer.CommandResultManager;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.mob.Monster;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Stream-Sicherheit & Bedienung (MS1–MS7): zentrale Anbindung an FileWatcher, Tick, Lifecycle und
 * Brigadier. Die Befehle werden unter {@code /chaos} zusammengeführt (Brigadier merged den Knoten).
 *
 * <ul>
 *   <li>{@code /chaos pause toggle} – Hotkey-Ziel (MS1)</li>
 *   <li>{@code /chaos panic} – Not-Aus, 2× innerhalb 5 s (MS4)</li>
 *   <li>{@code /chaos selftest} – Generalprobe (MS5)</li>
 *   <li>{@code /chaos backup [list]}, {@code /chaos rollback [<n>|cancel]} (MS7)</li>
 *   <li>{@code /chaos safety reload} – chaos-safety.json neu laden (MS2/MS3)</li>
 * </ul>
 */
public final class StreamSafety {
    private static final long CONFIRM_WINDOW_MS = 5000;
    private static final long ROLLBACK_CONFIRM_MS = 10000;
    private static final int PANIC_RADIUS = 96;
    private static final int FIRE_RADIUS = 16;

    private static final CommandGuard GUARD = new CommandGuard();
    private static final Map<String, Long> PANIC_CONFIRM = new ConcurrentHashMap<>();
    private static final Map<String, String> ROLLBACK_CONFIRM = new ConcurrentHashMap<>();
    private static final Map<String, Long> ROLLBACK_CONFIRM_TIME = new ConcurrentHashMap<>();
    private static boolean initialized = false;

    private StreamSafety() {
    }

    /**
     * Einmalig aus {@code ChaosMod.onInitialize} aufrufen.
     *
     * @param replay führt einen Zuschauer-Command endgültig aus (FileWatcher.replayCommand)
     */
    public static void init(BiConsumer<String, JsonObject> replay) {
        if (initialized) return;
        initialized = true;
        PauseController.setDispatcher(replay);
        StreamSafetyConfig.get();

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> registerCommands(dispatcher));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(StreamerShield::allowDamage);
        ServerLifecycleEvents.SERVER_STARTED.register(BackupManager::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PauseController.failAllBuffered("server_stopped", "Server wurde beendet - Punkte zurueck.");
            StreamerShield.clear();
            VisualizerWatchdog.reset();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                PauseController.tick(server);
                if (server.getTicks() % 20 == 0) {
                    VisualizerWatchdog.tick(server);
                    BackupManager.tick(server);
                }
            } catch (Exception e) {
                ChaosMod.LOGGER.error("Stream-Sicherheit: Tick-Fehler", e);
            }
        });
        ChaosMod.LOGGER.info("Stream-Sicherheit aktiv (chaos-safety.json)");
    }

    // ===================== FileWatcher-Hook (MS1/MS2/MS3) =====================

    /**
     * Prüft einen eingehenden Zuschauer-Command (Server-Thread): klemmt Werte, puffert in der
     * Pause, sperrt bei Schutzregeln/Cooldown (Visualizer erstattet dann die Punkte).
     *
     * @param command Command-Name
     * @param data    Command-JSON (Zahlenfelder werden geklemmt)
     * @return true = abgefangen, NICHT ausführen
     */
    public static boolean intercept(String command, JsonObject data) {
        String cmd = command.toLowerCase();
        StreamSafetyConfig cfg = StreamSafetyConfig.get();
        if (CommandGuard.isDisabled(cmd, cfg)) { // vor Pause-Puffer und Cooldown
            CommandResultManager.getInstance().fail(str(data, "command_id"), cmd, viewerOf(data), "tnt_disabled",
                "TNT ist in diesem Stream abgeschaltet.");
            return true;
        }
        CommandGuard.clamp(cmd, data, cfg);

        if (PauseController.bufferIfPaused(cmd, data)) return true;

        String blocked = checkProtection(cmd, data);
        if (blocked != null) {
            CommandResultManager.getInstance().fail(str(data, "command_id"), cmd, viewerOf(data), "streamer_protected", blocked);
            ChaosMod.LOGGER.debug("Command {} gesperrt: {}", cmd, blocked);
            return true;
        }

        int wait = GUARD.tryAcquire(cmd, System.currentTimeMillis(), cfg);
        if (wait > 0) {
            CommandResultManager.getInstance().fail(str(data, "command_id"), cmd, viewerOf(data), "cooldown",
                "Noch " + wait + " s Abklingzeit fuer diesen Befehl.");
            ChaosMod.LOGGER.debug("Command {} im Cooldown ({} s)", cmd, wait);
            return true;
        }
        return false;
    }

    /** @return null = erlaubt, sonst Grund (Chat-Text) */
    static String checkProtection(String cmd, JsonObject data) {
        if ("spawn_tnt".equals(cmd)) {
            ServerPlayerEntity target = StreamerShield.resolvePlayer(ChaosMod.getServer(), str(data, "player"));
            return StreamerShield.tntBlockReason(target);
        }
        return null;
    }

    static String str(JsonObject data, String key) {
        return data.has(key) && data.get(key).isJsonPrimitive() ? data.get(key).getAsString() : null;
    }

    static String viewerOf(JsonObject data) {
        String v = str(data, "viewer_name");
        return v != null ? v : str(data, "user");
    }

    // ===================== Befehle =====================

    private static void registerCommands(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("chaos")
            .then(CommandManager.literal("pause")
                .then(CommandManager.literal("toggle").executes(StreamSafety::togglePause)))
            .then(CommandManager.literal("panic").executes(StreamSafety::panic))
            .then(CommandManager.literal("selftest").executes(StreamSafety::selfTest))
            .then(CommandManager.literal("backup")
                .executes(StreamSafety::backupNow)
                .then(CommandManager.literal("list").executes(StreamSafety::backupList)))
            .then(CommandManager.literal("rollback")
                .executes(StreamSafety::backupList)
                .then(CommandManager.literal("cancel").executes(StreamSafety::rollbackCancel))
                .then(CommandManager.argument("n", IntegerArgumentType.integer(1, 100))
                    .executes(StreamSafety::rollback)))
            .then(CommandManager.literal("safety")
                .then(CommandManager.literal("reload").executes(ctx -> {
                    StreamSafetyConfig.reload();
                    ctx.getSource().sendFeedback(() -> Text.literal("§a[Chaos] chaos-safety.json neu geladen."), false);
                    return 1;
                }))));
    }

    /** Text für Pause-Feedback (auch von CommandHandler genutzt). */
    public static Text pauseFeedback(boolean paused) {
        return Text.literal(paused
            ? "§e[Chaos] §6⏸ PAUSE §e- Wellen, Chaos-Check, Auto-Drop, Speed-Effekte eingefroren; Zuschauer-Befehle warten."
            : "§e[Chaos] §a▶ WEITER §e- Pause aufgehoben"
                + (PauseController.bufferedCount() > 0
                    ? ", " + PauseController.bufferedCount() + " wartende Befehle folgen gedrosselt." : "."));
    }

    private static int togglePause(CommandContext<ServerCommandSource> ctx) {
        boolean paused = !PauseController.isPaused();
        PauseController.setPaused(ctx.getSource().getServer(), paused);
        ctx.getSource().sendFeedback(() -> pauseFeedback(paused), true);
        return 1;
    }

    // ----- MS4 Not-Aus -----

    private static int panic(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource src = ctx.getSource();
        String key = src.getName();
        long now = System.currentTimeMillis();
        Long first = PANIC_CONFIRM.get(key);
        if (first == null || now - first > CONFIRM_WINDOW_MS) {
            PANIC_CONFIRM.put(key, now);
            src.sendFeedback(() -> Text.literal("§c§l[NOT-AUS] §cNochmal §f/chaos panic §cinnerhalb 5 s zum Bestätigen."), false);
            return 1;
        }
        PANIC_CONFIRM.remove(key);
        MinecraftServer server = src.getServer();
        String summary = executePanic(server);
        server.getPlayerManager().broadcast(Text.literal("§c§l[NOT-AUS] §f" + summary), false);
        ChaosMod.LOGGER.warn("NOT-AUS von {}: {}", key, summary);
        return 1;
    }

    /**
     * Not-Aus: Pause an, Welle/Boss beenden, feindliche Mobs + TNT entfernen, Feuer löschen, Spieler heilen.
     *
     * @return Zusammenfassung
     */
    static String executePanic(MinecraftServer server) {
        PauseController.setPaused(server, true);
        int dropped = PauseController.discardBuffer();

        WaveManager waves = ChaosMod.getWaveManager();
        if (waves != null) waves.resetForNewVillage(server); // Welle aus, Wave-Mobs + Boss weg

        int mobs = 0;
        int tnt = 0;
        int fires = 0;
        for (ServerWorld world : server.getWorlds()) {
            List<Entity> remove = new ArrayList<>();
            for (ServerPlayerEntity p : world.getPlayers()) {
                Box box = p.getBoundingBox().expand(PANIC_RADIUS);
                remove.addAll(world.getEntitiesByClass(Entity.class, box,
                    e -> (e instanceof Monster && !(e instanceof ServerPlayerEntity)) || e instanceof TntEntity));
            }
            for (Entity e : remove) {
                if (e.isRemoved()) continue;
                if (e instanceof TntEntity) tnt++;
                else mobs++;
                e.discard();
            }
            for (ServerPlayerEntity p : world.getPlayers()) {
                fires += extinguishAround(world, p.getBlockPos());
                heal(p);
            }
        }
        return "Pause aktiv, Welle beendet, " + mobs + " Monster + " + tnt + " TNT entfernt, " + fires
            + " Feuer gelöscht, Spieler geheilt" + (dropped > 0 ? ", " + dropped + " wartende Befehle verworfen" : "")
            + ". Weiter mit /chaos resume.";
    }

    private static int extinguishAround(ServerWorld world, BlockPos center) {
        int count = 0;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dx = -FIRE_RADIUS; dx <= FIRE_RADIUS; dx++) {
            for (int dz = -FIRE_RADIUS; dz <= FIRE_RADIUS; dz++) {
                for (int dy = -8; dy <= 8; dy++) {
                    pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (world.getBlockState(pos).isIn(BlockTags.FIRE)) {
                        world.removeBlock(pos, false);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static void heal(ServerPlayerEntity p) {
        p.setHealth(p.getMaxHealth());
        p.getHungerManager().setFoodLevel(20);
        p.getHungerManager().setSaturationLevel(20f);
        p.extinguish();
        p.fallDistance = 0;
        for (StatusEffectInstance effect : new ArrayList<>(p.getStatusEffects())) {
            if (effect.getEffectType().getCategory() == StatusEffectCategory.HARMFUL) {
                p.removeStatusEffect(effect.getEffectType());
            }
        }
        StreamerShield.activate(p);
        p.getServerWorld().playSound(null, p.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE,
            SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 1.2f);
    }

    // ----- MS5 Selbsttest -----

    private static int selfTest(CommandContext<ServerCommandSource> ctx) {
        List<SelfTest.Check> checks = SelfTest.run(ctx.getSource().getServer());
        long fails = checks.stream().filter(c -> c.level() == SelfTest.Level.FAIL).count();
        long warns = checks.stream().filter(c -> c.level() == SelfTest.Level.WARN).count();
        ctx.getSource().sendFeedback(() -> Text.literal("§6§l=== Chaos-Selbsttest ==="), false);
        for (SelfTest.Check c : checks) {
            ctx.getSource().sendFeedback(c::toText, false);
        }
        String verdict = fails > 0 ? "§c✖ " + fails + " Fehler" + (warns > 0 ? ", " + warns + " Warnungen" : "") + " - nicht live gehen!"
            : warns > 0 ? "§e⚠ " + warns + " Warnungen - prüfen" : "§a✔ Alles grün - bereit für den Stream!";
        ctx.getSource().sendFeedback(() -> Text.literal(verdict), false);
        return fails > 0 ? 0 : 1;
    }

    // ----- MS7 Backups -----

    private static int backupNow(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource src = ctx.getSource();
        boolean started = BackupManager.create(src.getServer(), "manuell", text -> src.sendFeedback(() -> text, false));
        src.sendFeedback(() -> Text.literal(started ? "§e[Chaos] Backup läuft..." : "§c[Chaos] Es läuft bereits ein Backup."), false);
        return started ? 1 : 0;
    }

    private static int backupList(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource src = ctx.getSource();
        try {
            List<Path> list = BackupManager.list();
            if (list.isEmpty()) {
                src.sendFeedback(() -> Text.literal("§e[Chaos] Keine Backups vorhanden. §7/chaos backup"), false);
                return 0;
            }
            src.sendFeedback(() -> Text.literal("§6Backups (neueste zuerst) - Rollback: §f/chaos rollback <n>"), false);
            for (int i = 0; i < list.size(); i++) {
                Path p = list.get(i);
                long mb = java.nio.file.Files.size(p) / (1024 * 1024);
                int n = i + 1;
                src.sendFeedback(() -> Text.literal("§e" + n + ". §f" + p.getFileName() + " §7(" + mb + " MB)"), false);
            }
            if (BackupArchiver.readPending(BackupManager.backupDir()) != null) {
                src.sendFeedback(() -> Text.literal("§c⚠ Rollback ist für den nächsten Start vorgemerkt. §7/chaos rollback cancel"), false);
            }
            return 1;
        } catch (Exception e) {
            src.sendError(Text.literal("§cBackups nicht lesbar: " + e.getMessage()));
            return 0;
        }
    }

    private static int rollback(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource src = ctx.getSource();
        int n = IntegerArgumentType.getInteger(ctx, "n");
        try {
            List<Path> list = BackupManager.list();
            if (n > list.size()) {
                src.sendError(Text.literal("§cEs gibt nur " + list.size() + " Backups."));
                return 0;
            }
            Path zip = list.get(n - 1);
            String key = src.getName();
            long now = System.currentTimeMillis();
            String pendingZip = ROLLBACK_CONFIRM.get(key);
            Long t = ROLLBACK_CONFIRM_TIME.get(key);
            if (pendingZip == null || !pendingZip.equals(zip.toString()) || t == null || now - t > ROLLBACK_CONFIRM_MS) {
                ROLLBACK_CONFIRM.put(key, zip.toString());
                ROLLBACK_CONFIRM_TIME.put(key, now);
                src.sendFeedback(() -> Text.literal("§c§l[ROLLBACK] §cWelt auf §f" + zip.getFileName()
                    + " §czurücksetzen? Alles danach geht verloren. Zum Bestätigen §f/chaos rollback " + n
                    + " §cinnerhalb 10 s wiederholen."), false);
                return 1;
            }
            ROLLBACK_CONFIRM.remove(key);
            ROLLBACK_CONFIRM_TIME.remove(key);
            BackupArchiver.markPending(BackupManager.backupDir(), zip, BackupManager.worldDir(src.getServer()));
            src.sendFeedback(() -> Text.literal("§a[Chaos] Rollback auf §f" + zip.getFileName()
                + " §avorgemerkt. §eServer jetzt beenden und neu starten§a - die Welt wird beim Start ersetzt "
                + "(aktueller Stand landet in backups/pre-rollback-*). Abbrechen: /chaos rollback cancel"), true);
            ChaosMod.LOGGER.warn("Rollback vorgemerkt von {}: {}", key, zip);
            return 1;
        } catch (Exception e) {
            src.sendError(Text.literal("§cRollback fehlgeschlagen: " + e.getMessage()));
            return 0;
        }
    }

    private static int rollbackCancel(CommandContext<ServerCommandSource> ctx) {
        try {
            boolean removed = BackupArchiver.cancelPending(BackupManager.backupDir());
            ctx.getSource().sendFeedback(() -> Text.literal(removed
                ? "§a[Chaos] Vorgemerkter Rollback abgebrochen." : "§7[Chaos] Kein Rollback vorgemerkt."), true);
            return 1;
        } catch (Exception e) {
            ctx.getSource().sendError(Text.literal("§c" + e.getMessage()));
            return 0;
        }
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        GUARD.reset();
        PANIC_CONFIRM.clear();
        ROLLBACK_CONFIRM.clear();
        ROLLBACK_CONFIRM_TIME.clear();
    }
}
