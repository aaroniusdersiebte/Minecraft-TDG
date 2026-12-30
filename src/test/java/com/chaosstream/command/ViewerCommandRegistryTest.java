package com.chaosstream.command;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ViewerCommandRegistryTest {

    @Test
    void knowsAllExternalCommands() {
        assertEquals(Set.of("add_chaos", "reset_chaos", "get_chaos", "trigger_chaos_check",
                "spawn_creeper", "spawn_lootbox", "create_villager", "spawn_tnt", "random_teleport",
                "change_weather", "spawn_lightning", "spawn_helper", "give_buff", "spawn_food", "heal_player",
                "spawn_worker", "change_class", "specialize", "levelup_choice", "award_xp", "expedition_volunteer",
                "viewer_revive", "viewer_surprise", "stream_event", "viewer_support", "viewer_push", "card_vote",
                "trap_vote", "raid_join", "npc_say"),
                ViewerCommandRegistry.get().names());
    }

    @Test
    void unknownCommandIsReported() {
        assertFalse(ViewerCommandRegistry.get().execute("gibt_es_nicht", CommandCall.of(new JsonObject())));
    }

    @Test
    void callReadsIdAndDefaults() {
        JsonObject data = new JsonObject();
        data.addProperty("command_id", "1_001");
        CommandCall call = CommandCall.of(data);
        assertEquals("1_001", call.commandId());
        assertEquals(7, call.integer("amount", 7));
        assertNull(call.str("player", null));
    }
}
