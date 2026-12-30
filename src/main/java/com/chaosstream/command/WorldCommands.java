package com.chaosstream.command;

import com.chaosstream.ChaosMod;

/** Spawns, Trolling und Hilfen rund um den Spieler. */
final class WorldCommands {
    private WorldCommands() {
    }

    static void register(ViewerCommandRegistry registry) {
        registry.register("spawn_creeper", call -> {
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueCreeperSpawn(player);
            ChaosMod.LOGGER.debug("Queued creeper spawn for player: {}", player);
        });

        registry.register("spawn_lootbox", call -> {
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueLootboxSpawn(player);
            ChaosMod.LOGGER.debug("Queued lootbox spawn for player: {}", player);
        });

        registry.register("create_villager", call -> {
            String name = call.str("name", "Viewer");
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueVillagerSpawn(name, player);
            ChaosMod.LOGGER.debug("Queued villager spawn with name: {} for player: {}", name, player);
        });

        // Trolling
        registry.register("spawn_tnt", call -> {
            String player = call.str("player", null);
            int count = call.integer("count", 3);
            int fuse = call.integer("fuse", 80);
            ChaosMod.getSpawnHandler().queueTNTSpawn(player, count, fuse);
            ChaosMod.LOGGER.debug("Queued TNT spawn (count: {}) for player: {}", count, player);
        });

        registry.register("random_teleport", call -> {
            String player = call.str("player", null);
            int radius = call.integer("radius", 150);
            ChaosMod.getSpawnHandler().queueRandomTeleport(player, radius);
            ChaosMod.LOGGER.debug("Queued random teleport (radius: {}) for player: {}", radius, player);
        });

        registry.register("change_weather", call -> {
            String type = call.str("type", "thunder");
            ChaosMod.getSpawnHandler().queueWeatherChange(type);
            ChaosMod.LOGGER.debug("Queued weather change to: {}", type);
        });

        registry.register("spawn_lightning", call -> {
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueLightningStrike(player);
            ChaosMod.LOGGER.debug("Queued lightning strike for player: {}", player);
        });

        // Hilfen
        registry.register("spawn_helper", call -> {
            String type = call.str("type", "iron_golem");
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueHelperSpawn(type, player);
            ChaosMod.LOGGER.debug("Queued {} helper spawn for player: {}", type, player);
        });

        registry.register("give_buff", call -> {
            String type = call.str("type", "speed");
            String player = call.str("player", null);
            int duration = call.integer("duration", 60);
            int amplifier = call.integer("amplifier", 0);
            ChaosMod.getSpawnHandler().queueBuffEffect(type, player, duration, amplifier);
            ChaosMod.LOGGER.debug("Queued {} buff (duration: {}s) for player: {}", type, duration, player);
        });

        registry.register("spawn_food", call -> {
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueFoodSpawn(player);
            ChaosMod.LOGGER.debug("Queued food spawn for player: {}", player);
        });

        registry.register("heal_player", call -> {
            String player = call.str("player", null);
            ChaosMod.getSpawnHandler().queueHealPlayer(player);
            ChaosMod.LOGGER.debug("Queued heal for player: {}", player);
        });
    }
}
