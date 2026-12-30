package com.chaosstream.sim;

import com.chaosstream.TestBootstrap;
import com.chaosstream.WaveManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ProductionChain;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
            int amount = type.isRawResource() ? 37 : 0;
            real.addResource(type, amount);
            stock.put(type, amount);
        }

        ProductionChain.processCook(real);
        ProductionChain.processBlacksmith(real);
        ProductionChain.processBlaster(real);
        ProductionChain.processAlchemist(real);
        EconomySimulator.runChains(CONFIG, stock, new EnumMap<>(ResourceType.class));

        assertEquals(real.getAllResources(), stock);
        real.resetAllResources();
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
    void rawStockIsDrainedByChains() {
        EconomySimulator.Setup setup = new EconomySimulator.Setup(Map.of("iron_miner", 2), 0, 0, 0,
                Map.of("archer", 1), 0.3, 0, 3);
        EconomySimulator.Result result = EconomySimulator.simulate(CONFIG, setup);

        assertEquals(300, result.gathered().get(ResourceType.IRON));
        assertTrue(result.peak().get(ResourceType.IRON) < 15);
        assertTrue(result.firstAffordableCycle().isEmpty());
    }
}
