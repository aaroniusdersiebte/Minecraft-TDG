package com.chaosstream.npc;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.stats.NPCStat;
import com.chaosstream.npc.stats.StatContainer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MP3/MP4: npcs.json-Format (Roundtrip, DEAD-Filter, alte Saves).
 */
class NPCPersistenceTest {

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        com.chaosstream.TestBootstrap.init();
    }



    private static WorkerNPC worker(String name, WorkerNPC.WorkerState state) {
        StatContainer stats = new StatContainer();
        stats.addStat(NPCStat.values()[0], 4);
        Map<ResourceType, Integer> inv = new EnumMap<>(ResourceType.class);
        inv.put(ResourceType.values()[0], 12);
        WorkerNPC w = new WorkerNPC(UUID.randomUUID(), name, NPCClass.values()[0], UUID.randomUUID(),
            7, 120, new BlockPos(10, 64, -5), 1234L, state, 55, 3, stats, null, inv, true);
        w.setDaysSurvived(4);
        return w;
    }

    @Test
    void roundtripKeepsAllFields() {
        WorkerNPC original = worker("Bob", WorkerNPC.WorkerState.ACTIVE);
        List<WorkerNPC> loaded = NPCPersistence.fromJson(NPCPersistence.toJson(List.of(original)));

        assertEquals(1, loaded.size());
        WorkerNPC w = loaded.get(0);
        assertEquals(original.getUuid(), w.getUuid());
        assertEquals("Bob", w.getViewerName());
        assertEquals(original.getNpcClass(), w.getNpcClass());
        assertEquals(original.getEntityUUID(), w.getEntityUUID());
        assertEquals(7, w.getKills());
        assertEquals(120, w.getDamageDealt());
        assertEquals(new BlockPos(10, 64, -5), w.getLastPosition());
        assertEquals(1234L, w.getSpawnTime());
        assertEquals(55, w.getXP());
        assertEquals(3, w.getLevel());
        assertEquals(4, w.getStats().getStat(NPCStat.values()[0]));
        assertEquals(12, w.getFollowerInventory().get(ResourceType.values()[0]));
        assertTrue(w.isOnExpedition());
        assertEquals(4, w.getDaysSurvived());
        assertEquals(WorkerNPC.WorkerState.INACTIVE, w.getState(), "geladen wird immer INACTIVE");
    }

    @Test
    void deadWorkersAreNotSaved() {
        JsonObject root = NPCPersistence.toJson(List.of(
            worker("Alive", WorkerNPC.WorkerState.ACTIVE),
            worker("Dead", WorkerNPC.WorkerState.DEAD)));
        assertEquals(1, root.getAsJsonArray("npcs").size());
        assertEquals("Alive", root.getAsJsonArray("npcs").get(0).getAsJsonObject().get("viewer_name").getAsString());
    }

    @Test
    void oldSaveWithoutOptionalFieldsGetsDefaults() {
        String json = "{\"npcs\":[{\"uuid\":\"" + UUID.randomUUID() + "\",\"viewer_name\":\"Old\","
            + "\"class\":\"" + NPCClass.values()[0].name() + "\",\"kills\":1,\"damage_dealt\":2,\"spawn_time\":3}]}";
        List<WorkerNPC> loaded = NPCPersistence.fromJson(JsonParser.parseString(json).getAsJsonObject());

        WorkerNPC w = loaded.get(0);
        assertEquals(0, w.getXP());
        assertEquals(1, w.getLevel());
        assertNull(w.getEntityUUID());
        assertNull(w.getLastPosition());
        assertFalse(w.isOnExpedition());
        assertEquals(0, w.getDaysSurvived());
    }

    @Test
    void emptyOrMissingRootYieldsNoWorkers() {
        assertTrue(NPCPersistence.fromJson(null).isEmpty());
        assertTrue(NPCPersistence.fromJson(new JsonObject()).isEmpty());
    }

    @Test
    void preMg10ClassesBecomeRolesAndSpecializationsFromLevel10() {
        java.util.Map<String, NPCClass> old = java.util.Map.ofEntries(
            java.util.Map.entry("STONE_MINER", NPCClass.MINER), java.util.Map.entry("IRON_MINER", NPCClass.MINER),
            java.util.Map.entry("GOLD_MINER", NPCClass.MINER), java.util.Map.entry("WOOD_COLLECTOR", NPCClass.MINER),
            java.util.Map.entry("FARMER", NPCClass.FARMER), java.util.Map.entry("MUSHROOM_COLLECTOR", NPCClass.FARMER),
            java.util.Map.entry("COOK", NPCClass.FARMER), java.util.Map.entry("BLACKSMITH", NPCClass.SMITH),
            java.util.Map.entry("BLASTER", NPCClass.BUILDER), java.util.Map.entry("BUILDER", NPCClass.BUILDER),
            java.util.Map.entry("HEALER", NPCClass.MEDIC), java.util.Map.entry("ALCHEMIST", NPCClass.ALCHEMIST));
        old.forEach((name, spec) -> {
            assertEquals(spec.baseClass(), NPCClass.fromSave(name, 0, 9), name);
            assertEquals(spec, NPCClass.fromSave(name, 0, 10), name);
        });
        // Neuer Stand: "HEALER" bleibt Heiler, auch über Level 10
        assertEquals(NPCClass.HEALER, NPCClass.fromSave("HEALER", 2, 20));
        // Commands können keine Spezialisierung erzwingen
        assertEquals(NPCClass.GATHERER, NPCClass.parseRole("farmer"));
        assertEquals(NPCClass.HEALER, NPCClass.parseRole("alchemist"));
    }

    @Test
    void oldFollowerInventoryIsSummed() {
        com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString("{\"npcs\":[{"
            + "\"uuid\":\"00000000-0000-0000-0000-000000000001\",\"viewer_name\":\"Bob\",\"class\":\"IRON_MINER\","
            + "\"kills\":0,\"damage_dealt\":0,\"spawn_time\":0,\"level\":12,"
            + "\"followerInventory\":{\"IRON\":3,\"GOLD\":2,\"STONE\":1}}]}").getAsJsonObject();

        WorkerNPC worker = NPCPersistence.fromJson(root).get(0);

        assertEquals(NPCClass.MINER, worker.getNpcClass());
        assertEquals(5, worker.getFollowerInventory().get(com.chaosstream.economy.ResourceType.METAL));
        assertEquals(1, worker.getFollowerInventory().get(com.chaosstream.economy.ResourceType.MATERIAL));
    }
}
