package com.chaosstream.command;

import com.chaosstream.ChaosMod;
import com.chaosstream.ClassChangeManager;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.XPManager;
import com.chaosstream.speech.SpeechManager;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;

/** Worker-NPCs: Spawn, Klasse, Level-Up, XP, Expedition. */
final class NpcCommands {
    private NpcCommands() {
    }

    static void register(ViewerCommandRegistry registry) {
        registry.register("spawn_worker", NpcCommands::spawnWorker);
        registry.register("change_class", NpcCommands::changeClass);
        registry.register("levelup_choice", NpcCommands::levelUpChoice);
        registry.register("specialize", NpcCommands::specialize);
        registry.register("award_xp", NpcCommands::awardXp);
        registry.register("npc_say", NpcCommands::say); // MZ14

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
                : call.str("class", "gatherer");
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
        NPCClass targetClass = NPCClass.parseRole(newClass);
        if (targetClass == null) {
            ChaosMod.LOGGER.warn("Ungültige NPC-Klasse: {}", newClass);
            call.results().fail(call.commandId(), "change_class", viewer, "invalid_class", "Ungueltige Klasse: " + newClass);
            return;
        }

        if (NPCManager.getInstance().changeNPCClass(viewer, newClass)) {
            classChanges.applyClassChange(viewer);
            ChaosMod.LOGGER.debug("Viewer {} hat Klasse gewechselt zu: {}", viewer, newClass);
            WorkerNPC changed = NPCManager.getInstance().getWorkerByViewerName(viewer);
            NPCClass now = changed != null ? changed.getNpcClass() : targetClass;
            call.results().success(call.commandId(), "change_class", viewer,
                "Dein NPC ist jetzt " + now.getDisplayName() + ".");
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

    /** MG10: {@code !spec 1/2} ab Level 10, mit demselben Cooldown wie der Klassenwechsel. */
    private static void specialize(CommandCall call) {
        String viewer = call.str("viewer_name", null);
        int choice = call.integer("choice", -1);
        if (viewer == null) {
            ChaosMod.LOGGER.warn("specialize command missing viewer_name");
            return;
        }
        ClassChangeManager classChanges = ClassChangeManager.getInstance();
        WorkerNPC worker = NPCManager.getInstance().getWorkerByViewerName(viewer);
        // Erstwahl ist frei, nur das Umentscheiden wartet den Cooldown ab
        if (worker != null && worker.getNpcClass().isSpecialization() && !classChanges.canChangeClass(viewer)) {
            call.results().fail(call.commandId(), "specialize", viewer, "cooldown",
                "Spezialisierung noch im Cooldown - bitte spaeter erneut.");
            return;
        }
        String error = NPCManager.getInstance().specialize(viewer, choice);
        if (error == null) {
            classChanges.applyClassChange(viewer);
            call.results().success(call.commandId(), "specialize", viewer, "Dein NPC ist jetzt "
                + NPCManager.getInstance().getWorkerByViewerName(viewer).getNpcClass().getDisplayName() + ".");
            return;
        }
        String message = switch (error) {
            case "level_too_low" -> "Spezialisieren geht erst ab Level " + NPCClass.SPEC_LEVEL + ".";
            case "invalid_choice" -> "Bitte !spec 1 oder !spec 2.";
            default -> "Kein lebender NPC gefunden.";
        };
        call.results().fail(call.commandId(), "specialize", viewer, error, message);
    }

    /** MZ14: {@code !say <Text>} als Sprechblase über dem eigenen NPC. */
    private static void say(CommandCall call) {
        String viewer = call.str("viewer_name", null);
        if (viewer == null) {
            ChaosMod.LOGGER.warn("npc_say command missing viewer_name");
            return;
        }
        MinecraftServer server = ChaosMod.getServer();
        if (server == null) {
            call.results().fail(call.commandId(), "npc_say", viewer, "server_unavailable",
                "Der Server ist gerade nicht bereit.");
            return;
        }
        String text = call.str("message", "");
        // SpeechManager ändert die Entity: nur auf dem Server-Thread
        server.execute(() -> {
            SpeechManager.SayResult result = SpeechManager.getInstance().say(viewer, text);
            if (result.reason() == null) {
                call.results().success(call.commandId(), "npc_say", viewer, result.message());
            } else {
                call.results().fail(call.commandId(), "npc_say", viewer, result.reason(), result.message());
            }
        });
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
