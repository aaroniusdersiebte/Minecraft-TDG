package com.chaosstream.safety;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandGuardTest {

    private final StreamSafetyConfig cfg = StreamSafetyConfig.defaults();

    @Test
    void tntCountAndFuseAreClamped() {
        JsonObject data = new JsonObject();
        data.addProperty("count", 500);
        data.addProperty("fuse", 1);
        CommandGuard.clamp("spawn_tnt", data, cfg);
        assertEquals(cfg.maxTntCount, data.get("count").getAsInt());
        assertEquals(cfg.minTntFuseTicks, data.get("fuse").getAsInt());
    }

    @Test
    void missingOrGarbageValuesGetSafeDefaults() {
        JsonObject data = new JsonObject();
        data.addProperty("radius", "abc");
        CommandGuard.clamp("random_teleport", data, cfg);
        assertEquals(150, data.get("radius").getAsInt());

        JsonObject tnt = new JsonObject();
        CommandGuard.clamp("spawn_tnt", tnt, cfg);
        assertEquals(3, tnt.get("count").getAsInt());
        assertEquals(80, tnt.get("fuse").getAsInt());
    }

    @Test
    void teleportRadiusBounds() {
        JsonObject small = new JsonObject();
        small.addProperty("radius", 5); // früher: IllegalArgumentException bei radius < 51
        CommandGuard.clamp("random_teleport", small, cfg);
        assertEquals(cfg.minTeleportRadius, small.get("radius").getAsInt());

        JsonObject big = new JsonObject();
        big.addProperty("radius", 100000);
        CommandGuard.clamp("random_teleport", big, cfg);
        assertEquals(cfg.maxTeleportRadius, big.get("radius").getAsInt());
    }

    @Test
    void buffAndChaosAreClamped() {
        JsonObject buff = new JsonObject();
        buff.addProperty("duration", 99999);
        buff.addProperty("amplifier", 255);
        CommandGuard.clamp("give_buff", buff, cfg);
        assertEquals(cfg.maxBuffDurationSeconds, buff.get("duration").getAsInt());
        assertEquals(cfg.maxBuffAmplifier, buff.get("amplifier").getAsInt());

        JsonObject chaos = new JsonObject();
        chaos.addProperty("amount", -100000);
        CommandGuard.clamp("add_chaos", chaos, cfg);
        assertEquals(-cfg.maxChaosPerCommand, chaos.get("amount").getAsInt());
    }

    @Test
    void cooldownBlocksUntilExpired() {
        CommandGuard guard = new CommandGuard();
        int cd = cfg.cooldownSeconds.get("spawn_tnt");
        assertEquals(0, guard.tryAcquire("spawn_tnt", 1_000, cfg));
        int wait = guard.tryAcquire("spawn_tnt", 2_000, cfg);
        assertTrue(wait > 0 && wait <= cd);
        assertEquals(0, guard.tryAcquire("spawn_tnt", 1_000 + cd * 1000L, cfg));
        // Commands ohne Cooldown sind nie gesperrt
        assertEquals(0, guard.tryAcquire("spawn_food", 1_000, cfg));
        assertEquals(0, guard.tryAcquire("spawn_food", 1_001, cfg));
    }

    @Test
    void configApplyClampsAndReadsCooldowns() {
        StreamSafetyConfig c = StreamSafetyConfig.defaults();
        JsonObject root = new JsonObject();
        root.addProperty("max_tnt_count", 9999);
        JsonObject cds = new JsonObject();
        cds.addProperty("SPAWN_TNT", 60);
        root.add("cooldown_seconds", cds);
        c.apply(root);
        assertEquals(50, c.maxTntCount);
        assertEquals(60, c.cooldownSeconds.get("spawn_tnt"));
    }
}
