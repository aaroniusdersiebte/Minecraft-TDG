package com.chaosstream.safety;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void oppositeBoundsAreClampedToo() {
        JsonObject tnt = json("count", -5);
        tnt.addProperty("fuse", 100_000);
        CommandGuard.clamp("spawn_tnt", tnt, cfg);
        assertEquals(1, tnt.get("count").getAsInt());
        assertEquals(cfg.maxTntFuseTicks, tnt.get("fuse").getAsInt());

        JsonObject buff = json("duration", -1);
        buff.addProperty("amplifier", -1);
        CommandGuard.clamp("give_buff", buff, cfg);
        assertEquals(1, buff.get("duration").getAsInt());
        assertEquals(0, buff.get("amplifier").getAsInt());

        JsonObject chaos = json("amount", 100_000);
        CommandGuard.clamp("add_chaos", chaos, cfg);
        assertEquals(cfg.maxChaosPerCommand, chaos.get("amount").getAsInt());
    }

    @Test
    void valuesInsideBoundsStayUnchanged() {
        JsonObject tnt = json("count", 2);
        tnt.addProperty("fuse", 60);
        CommandGuard.clamp("spawn_tnt", tnt, cfg);
        assertEquals(2, tnt.get("count").getAsInt());
        assertEquals(60, tnt.get("fuse").getAsInt());
    }

    @Test
    void configuredMaximaApplyToClamp() {
        StreamSafetyConfig c = StreamSafetyConfig.defaults();
        JsonObject root = json("max_tnt_count", 2);
        root.addProperty("max_teleport_radius", 80);
        c.apply(root);

        JsonObject tnt = json("count", 50);
        CommandGuard.clamp("spawn_tnt", tnt, c);
        assertEquals(2, tnt.get("count").getAsInt());

        JsonObject teleport = json("radius", 5000);
        CommandGuard.clamp("random_teleport", teleport, c);
        assertEquals(80, teleport.get("radius").getAsInt());
    }

    @Test
    void zeroTntCountDisablesTnt() {
        StreamSafetyConfig c = StreamSafetyConfig.defaults();
        assertFalse(CommandGuard.isDisabled("spawn_tnt", c));
        c.apply(json("max_tnt_count", 0));
        assertTrue(CommandGuard.isDisabled("spawn_tnt", c));
        assertFalse(CommandGuard.isDisabled("spawn_creeper", c));
    }

    @Test
    void cooldownIsPerCommandAndResettable() {
        CommandGuard guard = new CommandGuard();
        assertEquals(0, guard.tryAcquire("spawn_tnt", 1_000, cfg));
        assertEquals(0, guard.tryAcquire("random_teleport", 1_000, cfg));
        assertTrue(guard.tryAcquire("spawn_tnt", 1_001, cfg) > 0);
        guard.reset();
        assertEquals(0, guard.tryAcquire("spawn_tnt", 1_002, cfg));
    }

    @Test
    void blockedAttemptDoesNotExtendCooldown() {
        CommandGuard guard = new CommandGuard();
        long cooldownMs = cfg.cooldownSeconds.get("spawn_tnt") * 1000L;
        assertEquals(0, guard.tryAcquire("spawn_tnt", 0, cfg));
        assertTrue(guard.tryAcquire("spawn_tnt", cooldownMs - 1, cfg) > 0);
        assertEquals(0, guard.tryAcquire("spawn_tnt", cooldownMs, cfg));
    }

    private static JsonObject json(String key, int value) {
        JsonObject data = new JsonObject();
        data.addProperty(key, value);
        return data;
    }
}
