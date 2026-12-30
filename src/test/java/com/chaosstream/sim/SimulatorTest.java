package com.chaosstream.sim;

import com.chaosstream.TestBootstrap;
import com.chaosstream.WaveManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ProductionChain;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCClass;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MP10: Simulator rechnet wie das Spiel. Standardwerte aus chaos-balance.default.json. */
class SimulatorTest {
    private static final BalanceConfig CONFIG = BalanceConfig.get();

    @BeforeAll
    static void bootstrap() {
        TestBootstrap.init();
    }

    @Test
    void tierMatchesWaveManager() {
        for (int chaos = 0; chaos <= 1100; chaos++) {
            assertEquals(WaveManager.getTierFromChaos(chaos), WaveSimulator.baseTier(CONFIG, chaos), "Chaos " + chaos);
        }
    }

    @Test
    void chainsMatchProductionChain() {
        ResourceManager real = ResourceManager.getInstance();
        real.resetAllResources();
        Map<ResourceType, Integer> stock = new EnumMap<>(ResourceType.class);
        for (ResourceType type : ResourceType.values()) {
            int amount = type.isRawResource() ? 137 : 0;
            real.addResource(type, amount);
            stock.put(type, amount);
        }

        ProductionChain.processAmmo(real, Map.of(NPCClass.SMITH, 1));
        EconomySimulator.Setup setup = new EconomySimulator.Setup(Map.of("smith", 1), 0, 0, 0, Map.of(), 0, 0, 1);
        EconomySimulator.runChains(CONFIG, setup, stock, new EnumMap<>(ResourceType.class));

        assertEquals(real.getAllResources(), stock);
        assertEquals(30, stock.get(ResourceType.AMMO));
        real.resetAllResources();
    }

    @Test
    void ammoKeepsMaterialReserveAndWorkbenchIsWeak() {
        assertEquals(0, ProductionChain.ammoBatches(CONFIG, 50, 0, 2));
        assertEquals(2, ProductionChain.ammoBatches(CONFIG, 60, 0, 2));
        assertEquals(1, ProductionChain.ammoBatches(CONFIG, 500, 0, ProductionChain.ammoWorkPower(Map.of())));
        assertEquals(3, ProductionChain.ammoBatches(CONFIG, 500, 0,
                ProductionChain.ammoWorkPower(Map.of(NPCClass.CRAFTER, 1))));
    }

    @Test
    void waveCountsFollowChaos() {
        WaveSimulator.NightPlan calm = WaveSimulator.simulate(CONFIG, 0, WaveSimulator.Night.NORMAL);
        assertEquals(List.of(6, 9, 12), calm.waveMobs());
        WaveSimulator.NightPlan hard = WaveSimulator.simulate(CONFIG, 300, WaveSimulator.Night.NORMAL);
        assertEquals(4, hard.waveMobs().size());
        assertTrue(hard.boss());
        assertTrue(hard.mobs() > calm.mobs());
        assertEquals(List.of(3, 3, 3, 3),
                WaveSimulator.simulate(CONFIG, 900, WaveSimulator.Night.WARMUP).waveTiers());
    }

    @Test
    void seasonRaisesChaosAndFinaleForcesBoss() {
        int perStep = CONFIG.getInt("season.chaos_per_difficulty");
        WaveSimulator.NightPlan stepped = WaveSimulator.simulate(CONFIG, 100, WaveSimulator.Night.NORMAL,
                new WaveSimulator.Season(3, false));
        assertEquals(WaveSimulator.simulate(CONFIG, 100 + 3 * perStep, WaveSimulator.Night.NORMAL), stepped);

        WaveSimulator.Season finale = new WaveSimulator.Season(0, true);
        WaveSimulator.NightPlan last = WaveSimulator.simulate(CONFIG, 0, WaveSimulator.Night.WARMUP, finale);
        assertEquals(4, last.waveMobs().size());
        assertTrue(last.boss());
        assertEquals(WaveSimulator.simulate(CONFIG, 0, WaveSimulator.Night.NORMAL, finale), last);
    }

    @Test
    void seasonOptionsReachReport(@TempDir Path dir) throws IOException {
        String report = BalancingSimulator.run(Map.of("dir", dir.toString(), "chaos", "0",
                "difficulty", "2", "finale", "true"));
        assertTrue(report.contains("Saison-Stufe 2"));
        assertTrue(report.contains("Saison-Finale"));
        assertTrue(!report.contains("### Aufwärmnacht"));
        assertThrows(IllegalArgumentException.class,
                () -> BalancingSimulator.run(Map.of("dir", dir.toString(), "difficulty", "99")));
    }

    @Test
    void logAnalysisSkipsBrokenLinesAndJudges() {
        String easy = "{\"base_tier\":1,\"chaos\":20,\"spawns_total\":30,\"mob_kills\":30,\"core_hp_start\":100,"
                + "\"core_hp_min\":98,\"core_hp_max\":100,\"npc_deaths\":0,\"npc_count_start\":8,"
                + "\"game_over\":false,\"waves_finished\":true}";
        String hard = easy.replace("\"base_tier\":1", "\"base_tier\":3").replace("\"core_hp_min\":98",
                "\"core_hp_min\":20");
        LogAnalysis.Result result = LogAnalysis.analyze(List.of(easy, hard, "{\"base_tier\":", ""), 3);

        assertEquals(2, result.nights());
        assertEquals(1, result.brokenLines());
        assertTrue(result.byTier().get(1).verdict().startsWith("zu leicht"));
        assertTrue(result.byTier().get(3).verdict().startsWith("zu hart"));
    }

    @Test
    void logTierRespectsWarmupAndComeback() {
        String night = "{\"base_tier\":5,\"chaos\":450,\"spawns_total\":30,\"mob_kills\":30,\"core_hp_start\":100,"
                + "\"core_hp_min\":90,\"core_hp_max\":100,\"npc_deaths\":0,\"npc_count_start\":8,"
                + "\"game_over\":false,\"waves_finished\":true,\"warmup_cap\":true,\"comeback\":false}";
        String comeback = night.replace("\"warmup_cap\":true,\"comeback\":false",
                "\"warmup_cap\":false,\"comeback\":true");

        assertEquals(java.util.Set.of(3, 4), LogAnalysis.analyze(List.of(night, comeback), 3).byTier().keySet());
    }

    @Test
    void logPrefersEnemySpawnsAndKeepsCoreMax() {
        String old = "{\"base_tier\":1,\"chaos\":20,\"spawns_total\":40,\"mob_kills\":30,\"core_hp_start\":150,"
                + "\"core_hp_min\":120,\"core_hp_max\":150,\"npc_deaths\":0,\"npc_count_start\":8,"
                + "\"game_over\":false,\"waves_finished\":true}";
        String current = old.replace("\"mob_kills\"", "\"enemy_spawns\":20,\"mob_kills\"");
        LogAnalysis.Result result = LogAnalysis.analyze(List.of(old, current), 3);

        assertEquals(1, result.legacyNights());
        assertEquals(150, result.lastCoreMax());
        assertEquals(60.0 / (40 + 20), result.byTier().get(1).coreLossPerSpawn(), 1e-9);
    }

    @Test
    void npcPathFollowsLevelName(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("server.properties"), "level-name=stream\n");
        Files.createDirectories(dir.resolve("stream/chaosstream"));
        Files.writeString(dir.resolve("stream/chaosstream/npcs.json"), "{\"npcs\":[{\"class\":\"MINER\",\"class_version\":2}]}");

        String report = BalancingSimulator.run(Map.of("dir", dir.toString()));
        assertTrue(report.contains("{miner=1}"));

        Files.writeString(dir.resolve("server.properties"), "level-name=andere\n");
        assertTrue(BalancingSimulator.run(Map.of("dir", dir.toString())).contains("Standard-Aufstellung"));
    }

    @Test
    void armorBuffKeepsMetalReserve() {
        BalanceConfig config = BalanceConfig.get();
        EconomySimulator.Setup setup = new EconomySimulator.Setup(Map.of("gatherer", 2, "fighter", 30), 0, 0, 0,
                Map.of(), 0, 0, 2);
        EconomySimulator.Result result = EconomySimulator.simulate(config, setup);
        assertTrue(result.stock().get(ResourceType.METAL) >= config.getInt("costs.buff_metal_reserve"));
    }

    @Test
    void ammoStopsAtStockLimit() {
        EconomySimulator.Setup setup = new EconomySimulator.Setup(Map.of("miner", 2, "crafter", 1), 0, 0, 0,
                Map.of(), 0, 0, 3);
        EconomySimulator.Result result = EconomySimulator.simulate(CONFIG, setup);

        assertEquals(600, result.gathered().get(ResourceType.MATERIAL));
        assertEquals(150, result.stock().get(ResourceType.AMMO));
    }
}
