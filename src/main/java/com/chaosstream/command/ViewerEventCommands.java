package com.chaosstream.command;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.cards.UpgradeCardManager;
import com.chaosstream.raid.RaidManager;
import com.chaosstream.trap.TrapManager;
import com.chaosstream.trap.TrapSector;
import com.chaosstream.viewer.StreamEventRewards;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.Map;

/** Zuschauer-Aktionen: !revive, !surprise, !support, !push, Stream-Events, Kartenwahl. */
final class ViewerEventCommands {
    private ViewerEventCommands() {
    }

    static void register(ViewerCommandRegistry registry) {
        registry.register("viewer_revive", call -> {
            JsonObject data = call.data();
            String viewer = call.str("viewer_name", "Anonym");
            String npc = data.has("npc_name") && !data.get("npc_name").isJsonNull()
                    ? data.get("npc_name").getAsString() : null;
            if (npc != null) {
                ChaosMod.getSpawnHandler().queueViewerRevive(viewer, npc, call.commandId());
                ChaosMod.LOGGER.debug("Queued viewer revive: {} -> {}", viewer, npc);
            } else {
                ChaosMod.LOGGER.warn("viewer_revive command missing npc_name!");
                call.results().fail(call.commandId(), "viewer_revive", viewer, "missing_npc_name",
                    "Bitte NPC-Namen angeben: !revive <name>");
            }
        });

        registry.register("viewer_surprise", call -> {
            String viewer = call.str("viewer_name", "Anonym");
            ChaosMod.getSpawnHandler().queueSurpriseEvent(viewer, call.commandId());
            ChaosMod.LOGGER.debug("Queued viewer surprise: {}", viewer);
        });

        registry.register("stream_event", call -> {
            if (!ChaosSettingsManager.getInstance().isAutoDropEnabled()
                    || ChaosSettingsManager.getInstance().isPaused()) {
                ChaosMod.LOGGER.debug("AutoDrop deaktiviert - ignoriere stream_event");
                return;
            }
            String eventType = call.str("event_type", "Event");
            if (StreamEventRewards.isTyped(call.data())) { // MZ7
                String viewer = call.str("viewer_name", "Anonym");
                int count = intField(call.data(), "count");
                int viewers = intField(call.data(), "viewers");
                MinecraftServer server = ChaosMod.getServer();
                if (server != null) {
                    server.execute(() -> StreamEventRewards.getInstance()
                            .trigger(server, eventType, viewer, count, viewers));
                }
                return;
            }
            ChaosMod.getSpawnHandler().queueSurpriseEvent(eventType);
            ChaosMod.LOGGER.debug("AutoDrop ausgeloest durch Event: {}", eventType);
        });

        registry.register("viewer_support", call -> {
            String viewer = call.str("viewer_name", "Anonym");
            ChaosMod.getSpawnHandler().queueSupportGolem(viewer, call.commandId());
            ChaosMod.LOGGER.debug("Queued viewer support golem: {}", viewer);
        });

        registry.register("viewer_push", call -> {
            JsonObject data = call.data();
            String viewer = call.str("viewer_name", "Anonym");
            // Leerer Name = eigener NPC (Visualizer-Doku "!push" ohne Argument)
            String npc = data.has("npc_name") && !data.get("npc_name").isJsonNull()
                    ? data.get("npc_name").getAsString() : viewer;
            ChaosMod.getSpawnHandler().queuePushBoost(viewer, npc, call.commandId());
            ChaosMod.LOGGER.debug("Queued viewer push: {} -> {}", viewer, npc);
        });

        registry.register("raid_join", ViewerEventCommands::raidJoin); // MZ9
        registry.register("card_vote", ViewerEventCommands::cardVote); // MG9
        registry.register("trap_vote", ViewerEventCommands::trapVote); // MG11
    }

    private static int intField(JsonObject data, String key) {
        return data.has(key) && data.get(key).isJsonPrimitive() ? data.get(key).getAsInt() : 1;
    }

    /** MZ9: !raid - als Gegner mit Namensschild in der nächsten Welle mitlaufen. */
    private static void raidJoin(CommandCall call) {
        String viewer = call.str("viewer_name", "Anonym");
        MinecraftServer server = ChaosMod.getServer();
        if (server == null) {
            call.results().fail(call.commandId(), "raid_join", viewer, "server_unavailable",
                "Der Server ist gerade nicht bereit.");
            return;
        }
        server.execute(() -> {
            RaidManager raid = RaidManager.getInstance();
            switch (raid.join(viewer)) {
                case JOINED -> call.results().success(call.commandId(), "raid_join", viewer,
                    "Du läufst in der nächsten Welle als Raider mit (Kills bisher: " + raid.kills(viewer) + ").");
                case ALREADY_WAITING -> call.results().fail(call.commandId(), "raid_join", viewer,
                    "already_waiting", "Du bist schon angemeldet.");
                case ALREADY_RAIDED -> call.results().fail(call.commandId(), "raid_join", viewer,
                    "already_raided", "Du warst diese Nacht schon dabei - nächste Nacht wieder.");
                case FULL -> call.results().fail(call.commandId(), "raid_join", viewer,
                    "raid_full", "Die Raider-Warteschlange ist voll.");
            }
        });
    }

    /**
     * MG11: Stimmen zur Fallen-Richtung. Sammelform {@code {votes:{zuschauer:"nord"}}} (Visualizer)
     * oder einzeln {@code {viewer_name, sector}}.
     */
    private static void trapVote(CommandCall call) {
        JsonObject data = call.data();
        JsonObject votes = new JsonObject();
        if (data.has("votes") && data.get("votes").isJsonObject()) {
            votes = data.getAsJsonObject("votes");
        } else if (data.has("viewer_name") && data.has("sector")) {
            votes.add(data.get("viewer_name").getAsString(), data.get("sector"));
        }
        Map<String, TrapSector> parsed = new LinkedHashMap<>();
        for (var entry : votes.entrySet()) {
            if (!entry.getValue().isJsonPrimitive()) continue;
            TrapSector sector = TrapSector.parse(entry.getValue().getAsString());
            if (sector != null) parsed.put(entry.getKey(), sector);
        }
        int counted = parsed.size();
        if (counted > 0) {
            MinecraftServer server = ChaosMod.getServer();
            if (server != null) {
                // Ansage und Speichern gehören auf den Server-Thread
                server.execute(() -> {
                    TrapManager traps = TrapManager.getInstance();
                    parsed.forEach(traps::vote);
                    traps.applyVotes(server);
                });
            }
            call.results().success(call.commandId(), "trap_vote", null, counted + " Stimme(n) gezählt.");
        } else {
            call.results().fail(call.commandId(), "trap_vote", null, "unknown_sector",
                "Unbekannte Richtung - z. B. !falle nord, ost, südwest.");
        }
    }

    /**
     * MG9: Stimmen zur Kartenwahl. Sammelform {@code {round_id, votes:{zuschauer:1-3}}} (Visualizer,
     * Stimmen alter Runden verfallen) oder einzeln {@code {viewer_name, choice}}.
     */
    private static void cardVote(CommandCall call) {
        JsonObject data = call.data();
        UpgradeCardManager cards = UpgradeCardManager.getInstance();
        int counted = 0;
        boolean current = !data.has("round_id") || data.get("round_id").getAsLong() == cards.getRoundId();
        if (current && data.has("votes") && data.get("votes").isJsonObject()) {
            for (var entry : data.getAsJsonObject("votes").entrySet()) {
                if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isNumber()
                        && cards.vote(entry.getKey(), entry.getValue().getAsInt())) {
                    counted++;
                }
            }
        } else if (current && data.has("viewer_name") && data.has("choice")) {
            if (cards.vote(data.get("viewer_name").getAsString(), data.get("choice").getAsInt())) counted++;
        }
        if (counted > 0) {
            call.results().success(call.commandId(), "card_vote", null, counted + " Stimme(n) gezählt.");
        } else {
            call.results().fail(call.commandId(), "card_vote", null, "no_vote_open", "Gerade läuft keine passende Kartenwahl.");
        }
    }
}
