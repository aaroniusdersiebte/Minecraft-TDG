package com.chaosstream;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.config.BalanceRegistry;
import com.chaosstream.network.NetworkHandler;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.entity.EntityType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

public class CommandHandler {

    /** Gültige Typen für /chaos test <type> (Streamer-Konsole, MS8) */
    public static final String[] TEST_SPAWN_TYPES = {
        "creeper", "lootbox", "tnt", "lightning", "food", "surprise", "support"
    };

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher,
                                CommandRegistryAccess registryAccess,
                                CommandManager.RegistrationEnvironment environment) {

        // /chaos add <amount>
        dispatcher.register(CommandManager.literal("chaos")
            .then(CommandManager.literal("add")
                .then(CommandManager.argument("amount", IntegerArgumentType.integer(1, 1000))
                    .executes(CommandHandler::addChaos)))
            .then(CommandManager.literal("set")
                .then(CommandManager.argument("amount", IntegerArgumentType.integer(0, 1000))
                    .executes(CommandHandler::setChaos)))
            .then(CommandManager.literal("reload")
                .executes(CommandHandler::reloadBalance))
            .then(CommandManager.literal("reset")
                .executes(CommandHandler::resetChaos))
            // MG8: Saison-Modus
            .then(CommandManager.literal("season")
                .executes(CommandHandler::seasonStatus)
                .then(CommandManager.literal("on").executes(ctx -> setSeason(ctx, true)))
                .then(CommandManager.literal("off").executes(ctx -> setSeason(ctx, false)))
                .then(CommandManager.literal("next").executes(CommandHandler::nextSeason))
                .then(CommandManager.literal("hall").executes(CommandHandler::seasonHall)))
            // MO8: Stream-Recap
            .then(CommandManager.literal("recap")
                .executes(ctx -> recap(ctx, false))
                .then(CommandManager.literal("new").executes(ctx -> recap(ctx, true))))
            // MG12: Tagesauftrag
            .then(CommandManager.literal("quest")
                .executes(ctx -> quest(ctx, "status"))
                .then(CommandManager.literal("new").executes(ctx -> quest(ctx, "new")))
                .then(CommandManager.literal("reset").executes(ctx -> quest(ctx, "reset")))
                .then(CommandManager.literal("on").executes(ctx -> quest(ctx, "on")))
                .then(CommandManager.literal("off").executes(ctx -> quest(ctx, "off"))))
            // MG9: Upgrade-Karten
            .then(CommandManager.literal("cards")
                .executes(ctx -> cards(ctx, "status"))
                .then(CommandManager.literal("start").executes(ctx -> cards(ctx, "start")))
                .then(CommandManager.literal("end").executes(ctx -> cards(ctx, "end")))
                .then(CommandManager.literal("reset").executes(ctx -> cards(ctx, "reset")))
                .then(CommandManager.literal("vote")
                    .then(CommandManager.argument("choice", IntegerArgumentType.integer(1, 3))
                        .executes(ctx -> cards(ctx, "vote")))))
            // MZ9: Zuschauer-Raider
            .then(CommandManager.literal("raid")
                .executes(ctx -> raid(ctx, "status"))
                .then(CommandManager.literal("reset").executes(ctx -> raid(ctx, "reset")))
                .then(CommandManager.literal("join")
                    .then(CommandManager.argument("name", StringArgumentType.word())
                        .executes(ctx -> raid(ctx, "join")))))
            // MG11: Fallenbau
            .then(CommandManager.literal("traps")
                .executes(ctx -> traps(ctx, "status"))
                .then(CommandManager.literal("build").executes(ctx -> traps(ctx, "build")))
                .then(CommandManager.literal("clear").executes(ctx -> traps(ctx, "clear")))
                .then(CommandManager.literal("sector")
                    .then(CommandManager.argument("direction", StringArgumentType.greedyString())
                        .executes(ctx -> traps(ctx, "sector")))))
            .then(CommandManager.literal("level")
                .executes(CommandHandler::getChaosLevel))
            // MP1: Tick-Profiler (ms pro Mod-Bereich, letzte 60 s)
            .then(CommandManager.literal("perf")
                .executes(com.chaosstream.util.TickProfiler::report)
                .then(CommandManager.literal("reset")
                    .executes(ctx -> {
                        com.chaosstream.util.TickProfiler.reset();
                        ctx.getSource().sendFeedback(() -> net.minecraft.text.Text.literal("§7Perf-Messwerte zurückgesetzt."), false);
                        return 1;
                    })))
            .then(CommandManager.literal("wave")
                .executes(CommandHandler::forceWave))
            .then(CommandManager.literal("forceboss")
                .executes(CommandHandler::forceBossWave))
            .then(CommandManager.literal("spawnsapper")
                .executes(CommandHandler::spawnSapper))
            .then(CommandManager.literal("night")
                .executes(CommandHandler::setNight))
            .then(CommandManager.literal("setvillage")
                .executes(CommandHandler::setVillage))
            .then(CommandManager.literal("setwall")
                .executes(context -> setWallBlueprint(context, 30))
                .then(CommandManager.argument("radius", IntegerArgumentType.integer(5, 128))
                    .executes(context -> setWallBlueprint(context,
                        IntegerArgumentType.getInteger(context, "radius")))))
            .then(CommandManager.literal("resetvillage")
                .executes(CommandHandler::resetVillage))
            .then(CommandManager.literal("newvillage")
                .executes(CommandHandler::newVillage))
            .then(CommandManager.literal("corehp")
                .executes(CommandHandler::getCoreHP))
            .then(CommandManager.literal("cleanbars")
                .executes(CommandHandler::cleanBossBars))
            .then(CommandManager.literal("givetower")
                .then(CommandManager.argument("type", StringArgumentType.word())
                    .executes(CommandHandler::giveTower)))
            .then(CommandManager.literal("givewatchtower")
                .executes(CommandHandler::giveWatchtower))
            .then(CommandManager.literal("removetower")
                .executes(CommandHandler::removeTower))
            .then(CommandManager.literal("listtowers")
                .executes(CommandHandler::listTowers))
            .then(CommandManager.literal("cleartowers")
                .executes(CommandHandler::clearTowers))
            .then(CommandManager.literal("leaderboard")
                .executes(context -> showLeaderboard(context, "damage"))
                .then(CommandManager.argument("type", StringArgumentType.word())
                    .executes(context -> showLeaderboard(context,
                        StringArgumentType.getString(context, "type")))))
            .then(CommandManager.literal("scoreboard")
                .executes(CommandHandler::toggleScoreboard))
            .then(CommandManager.literal("setworkplace")
                .then(CommandManager.argument("class", StringArgumentType.word())
                    .executes(CommandHandler::setWorkplace)))
            .then(CommandManager.literal("setup_workplaces")
                .executes(CommandHandler::setupWorkplaces))
            .then(CommandManager.literal("expedition")
                .then(CommandManager.literal("setgate")
                    .executes(CommandHandler::setExpeditionGate)))
            .then(CommandManager.literal("reset-economy")
                .executes(CommandHandler::resetEconomy))
            .then(CommandManager.literal("clearnpcs")
                .executes(CommandHandler::clearAllNPCs))
            .then(CommandManager.literal("assign_follower")
                .then(CommandManager.argument("viewer_name", StringArgumentType.string())
                    .executes(CommandHandler::assignFollower)))
            .then(CommandManager.literal("unassign_follower")
                .then(CommandManager.argument("viewer_name", StringArgumentType.string())
                    .executes(CommandHandler::unassignFollower)))
            .then(CommandManager.literal("follower_inventory")
                .then(CommandManager.argument("viewer_name", StringArgumentType.string())
                    .executes(CommandHandler::followerInventory)))
            .then(CommandManager.literal("waves")
                .then(CommandManager.literal("on")
                    .executes(ctx -> setWaves(ctx, true)))
                .then(CommandManager.literal("off")
                    .executes(ctx -> setWaves(ctx, false))))
            .then(CommandManager.literal("speed")
                .then(CommandManager.literal("on")
                    .executes(ctx -> setSpeed(ctx, true)))
                .then(CommandManager.literal("off")
                    .executes(ctx -> setSpeed(ctx, false)))
                .then(CommandManager.literal("baseline")
                    .then(CommandManager.argument("value", DoubleArgumentType.doubleArg(0.1, 10000.0))
                        .executes(CommandHandler::setSpeedBaseline)))
                .then(CommandManager.literal("status")
                    .executes(CommandHandler::speedStatus)))
            .then(CommandManager.literal("autodrop")
                .then(CommandManager.literal("on")
                    .executes(ctx -> setAutoDrop(ctx, true)))
                .then(CommandManager.literal("off")
                    .executes(ctx -> setAutoDrop(ctx, false))))
            // MO4/MO5/MO2: Show-Einstellungen (Lautstärke, Portal-Ambient, Partikel, Ticker-Actionbar)
            .then(CommandManager.literal("sound")
                .then(CommandManager.literal("portal")
                    .then(CommandManager.literal("on").executes(ctx -> setPortalSound(ctx, true)))
                    .then(CommandManager.literal("off").executes(ctx -> setPortalSound(ctx, false))))
                .then(CommandManager.argument("percent", IntegerArgumentType.integer(0, 100))
                    .executes(CommandHandler::setSoundVolume)))
            .then(CommandManager.literal("particles")
                .then(CommandManager.literal("low").executes(ctx -> setParticles(ctx, "low")))
                .then(CommandManager.literal("medium").executes(ctx -> setParticles(ctx, "medium")))
                .then(CommandManager.literal("high").executes(ctx -> setParticles(ctx, "high"))))
            .then(CommandManager.literal("ticker")
                .then(CommandManager.literal("on").executes(ctx -> setTickerActionbar(ctx, true)))
                .then(CommandManager.literal("off").executes(ctx -> setTickerActionbar(ctx, false))))
            // MS8 Streamer-Konsole: Pause, Chaos senken, Test-Spawns
            .then(CommandManager.literal("pause")
                .executes(ctx -> setPaused(ctx, true)))
            .then(CommandManager.literal("resume")
                .executes(ctx -> setPaused(ctx, false)))
            .then(CommandManager.literal("remove")
                .then(CommandManager.argument("amount", IntegerArgumentType.integer(1, 1000))
                    .executes(CommandHandler::removeChaos)))
            .then(CommandManager.literal("test")
                .then(CommandManager.argument("type", StringArgumentType.word())
                    .suggests((ctx, builder) -> {
                        for (String t : TEST_SPAWN_TYPES) builder.suggest(t);
                        return builder.buildFuture();
                    })
                    .executes(CommandHandler::testSpawn)))
        );
    }

    /** MO8: /chaos recap [new] */
    private static int recap(CommandContext<ServerCommandSource> context, boolean startNew) {
        var manager = com.chaosstream.recap.RecapManager.getInstance();
        var export = startNew ? manager.startNew() : manager.export();
        String message = export == null
            ? "§7Stream-Recap: noch nichts zu berichten."
            : "§6Stream-Recap wird geschrieben nach:\n§f" + export.html().getAbsolutePath()
                + "\n§f" + export.discord().getAbsolutePath();
        if (startNew) message += "\n§7Neuer Recap begonnen.";
        String text = message;
        context.getSource().sendFeedback(() -> Text.literal(text), false);
        return 1;
    }

    /** MG8: /chaos season */
    private static int seasonStatus(CommandContext<ServerCommandSource> context) {
        var season = com.chaosstream.season.SeasonManager.getInstance();
        var state = season.getState();
        String text = !state.enabled
            ? "§7Saison-Modus aus (Endlosmodus). Einschalten: /chaos season on"
            : "§6Saison " + state.number + " §7- Nächte " + state.nightsCompleted + "/" + season.nightsPerSeason()
                + ", Stufe " + state.difficulty + ", Siege " + state.wins + "/" + state.played
                + "\n§7Start-Boni: " + season.describeBonuses();
        context.getSource().sendFeedback(() -> Text.literal(text), false);
        return 1;
    }

    private static int setSeason(CommandContext<ServerCommandSource> context, boolean enabled) {
        com.chaosstream.season.SeasonManager.getInstance().setEnabled(enabled);
        context.getSource().sendFeedback(() -> Text.literal(enabled
            ? "§aSaison-Modus an." : "§eSaison-Modus aus - Endlosnächte."), true);
        return 1;
    }

    private static int nextSeason(CommandContext<ServerCommandSource> context) {
        var season = com.chaosstream.season.SeasonManager.getInstance();
        String error = !season.isEnabled() ? "Saison-Modus ist aus."
            : season.startAfterVictory(context.getSource().getServer());
        if (error != null) {
            context.getSource().sendError(Text.literal("§c" + error));
            return 0;
        }
        return 1;
    }

    private static int seasonHall(CommandContext<ServerCommandSource> context) {
        var history = com.chaosstream.season.SeasonManager.getInstance().getState().history;
        ServerCommandSource source = context.getSource();
        if (history.isEmpty()) {
            source.sendFeedback(() -> Text.literal("§7Die Ruhmeshalle ist noch leer."), false);
            return 1;
        }
        source.sendFeedback(() -> Text.literal("§6§l═══ RUHMESHALLE ═══"), false);
        for (int i = history.size() - 1; i >= Math.max(0, history.size() - 5); i--) {
            var entry = history.get(i);
            String line = (entry.won ? "§a🏆 " : "§c💀 ") + "Saison " + entry.number + " §7- " + entry.nights
                + " Nächte, Stufe " + entry.difficulty
                + (entry.defenders.isEmpty() ? "" : " §8| §e" + String.join(", ", entry.defenders));
            source.sendFeedback(() -> Text.literal(line), false);
        }
        return 1;
    }

    /** MP8: /chaos reload – chaos-balance.json (und chaos-safety.json) neu einlesen */
    private static int reloadBalance(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source = context.getSource();
        BalanceConfig.LoadResult result = BalanceConfig.reload();
        com.chaosstream.safety.StreamSafetyConfig.reload();

        java.util.List<String> warnings = new java.util.ArrayList<>(result.warnings());
        if (result.ok()) {
            warnings.addAll(BalanceRegistry.validate(BalanceConfig.get()));
        }
        warnings.forEach(warning -> source.sendFeedback(() -> Text.literal("§e[Chaos] " + warning), false));

        if (!result.ok()) {
            source.sendError(Text.literal("[Chaos] Balancing NICHT neu geladen - alte Werte bleiben aktiv."));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("§a[Chaos] Balancing neu geladen. §7Kosten/Türme sofort, "
            + "Wellen/Themen ab der nächsten Nacht, Klassen-HP ab dem nächsten Spawn."), false);
        return 1;
    }

    private static int addChaos(CommandContext<ServerCommandSource> context) {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        chaosManager.addChaos(amount);

        context.getSource().sendFeedback(
            () -> Text.literal("§aAdded " + amount + " chaos. Current level: §e" + chaosManager.getChaosLevel()),
            true
        );

        return 1;
    }

    private static int setChaos(CommandContext<ServerCommandSource> context) {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        ChaosManager chaosManager = ChaosMod.getChaosManager();

        // Reset first, then add
        chaosManager.reset();
        if (amount > 0) {
            chaosManager.addChaos(amount);
        }

        context.getSource().sendFeedback(
            () -> Text.literal("§aChaos level set to: §e" + amount),
            true
        );

        return 1;
    }

    private static int resetChaos(CommandContext<ServerCommandSource> context) {
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        chaosManager.reset();

        context.getSource().sendFeedback(
            () -> Text.literal("§aChaos level reset to 0"),
            true
        );

        return 1;
    }

    private static int getChaosLevel(CommandContext<ServerCommandSource> context) {
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        int level = chaosManager.getChaosLevel();
        int total = chaosManager.getTotalChaos();
        double multiplier = chaosManager.getSpawnMultiplier();

        context.getSource().sendFeedback(
            () -> Text.literal("§e=== Chaos Stats ===\n" +
                "§aCurrent Level: §e" + level + "\n" +
                "§aTotal Accumulated: §e" + total + "\n" +
                "§aSpawn Multiplier: §e" + String.format("%.2f", multiplier) + "x"),
            false
        );

        return 1;
    }

    private static int forceWave(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            ChaosManager chaosManager = ChaosMod.getChaosManager();
            SpawnHandler spawnHandler = ChaosMod.getSpawnHandler();

            int chaosLevel = chaosManager.getChaosLevel();
            if (chaosLevel <= 0) {
                context.getSource().sendError(
                    Text.literal("§cChaos level is 0! Use '/chaos add <amount>' first.")
                );
                return 0;
            }

            spawnHandler.getWaveManager().forceStartWave(
                player.getServerWorld(),
                player,
                chaosLevel
            );

            context.getSource().sendFeedback(
                () -> Text.literal("§c§lForcing wave spawn with chaos level: §e" + chaosLevel),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error forcing wave", e);
            return 0;
        }
    }

    private static int forceBossWave(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            ChaosManager chaosManager = ChaosMod.getChaosManager();
            SpawnHandler spawnHandler = ChaosMod.getSpawnHandler();

            int chaosLevel = Math.max(1, chaosManager.getChaosLevel());

            spawnHandler.getWaveManager().forceStartBossWave(
                player.getServerWorld(),
                player,
                chaosLevel
            );

            context.getSource().sendFeedback(
                () -> Text.literal("§4§lForcing boss wave (Wave 5) with chaos level: §e" + chaosLevel),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error forcing boss wave", e);
            return 0;
        }
    }

    private static int setNight(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();

            // Set time to 13000 (night start)
            player.getServerWorld().setTimeOfDay(13000);

            context.getSource().sendFeedback(
                () -> Text.literal("§aTime set to night (13000). Chaos waves will begin!"),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            return 0;
        }
    }

    private static int spawnSapper(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            var world = player.getServerWorld();

            BlockPos basePos = player.getBlockPos().add(3, 0, 3);
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, basePos.getX(), basePos.getZ());
            BlockPos spawnPos = new BlockPos(basePos.getX(), y, basePos.getZ());

            SpawnUtils.spawnMob(world, EntityType.CREEPER, spawnPos);

            context.getSource().sendFeedback(
                () -> Text.literal("§a[TD] Sapper-Creeper gespawnt bei " + spawnPos.toShortString()),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error spawning sapper", e);
            return 0;
        }
    }

    private static int setVillage(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            VillageManager villageManager = ChaosMod.getVillageManager();

            // Set village core at player's current position
            villageManager.setVillageCore(player.getBlockPos());

            context.getSource().sendFeedback(
                () -> Text.literal("§a§lVillage core set at: §e" + player.getBlockPos().toShortString() +
                    "\n§aCore HP: §e" + villageManager.getCoreHP() + "/" + villageManager.getMaxCoreHP()),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error setting village", e);
            return 0;
        }
    }

    /** MG12: /chaos quest [new|reset|on|off] – "reset" verwirft, tagsüber folgt sofort ein neuer. */
    private static int quest(CommandContext<ServerCommandSource> context, String action) {
        var manager = com.chaosstream.quest.DailyQuestManager.getInstance();
        ServerCommandSource source = context.getSource();
        switch (action) {
            case "new" -> manager.drawNew(source.getServer());
            case "reset" -> manager.reset();
            case "on" -> manager.setEnabled(true);
            case "off" -> manager.setEnabled(false);
            default -> {
            }
        }
        String quest = manager.describe();
        source.sendFeedback(() -> Text.literal("§bTagesauftrag: §f" + (quest != null ? quest : "keiner")), false);
        return 1;
    }

    /** MG9: /chaos cards [start|end|reset|vote n] */
    private static int cards(CommandContext<ServerCommandSource> context, String action) {
        var manager = com.chaosstream.cards.UpgradeCardManager.getInstance();
        ServerCommandSource source = context.getSource();
        boolean ok = switch (action) {
            case "start" -> !manager.isOpen() && manager.startRound(source.getServer());
            case "end" -> manager.resolve(source.getServer()) != null;
            case "reset" -> {
                manager.reset(source.getServer());
                yield true;
            }
            case "vote" -> manager.vote(source.getName(), IntegerArgumentType.getInteger(context, "choice"));
            default -> true;
        };
        if (!ok) {
            source.sendError(Text.literal("§cNicht möglich (Abstimmung läuft schon, keine offen oder alle Karten voll)."));
            return 0;
        }
        var json = manager.toJson();
        StringBuilder text = new StringBuilder("§6Upgrade-Karten: §f")
            .append(json.get("open").getAsBoolean()
                ? "Abstimmung läuft (" + json.get("remaining_seconds").getAsLong() + " s)" : "keine Abstimmung");
        json.getAsJsonArray("active").forEach(e -> text.append("\n§7- ")
            .append(e.getAsJsonObject().get("title").getAsString())
            .append(" x").append(e.getAsJsonObject().get("count").getAsInt()));
        source.sendFeedback(() -> Text.literal(text.toString()), false);
        return 1;
    }

    private static int raid(CommandContext<ServerCommandSource> context, String action) {
        var manager = com.chaosstream.raid.RaidManager.getInstance();
        ServerCommandSource source = context.getSource();
        if (action.equals("reset")) {
            manager.clearScores();
        } else if (action.equals("join")) {
            var result = manager.join(StringArgumentType.getString(context, "name"));
            source.sendFeedback(() -> Text.literal("§7Raider-Anmeldung: " + result), false);
        }
        var json = manager.toJson();
        source.sendFeedback(() -> Text.literal("§c⚔ Raider: §f" + json.get("waiting").getAsInt() + " wartend, "
            + json.get("active").getAsInt() + " im Angriff"), false);
        int rank = 1;
        for (var score : manager.top(10)) {
            String line = "§7" + rank++ + ". §f" + score.name + " §c☠" + score.kills + " §8(" + score.raids + " Raids)";
            source.sendFeedback(() -> Text.literal(line), false);
        }
        return 1;
    }

    private static int traps(CommandContext<ServerCommandSource> context, String action) {
        var manager = com.chaosstream.trap.TrapManager.getInstance();
        ServerCommandSource source = context.getSource();
        switch (action) {
            case "build" -> {
                int built = manager.buildAll(source.getServer().getOverworld());
                source.sendFeedback(() -> Text.literal("§a" + built + " Fallen gesetzt."), true);
            }
            case "clear" -> manager.clear(source.getServer());
            case "sector" -> {
                var sector = com.chaosstream.trap.TrapSector.parse(StringArgumentType.getString(context, "direction"));
                if (sector == null) {
                    source.sendError(Text.literal("§cRichtung: nord, nordost, ost, südost, süd, südwest, west, nordwest"));
                    return 0;
                }
                manager.setSector(source.getServer(), sector);
            }
            default -> {
            }
        }
        var json = manager.toJson();
        source.sendFeedback(() -> Text.literal("§6Fallen: §f" + json.get("count").getAsInt() + "/"
            + json.get("max").getAsInt() + " §7| Richtung: "
            + (json.get("sector").isJsonNull() ? "noch keine" : json.get("sector").getAsString())), false);
        return 1;
    }

    /**
     * MG4: Weicher Neustart nach Game-Over (/chaos newvillage, auch Chat-Knopf "[Neues Dorf]").
     * NPCs/Türme/Upgrades bleiben, Ressourcen -50%.
     *
     * @param context Command-Kontext
     * @return 1 bei Erfolg, 0 bei Fehler
     */
    private static int newVillage(CommandContext<ServerCommandSource> context) {
        String error = GameOverManager.getInstance().startNewVillage(context.getSource().getServer());
        if (error != null) {
            context.getSource().sendError(Text.literal("§c" + error));
            return 0;
        }
        context.getSource().sendFeedback(() -> Text.literal("§aNeues Dorf gestartet."), true);
        return 1;
    }

    private static int resetVillage(CommandContext<ServerCommandSource> context) {
        VillageManager villageManager = ChaosMod.getVillageManager();
        villageManager.resetVillage();

        context.getSource().sendFeedback(
            () -> Text.literal("§aVillage reset! Use '/chaos setvillage' to create a new village core."),
            true
        );

        return 1;
    }

    private static int setWallBlueprint(CommandContext<ServerCommandSource> context, int radius) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            VillageManager villageManager = ChaosMod.getVillageManager();
            var world = player.getServerWorld();

            BlockPos center = villageManager.hasVillageCore()
                ? villageManager.getVillageCorePos()
                : player.getBlockPos();

            WallBlueprintManager.getInstance().setBlueprintFromWorld(world, center, radius);

            context.getSource().sendFeedback(
                () -> Text.literal("§a[TD] Wall-Blueprint gespeichert (Radius " + radius + ", Center "
                    + center.toShortString() + ")"),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error saving wall blueprint", e);
            return 0;
        }
    }

    private static int getCoreHP(CommandContext<ServerCommandSource> context) {
        VillageManager villageManager = ChaosMod.getVillageManager();

        if (!villageManager.hasVillageCore()) {
            context.getSource().sendError(
                Text.literal("§cNo village core set! Use '/chaos setvillage' to create one.")
            );
            return 0;
        }

        int hp = villageManager.getCoreHP();
        int maxHP = villageManager.getMaxCoreHP();
        boolean gameOver = villageManager.isGameOver();

        String status = gameOver ? "§c§lDESTROYED" : "§a§lOK";

        context.getSource().sendFeedback(
            () -> Text.literal("§e=== Village Core Status ===\n" +
                "§aLocation: §e" + villageManager.getVillageCorePos().toShortString() + "\n" +
                "§aCore HP: §e" + hp + "/" + maxHP + "\n" +
                "§aStatus: " + status),
            false
        );

        return 1;
    }

    private static int cleanBossBars(CommandContext<ServerCommandSource> context) {
        try {
            // Remove all custom boss bars with chaosstream namespace
            var server = context.getSource().getServer();
            var manager = server.getBossBarManager();

            // Remove core HP bar
            var coreId = new net.minecraft.util.Identifier("chaosstream", "core_hp");
            var coreBar = manager.get(coreId);
            if (coreBar != null) {
                manager.remove(coreBar);
            }

            context.getSource().sendFeedback(
                () -> net.minecraft.text.Text.literal("§aAll Chaos Stream boss bars removed! They will be recreated automatically."),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(net.minecraft.text.Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error cleaning boss bars", e);
            return 0;
        }
    }

    private static int giveWatchtower(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();

            var watchtowerItem = WatchtowerItemHelper.createWatchtowerItem();
            player.giveItemStack(watchtowerItem);

            context.getSource().sendFeedback(
                () -> Text.literal("§a[TD] Given Wachturm Kit!")
                    .append("\n§eCost: §f" + WatchtowerItemHelper.getCostDescription())
                    .append("\n§eRight-click on ground to place!"),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error giving watchtower", e);
            return 0;
        }
    }

    private static int giveTower(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            String typeStr = StringArgumentType.getString(context, "type");

            // Parse tower type
            TowerType type = TowerType.fromString(typeStr);
            if (type == null) {
                String validTypes = java.util.Arrays.stream(TowerType.values())
                    .map(TowerType::getId)
                    .collect(java.util.stream.Collectors.joining(", "));
                context.getSource().sendError(
                    Text.literal("§cInvalid tower type! Valid types: " + validTypes)
                );
                return 0;
            }

            // Create and give tower item
            var towerItem = TowerItemHelper.createTowerItem(type);
            player.giveItemStack(towerItem);

            context.getSource().sendFeedback(
                () -> Text.literal("§a[TD] Given " + type.getDisplayName() + " Kit!")
                    .append("\n§eCost: §f" + TowerItemHelper.getCostDescription(type))
                    .append("\n§eRight-click on ground to place!"),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error giving tower", e);
            return 0;
        }
    }

    private static int removeTower(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            TowerManager towerManager = ChaosMod.getTowerManager();

            var pos = player.getBlockPos();

            // Check in 3x3 area around player
            boolean removed = false;
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    var checkPos = pos.add(x, 0, z);
                    if (towerManager.removeTower(checkPos)) {
                        // Remove blocks
                        var world = player.getServerWorld();
                        for (int y = 0; y <= 3; y++) {
                            world.removeBlock(checkPos.up(y), false);
                        }

                        context.getSource().sendFeedback(
                            () -> Text.literal("§a[TD] Tower removed at: " + checkPos.toShortString()),
                            true
                        );
                        removed = true;
                        break;
                    }
                }
                if (removed) break;
            }

            if (!removed) {
                context.getSource().sendError(
                    Text.literal("§c[TD] No tower found nearby! Stand next to a tower.")
                );
                return 0;
            }

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error removing tower", e);
            return 0;
        }
    }

    private static int listTowers(CommandContext<ServerCommandSource> context) {
        TowerManager towerManager = ChaosMod.getTowerManager();
        var towers = towerManager.getAllTowers();

        if (towers.isEmpty()) {
            context.getSource().sendFeedback(
                () -> Text.literal("§e[TD] No towers placed yet!"),
                false
            );
            return 1;
        }

        StringBuilder message = new StringBuilder("§e=== Tower Defense - Towers ===\n");
        message.append("§aTotal Towers: §e").append(towers.size()).append("\n\n");

        int archerCount = 0;
        int cannonCount = 0;

        for (Tower tower : towers) {
            if (tower.getType() == TowerType.ARCHER) archerCount++;
            else if (tower.getType() == TowerType.CANNON) cannonCount++;
        }

        message.append("§aArcher Towers: §e").append(archerCount).append("\n");
        message.append("§aCannon Towers: §e").append(cannonCount).append("\n\n");

        message.append("§7Use /chaos removetower to remove a tower");

        String finalMessage = message.toString();
        context.getSource().sendFeedback(
            () -> Text.literal(finalMessage),
            false
        );

        return 1;
    }

    private static int clearTowers(CommandContext<ServerCommandSource> context) {
        try {
            TowerManager towerManager = ChaosMod.getTowerManager();
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();

            var towers = towerManager.getAllTowers();
            int count = towers.size();

            // Remove tower blocks from world
            var world = player.getServerWorld();
            for (Tower tower : towers) {
                var pos = tower.getPosition();
                for (int y = 0; y <= 3; y++) {
                    world.removeBlock(pos.up(y), false);
                }
            }

            // Clear all towers
            towerManager.clearAllTowers();

            context.getSource().sendFeedback(
                () -> Text.literal("§a[TD] All towers cleared! (Removed " + count + " towers)"),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error clearing towers", e);
            return 0;
        }
    }

    private static int showLeaderboard(CommandContext<ServerCommandSource> context, String typeStr) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            StatsManager statsManager = ChaosMod.getStatsManager();

            // Parse type
            StatsManager.LeaderboardType type = StatsManager.LeaderboardType.fromString(typeStr);

            // Zeige Top 10
            statsManager.showLeaderboard(player, type, 10);

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error showing leaderboard", e);
            return 0;
        }
    }

    private static int toggleScoreboard(CommandContext<ServerCommandSource> context) {
        try {
            ScoreboardManager scoreboardManager = ChaosMod.getScoreboardManager();
            var server = context.getSource().getServer();

            boolean enabled = scoreboardManager.toggle(server);

            String status = enabled ? "§aaktiviert" : "§cdeaktiviert";
            context.getSource().sendFeedback(
                () -> Text.literal("§6Live-Scoreboard " + status + "!"),
                true
            );

            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error toggling scoreboard", e);
            return 0;
        }
    }

    // ===== EXPEDITION SYSTEM COMMANDS =====

    /**
     * Setzt den Expeditions-Marker auf die Spieler-Position (analog setworkplace)
     * Usage: /chaos expedition setgate
     */
    private static int setExpeditionGate(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            BlockPos pos = player.getBlockPos();

            com.chaosstream.npc.expedition.ExpeditionManager.getInstance().setGate(pos);

            context.getSource().sendFeedback(
                () -> Text.literal(String.format("§a✓ Expeditions-Marker gesetzt bei X: %d, Y: %d, Z: %d",
                    pos.getX(), pos.getY(), pos.getZ())),
                true
            );
            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error setting expedition gate", e);
            return 0;
        }
    }

    // ===== ECONOMY SYSTEM COMMANDS =====

    /**
     * Setzt Arbeitsplatz für NPC-Klasse
     * Usage: /chaos setworkplace <klasse>
     */
    private static int setWorkplace(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            String className = StringArgumentType.getString(context, "class");

            // Parse NPC-Klasse
            com.chaosstream.npc.NPCClass npcClass = com.chaosstream.npc.NPCClass.parseRole(className);

            if (npcClass == null) {
                context.getSource().sendError(
                    Text.literal("§c✗ Ungültige Klasse! Gültige Klassen: fighter, gatherer, crafter, healer")
                );
                return 0;
            }

            // Setze Arbeitsplatz auf Spieler-Position
            BlockPos pos = player.getBlockPos();
            com.chaosstream.economy.WorkplaceManager workplaceManager = com.chaosstream.economy.WorkplaceManager.getInstance();
            workplaceManager.setWorkplace(npcClass, pos);

            context.getSource().sendFeedback(
                () -> Text.literal(String.format("§a✓ Arbeitsplatz für %s%s §agesetzt bei X: %d, Y: %d, Z: %d",
                    npcClass.getColorCode(),
                    npcClass.getDisplayName(),
                    pos.getX(),
                    pos.getY(),
                    pos.getZ())),
                true
            );

            ChaosMod.LOGGER.info("Workplace for {} set at {}", npcClass.getDisplayName(), pos);
            return 1;

        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error setting workplace", e);
            return 0;
        }
    }

    /**
     * Automatische Einrichtung aller Arbeitsplätze um den Village Core
     * Platziert sie in einem Kreis mit Radius 5
     */
    private static int setupWorkplaces(CommandContext<ServerCommandSource> context) {
        try {
            ServerCommandSource source = context.getSource();
            net.minecraft.server.world.ServerWorld world = source.getWorld();
            VillageManager villageManager = ChaosMod.getVillageManager();

            if (!villageManager.hasVillageCore()) {
                source.sendError(Text.literal("§cKein Village Core gesetzt! Nutze zuerst /chaos setvillage"));
                return 0;
            }

            BlockPos corePos = villageManager.getVillageCorePos();
            com.chaosstream.economy.WorkplaceManager workplaceManager = com.chaosstream.economy.WorkplaceManager.getInstance();
            com.chaosstream.npc.NPCClass[] classes =
                com.chaosstream.npc.NPCClass.baseClasses().toArray(new com.chaosstream.npc.NPCClass[0]);

            double radius = 5.0;
            double angleStep = 2.0 * Math.PI / classes.length;

            source.sendFeedback(() -> Text.literal("§eRichte Arbeitsplätze ein..."), false);

            for (int i = 0; i < classes.length; i++) {
                com.chaosstream.npc.NPCClass npcClass = classes[i];
                double angle = i * angleStep;

                int dx = (int) (Math.cos(angle) * radius);
                int dz = (int) (Math.sin(angle) * radius);

                BlockPos workPos = corePos.add(dx, 0, dz);
                // Passe Y-Höhe an (Boden finden)
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, workPos.getX(), workPos.getZ());
                workPos = new BlockPos(workPos.getX(), y, workPos.getZ());

                // Setze Workplace
                workplaceManager.setWorkplace(npcClass, workPos);

                // Setze Block zur Visualisierung (optional)
                net.minecraft.block.Block block = switch (npcClass.getRole()) {
                    case FIGHTER -> net.minecraft.block.Blocks.TARGET;
                    case GATHERER -> net.minecraft.block.Blocks.COMPOSTER;
                    case CRAFTER -> net.minecraft.block.Blocks.CRAFTING_TABLE;
                    case HEALER -> net.minecraft.block.Blocks.RED_WOOL;
                };

                world.setBlockState(workPos, block.getDefaultState());

                // Spawn Partikel
                world.spawnParticles(net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER,
                    workPos.getX() + 0.5, workPos.getY() + 1.2, workPos.getZ() + 0.5,
                    10, 0.3, 0.3, 0.3, 0.1);

                final BlockPos finalWorkPos = workPos;
                source.sendFeedback(() -> Text.literal(String.format("§aSetze %s%s §abei %s",
                    npcClass.getColorCode(), npcClass.getDisplayName(), finalWorkPos.toShortString())), false);
            }

            source.sendFeedback(() -> Text.literal("§a✓ Alle Arbeitsplätze eingerichtet!"), true);
            return 1;

        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error setting up workplaces", e);
            return 0;
        }
    }

    /**
     * Setzt alle Ressourcen auf 0 (für Testing)
     * Usage: /chaos reset-economy
     */
    private static int resetEconomy(CommandContext<ServerCommandSource> context) {
        try {
            com.chaosstream.economy.ResourceManager resourceManager = com.chaosstream.economy.ResourceManager.getInstance();
            resourceManager.resetAllResources();

            context.getSource().sendFeedback(
                () -> Text.literal("§a✓ Economy zurückgesetzt! Alle Ressourcen auf 0."),
                true
            );

            ChaosMod.LOGGER.info("Economy reset - all resources set to 0");
            return 1;

        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error resetting economy", e);
            return 0;
        }
    }

    /**
     * Entfernt ALLE NPCs aus der Welt (auch aktive!)
     * Nützlich zum Cleanup nach einer Session
     */
    private static int clearAllNPCs(CommandContext<ServerCommandSource> context) {
        try {
            ServerCommandSource source = context.getSource();
            net.minecraft.server.world.ServerWorld world = source.getWorld();

            int removed = 0;
            java.util.List<net.minecraft.entity.passive.VillagerEntity> toRemove = new java.util.ArrayList<>();

            // Finde alle Villager mit Custom-Namen (Worker-NPCs)
            for (net.minecraft.entity.Entity entity : world.iterateEntities()) {
                if (entity instanceof net.minecraft.entity.passive.VillagerEntity villager) {
                    if (villager.getCustomName() != null) {
                        toRemove.add(villager);
                    }
                }
            }

            // Entferne alle gefundenen NPCs
            for (net.minecraft.entity.passive.VillagerEntity villager : toRemove) {
                String name = villager.getCustomName() != null
                    ? villager.getCustomName().getString()
                    : "Unnamed";
                ChaosMod.LOGGER.info("Entferne NPC: {} (UUID: {})", name, villager.getUuid());
                villager.discard();
                removed++;
            }

            // Setze alle Workers auf INACTIVE
            com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();
            for (com.chaosstream.npc.WorkerNPC worker : npcManager.getAllWorkers()) {
                if (worker.getState() == com.chaosstream.npc.WorkerNPC.WorkerState.ACTIVE) {
                    worker.setState(com.chaosstream.npc.WorkerNPC.WorkerState.INACTIVE);
                }
            }
            npcManager.saveNPCs();

            // Final-Kopie für Lambda
            final int finalRemoved = removed;
            source.sendFeedback(
                () -> Text.literal("§a✓ Alle NPCs entfernt: " + finalRemoved + " NPCs").formatted(Formatting.GREEN),
                true
            );

            ChaosMod.LOGGER.info("Alle NPCs entfernt: {} NPCs", removed);
            return 1;

        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error clearing NPCs", e);
            return 0;
        }
    }

    // ===========================
    // FOLLOWER-COMMANDS
    // ===========================

    private static int assignFollower(CommandContext<ServerCommandSource> context) {
        try {
            String viewerName = StringArgumentType.getString(context, "viewer_name");
            ServerPlayerEntity player = context.getSource().getPlayer();

            com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();
            com.chaosstream.npc.WorkerNPC worker = npcManager.getWorkerByViewerName(viewerName);

            if (worker == null) {
                context.getSource().sendError(Text.literal("§cWorker nicht gefunden: " + viewerName));
                return 0;
            }

            boolean success = com.chaosstream.npc.FollowerManager.getInstance().assignFollower(player, worker.getUuid());
            if (success) {
                context.getSource().sendFeedback(
                    () -> Text.literal("§a[Follower] " + viewerName + " folgt dir jetzt!"),
                    false
                );
                return 1;
            } else {
                context.getSource().sendError(Text.literal("§cKonnte Follower nicht zuweisen (Max: 3)"));
                return 0;
            }
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error assigning follower", e);
            return 0;
        }
    }

    private static int unassignFollower(CommandContext<ServerCommandSource> context) {
        try {
            String viewerName = StringArgumentType.getString(context, "viewer_name");

            com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();
            com.chaosstream.npc.WorkerNPC worker = npcManager.getWorkerByViewerName(viewerName);

            if (worker == null) {
                context.getSource().sendError(Text.literal("§cWorker nicht gefunden: " + viewerName));
                return 0;
            }

            if (!worker.isFollowing()) {
                context.getSource().sendError(Text.literal("§c" + viewerName + " ist kein Follower"));
                return 0;
            }

            com.chaosstream.npc.FollowerManager.getInstance().unassignFollower(worker.getUuid(), true);
            context.getSource().sendFeedback(
                () -> Text.literal("§a[Follower] " + viewerName + " entlassen!"),
                false
            );
            return 1;

        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error unassigning follower", e);
            return 0;
        }
    }

    private static int followerInventory(CommandContext<ServerCommandSource> context) {
        try {
            String viewerName = StringArgumentType.getString(context, "viewer_name");

            com.chaosstream.npc.NPCManager npcManager = com.chaosstream.npc.NPCManager.getInstance();
            com.chaosstream.npc.WorkerNPC worker = npcManager.getWorkerByViewerName(viewerName);

            if (worker == null || !worker.isFollowing()) {
                context.getSource().sendError(Text.literal("§cKein Follower mit diesem Namen"));
                return 0;
            }

            java.util.Map<com.chaosstream.economy.ResourceType, Integer> inv = worker.getFollowerInventory();
            if (inv.isEmpty()) {
                context.getSource().sendFeedback(
                    () -> Text.literal("§7Inventar von " + viewerName + " ist leer"),
                    false
                );
                return 1;
            }

            context.getSource().sendFeedback(
                () -> Text.literal("§a[Follower] Inventar von " + viewerName + ":"),
                false
            );

            for (java.util.Map.Entry<com.chaosstream.economy.ResourceType, Integer> entry : inv.entrySet()) {
                String line = String.format("  §7- §f%dx %s%s",
                    entry.getValue(),
                    entry.getKey().getColorCode(),
                    entry.getKey().getDisplayName()
                );
                context.getSource().sendFeedback(() -> Text.literal(line), false);
            }

            return 1;

        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error showing follower inventory", e);
            return 0;
        }
    }

    private static int setWaves(CommandContext<ServerCommandSource> context, boolean enabled) {
        ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
        settings.setWavesEnabled(enabled);

        String status = enabled ? "§aAKTIVIERT" : "§cDEAKTIVIERT";
        context.getSource().sendFeedback(
            () -> Text.literal("§e[Chaos] Waves " + (enabled ? "§aAKTIVIERT" : "§cDEAKTIVIERT") + "§e."),
            true
        );
        return 1;
    }

    private static int setAutoDrop(CommandContext<ServerCommandSource> context, boolean enabled) {
        ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
        settings.setAutoDropEnabled(enabled);

        context.getSource().sendFeedback(
            () -> Text.literal("§e[Chaos] Auto-Drop " + (enabled ? "§aAKTIVIERT" : "§cDEAKTIVIERT") + "§e."),
            true
        );
        return 1;
    }

    private static int setSpeed(CommandContext<ServerCommandSource> context, boolean enabled) {
        ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
        settings.setSpeedModeEnabled(enabled);
        TickRateManager tickRate = TickRateManager.getInstance();
        tickRate.setEnabled(enabled);

        MinecraftServer srv = context.getSource().getServer();
        if (!enabled) {
            if (srv != null) tickRate.removeAllEffects(srv);
        }
        // HUD sofort aktualisieren
        if (srv != null) {
            NetworkHandler.sendSpeedModeToAllClients(srv, enabled, tickRate.getCurrentLevel(),
                tickRate.getLastChatSpeed(), settings.getSpeedBaseline());
        }

        double baseline = settings.getSpeedBaseline();
        context.getSource().sendFeedback(
            () -> Text.literal("§e[Speed] " + (enabled ? "§aAKTIVIERT" : "§cDEAKTIVIERT")
                + "§e  |  Baseline: §f" + String.format("%.1f", baseline) + "/min"
                + (enabled ? "  §7→ /chaos speed baseline <zahl> zum Anpassen" : "")),
            true
        );
        return 1;
    }

    private static int setSpeedBaseline(CommandContext<ServerCommandSource> context) {
        double value = DoubleArgumentType.getDouble(context, "value");
        ChaosSettingsManager.getInstance().setSpeedBaseline(value);

        context.getSource().sendFeedback(
            () -> Text.literal("§e[Speed] Baseline gesetzt: §f" + String.format("%.1f", value) + "/min\n"
                + "§7  Stufe 4 (Normal) = " + String.format("%.1f", value * 0.9) + "–" + String.format("%.1f", value * 1.1) + "/min\n"
                + "§a  Stufe 5 (Aktiv)  = " + String.format("%.1f", value * 1.1) + "–" + String.format("%.1f", value * 1.6) + "/min\n"
                + "§6  Stufe 6 (Hype)   = " + String.format("%.1f", value * 1.6) + "–" + String.format("%.1f", value * 2.5) + "/min\n"
                + "§c  Stufe 7 (CHAOS)  = §l>" + String.format("%.1f", value * 2.5) + "/min"),
            false
        );
        return 1;
    }

    private static int speedStatus(CommandContext<ServerCommandSource> context) {
        TickRateManager tm = TickRateManager.getInstance();
        ChaosSettingsManager settings = ChaosSettingsManager.getInstance();
        double baseline = settings.getSpeedBaseline();
        double chatSpeed = tm.getLastChatSpeed();
        int level = tm.getCurrentLevel();
        int ratioPercent = baseline > 0 ? (int)((chatSpeed / baseline) * 100) : 0;

        String enabledStr = tm.isEnabled() ? "§aAN" : "§cAUS";
        context.getSource().sendFeedback(
            () -> Text.literal(
                "§e§l[Speed-Modus] " + enabledStr + "\n"
                + "§7  Baseline : §f" + String.format("%.1f", baseline) + " /min\n"
                + "§7  Chat     : §f" + String.format("%.1f", chatSpeed) + " /min §7(" + ratioPercent + "% von Baseline)\n"
                + "§7  Stufe    : §f" + level + "/7 §r" + tm.getLevelLabel(level) + "\n"
                + "§7  Schwellen: §8<25% | 25–60% | 60–90% | §f90–110% §8| 110–160% | 160–250% | >250%"),
            false
        );
        return 1;
    }

    private static int setSoundVolume(CommandContext<ServerCommandSource> context) {
        int percent = IntegerArgumentType.getInteger(context, "percent");
        ChaosSettingsManager.getInstance().setSoundVolume(percent / 100f);
        context.getSource().sendFeedback(
            () -> Text.literal("§e[Chaos] Mod-Sound-Lautstärke: §f" + percent + "%"), true);
        return 1;
    }

    private static int setPortalSound(CommandContext<ServerCommandSource> context, boolean enabled) {
        ChaosSettingsManager.getInstance().setAmbientPortalSound(enabled);
        context.getSource().sendFeedback(
            () -> Text.literal("§e[Chaos] Portal-Ambient-Sound " + (enabled ? "§aAN" : "§cAUS")), true);
        return 1;
    }

    private static int setParticles(CommandContext<ServerCommandSource> context, String quality) {
        ChaosSettingsManager.getInstance().setParticleQuality(quality);
        String label = switch (quality) {
            case "low" -> "§cniedrig (25 %, keine Dauer-Partikel)";
            case "medium" -> "§6mittel (50 %)";
            default -> "§ahoch (alles)";
        };
        context.getSource().sendFeedback(() -> Text.literal("§e[Chaos] Partikel-Qualität: " + label), true);
        return 1;
    }

    private static int setTickerActionbar(CommandContext<ServerCommandSource> context, boolean enabled) {
        ChaosSettingsManager.getInstance().setEventTickerActionbar(enabled);
        context.getSource().sendFeedback(
            () -> Text.literal("§e[Chaos] Event-Ticker in der Actionbar " + (enabled ? "§aAN" : "§cAUS")), true);
        return 1;
    }

    private static int setPaused(CommandContext<ServerCommandSource> context, boolean paused) {
        // MS1: Pause-Logik (Puffer, Bossbar, Speed-Effekte) liegt in safety/PauseController
        com.chaosstream.safety.PauseController.setPaused(context.getSource().getServer(), paused);
        context.getSource().sendFeedback(() -> com.chaosstream.safety.StreamSafety.pauseFeedback(paused), true);
        return 1;
    }

    private static int removeChaos(CommandContext<ServerCommandSource> context) {
        int amount = IntegerArgumentType.getInteger(context, "amount");
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        int newLevel = Math.max(0, chaosManager.getChaosLevel() - amount);
        chaosManager.setChaosLevel(newLevel);

        context.getSource().sendFeedback(
            () -> Text.literal("§aChaos um " + amount + " gesenkt. Aktuell: §e" + newLevel),
            true
        );
        return 1;
    }

    private static int testSpawn(CommandContext<ServerCommandSource> context) {
        try {
            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
            String name = player.getName().getString();
            String type = StringArgumentType.getString(context, "type").toLowerCase();
            SpawnHandler spawnHandler = ChaosMod.getSpawnHandler();

            switch (type) {
                case "creeper" -> spawnHandler.queueCreeperSpawn(name);
                case "lootbox" -> spawnHandler.queueLootboxSpawn(name);
                case "tnt" -> spawnHandler.queueTNTSpawn(name, 1, 80);
                case "lightning" -> spawnHandler.queueLightningStrike(name);
                case "food" -> spawnHandler.queueFoodSpawn(name);
                case "surprise" -> spawnHandler.queueSurpriseEvent(name);
                case "support" -> spawnHandler.queueSupportGolem(name);
                default -> {
                    context.getSource().sendError(Text.literal("§cUnbekannter Test-Typ! Gültig: "
                        + String.join(", ", TEST_SPAWN_TYPES)));
                    return 0;
                }
            }

            context.getSource().sendFeedback(() -> Text.literal("§a[Test] " + type + " ausgelöst."), false);
            return 1;
        } catch (Exception e) {
            context.getSource().sendError(Text.literal("§cError: " + e.getMessage()));
            ChaosMod.LOGGER.error("Error bei Test-Spawn", e);
            return 0;
        }
    }
}
