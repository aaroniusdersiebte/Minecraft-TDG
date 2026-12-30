package com.chaosstream.command;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.cards.UpgradeCardManager;
import com.google.gson.JsonObject;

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

        registry.register("card_vote", ViewerEventCommands::cardVote); // MG9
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
