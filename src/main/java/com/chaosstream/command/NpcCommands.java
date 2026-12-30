package com.chaosstream.command;

import com.chaosstream.ChaosMod;
import com.chaosstream.ClassChangeManager;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.XPManager;
import com.google.gson.JsonObject;

/** Worker-NPCs: Spawn, Klasse, Level-Up, XP, Expedition. */
final class NpcCommands {
    private NpcCommands() {
    }

    static void register(ViewerCommandRegistry registry) {
        registry.register("spawn_worker", NpcCommands::spawnWorker);
        registry.register("change_class", NpcCommands::changeClass);
        registry.register("levelup_choice", NpcCommands::levelUpChoice);
        registry.register("award_xp", NpcCommands::awardXp);

        registry.register("expedition_volunteer", call -> {
            String viewer = call.str("viewer_name", null);
            if (viewer != null) {
                ChaosMod.getSpawnHandler().queueExpeditionVolunteer(viewer, call.commandId());
                ChaosMod.LOGGER.debug("Queued expedition volunteer: {}", viewer);
            } else {
                ChaosMod.LOGGER.warn("expedition_volunteer command missing viewer_name!");
            }
        });
    }

    private static void spawnWorker(CommandCall call) {
        JsonObject data = call.data();
        String name = call.str("viewer_name", "Worker");
        // Visualizer schreibt "npc_class", Fallback auf "class" für Kompatibilität
        String npcClass = data.has("npc_class") && !data.get("npc_class").isJsonNull()
                ? data.get("npc_class").getAsString()
                : call.str("class", "stone_miner");
        String player = call.str("player", null);
        ChaosMod.getSpawnHandler().queueWorkerSpawn(name, npcClass, player, call.commandId());
        ChaosMod.LOGGER.debug("Queued worker spawn: {} (Class: {}) for player: {}", name, npcClass, player);
    }

    private static void changeClass(CommandCall call) {
        String viewer = call.str("viewer_name", null);
        String newClass = call.str("new_class", null);
        if (viewer == null || newClass == null) {
            ChaosMod.LOGGER.warn("change_class command missing viewer_name or new_class!");
            return;
        }
        ClassChangeManager classChanges = ClassChangeManager.getInstance();

        // Check Cooldown
        if (!classChanges.canChangeClass(viewer)) {
            ChaosMod.LOGGER.warn("Viewer {} hat noch Cooldown für Klassen-Wechsel!", viewer);
            call.results().fail(call.commandId(), "change_class", viewer, "cooldown",
                "Klassenwechsel noch im Cooldown - bitte spaeter erneut.");
            return;
        }

        // Parse neue Klasse (Validierung)
        NPCClass targetClass = NPCClass.fromString(newClass);
        if (targetClass == null) {
            ChaosMod.LOGGER.warn("Ungültige NPC-Klasse: {}", newClass);
            call.results().fail(call.commandId(), "change_class", viewer, "invalid_class", "Ungueltige Klasse: " + newClass);
            return;
        }

        if (NPCManager.getInstance().changeNPCClass(viewer, newClass)) {
            classChanges.applyClassChange(viewer);
            ChaosMod.LOGGER.debug("Viewer {} hat Klasse gewechselt zu: {}", viewer, newClass);
            call.results().success(call.commandId(), "change_class", viewer,
                "Dein NPC ist jetzt " + targetClass.getDisplayName() + ".");
        } else {
            ChaosMod.LOGGER.warn("Klassen-Wechsel fehlgeschlagen für Viewer: {}", viewer);
            call.results().fail(call.commandId(), "change_class", viewer, "no_npc",
                "Klassenwechsel nicht moeglich - kein lebender NPC gefunden.");
        }
    }

    private static void levelUpChoice(CommandCall call) {
        String viewer = call.str("viewer_name", null);
        int choiceId = call.integer("choice", -1);

        if (viewer == null || choiceId < 1 || choiceId > 3) {
            call.results().fail(call.commandId(), "levelup_choice", viewer, "invalid_choice", "Bitte !upgrade 1, 2 oder 3.");
            ChaosMod.LOGGER.warn("levelup_choice command missing viewer_name or invalid choice ({})", choiceId);
            return;
        }
        XPManager.ChoiceResult choice = XPManager.getInstance().processLevelUpChoiceDetailed(viewer, choiceId);
        if (choice.success()) {
            ChaosMod.LOGGER.debug("Level-Up Choice verarbeitet: {} wählte Option {}", viewer, choiceId);
            call.results().success(call.commandId(), "levelup_choice", viewer, choice.message());
        } else {
            ChaosMod.LOGGER.warn("Level-Up Choice fehlgeschlagen für {} ({})", viewer, choice.reason());
            call.results().fail(call.commandId(), "levelup_choice", viewer, choice.reason(), choice.message());
        }
    }

    private static void awardXp(CommandCall call) {
        String viewer = call.str("viewer_name", null);
        int amount = call.integer("amount", 100);
        String source = call.str("source", "test");
        if (viewer == null) {
            ChaosMod.LOGGER.warn("award_xp command missing viewer_name");
            return;
        }
        // Finde Worker via ViewerName
        WorkerNPC worker = NPCManager.getInstance().getAllWorkers().stream()
            .filter(w -> w.getViewerName().equalsIgnoreCase(viewer))
            .findFirst()
            .orElse(null);
        if (worker != null) {
            XPManager.getInstance().awardXP(worker.getUuid(), amount, source);
            ChaosMod.LOGGER.debug("Awarded {} XP to {} (Source: {})", amount, viewer, source);
        } else {
            ChaosMod.LOGGER.warn("Worker {} not found for XP award", viewer);
        }
    }
}
