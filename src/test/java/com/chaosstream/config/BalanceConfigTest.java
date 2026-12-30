package com.chaosstream.config;

import com.chaosstream.TestBootstrap;
import com.chaosstream.Tower;
import com.chaosstream.TowerLevelConfig;
import com.chaosstream.TowerType;
import com.chaosstream.WaveScalingCalculator;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.util.DataFiles;
import com.google.gson.JsonParser;
import net.minecraft.entity.EntityType;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** MP8: chaos-balance.json laden, ergänzen, prüfen. */
class BalanceConfigTest {

    @TempDir
    Path dir;

    @BeforeAll
    static void bootstrap() {
        TestBootstrap.init();
    }

    /** Die Konfiguration ist global - nach jedem Test wieder auf Standard. */
    @AfterEach
    void restoreDefaults() {
        BalanceConfig.load(dir.resolve("defaults.json").toFile());
        DataFiles.flush();
    }

    private File write(String json) throws IOException {
        Path file = dir.resolve("chaos-balance.json");
        Files.writeString(file, json);
        return file.toFile();
    }

    @Test
    void missingFileIsCreatedWithDefaults() {
        File file = dir.resolve("neu.json").toFile();
        BalanceConfig.LoadResult result = BalanceConfig.load(file);
        DataFiles.flush();

        assertTrue(result.ok());
        assertTrue(result.warnings().isEmpty(), () -> result.warnings().toString());
        assertTrue(file.exists());
        assertTrue(BalanceRegistry.validate(BalanceConfig.get()).isEmpty());
    }

    @Test
    void defaultsMatchOldHardcodedValues() {
        assertEquals(20.0, NPCClass.STONE_MINER.getBaseHP());
        assertEquals(30.0, NPCClass.HEALER.getBaseHP());
        assertEquals(15, NPCClass.FARMER.getDailyOutput());
        for (NPCClass npcClass : NPCClass.values()) {
            assertTrue(npcClass.getBaseHP() > 0);
        }
        assertEquals(22.0, TowerType.ARCHER.getRange());
        assertEquals(100, TowerType.CANNON.getAttackCooldown());
        assertEquals(2, TowerType.CANNON.getCosts().length);
        assertEquals(15, TowerLevelConfig.getUpgradeCost(TowerType.ARCHER, 2).get(ResourceType.IRON));
        assertEquals(5, TowerLevelConfig.getUpgradeCost(TowerType.HEALER, 3).get(ResourceType.REPAIR_KIT));
        for (TowerType type : TowerType.values()) {
            assertTrue(type.getCosts().length > 0);
            assertTrue(type.getAmmoPerShot() >= 1);
        }
    }

    @Test
    void userValuesApplyAndMissingKeysAreAdded() throws IOException {
        File file = write("{\"waves\":{\"mob_counts\":[7,3,4,3]},"
                + "\"towers\":{\"archer\":{\"cost\":{\"minecraft:diamond\":2}}}}");
        assertTrue(BalanceConfig.load(file).ok());
        DataFiles.flush();

        assertEquals(7, WaveScalingCalculator.getMobCount(1, 0));
        assertEquals(1, TowerType.ARCHER.getCosts().length);
        assertEquals(2, TowerType.ARCHER.getCosts()[0].getCount());
        String written = Files.readString(file.toPath());
        assertTrue(written.contains("revival_food"));
        // Eigene Kosten-Tabellen werden nicht um Standard-Einträge ergänzt
        assertEquals(1, JsonParser.parseString(written).getAsJsonObject().getAsJsonObject("towers")
                .getAsJsonObject("archer").getAsJsonObject("cost").size());
    }

    @Test
    void brokenFileKeepsPreviousValuesAndStaysUntouched() throws IOException {
        File file = write("{\"waves\":{\"mob_counts\":[9,9,9,9]}}");
        BalanceConfig.load(file);
        DataFiles.flush();

        String broken = "{ \"waves\": { \"mob_counts\": [1,1,1,1], } ";
        Files.writeString(file.toPath(), broken);
        BalanceConfig.LoadResult result = BalanceConfig.load(file);
        DataFiles.flush();

        assertFalse(result.ok());
        assertEquals(9, WaveScalingCalculator.getMobCount(1, 0));
        assertEquals(broken, Files.readString(file.toPath()));
    }

    @Test
    void invalidValuesFallBackToDefaultsWithWarning() throws IOException {
        File file = write("{\"recipes\":{\"armor\":{\"input\":0}},"
                + "\"waves\":{\"warning_ticks\":\"bald\",\"mob_counts\":[1],"
                + "\"min_spawn_distance\":90,\"max_spawn_distance\":20},"
                + "\"tippfehler\":1}");
        BalanceConfig.LoadResult result = BalanceConfig.load(file);

        assertTrue(result.ok());
        assertEquals(5, result.warnings().size(), () -> result.warnings().toString());
        assertEquals(5, BalanceConfig.get().getInt("recipes.armor.input"));
        assertEquals(600, BalanceConfig.get().getInt("waves.warning_ticks"));
        assertEquals(40, BalanceConfig.get().getInt("waves.min_spawn_distance"));
        assertEquals(2, WaveScalingCalculator.getMobCount(1, 0));
    }

    @Test
    void towerWithoutEnoughAmmoForAShotNeedsReload() throws IOException {
        BalanceConfig.load(write("{\"towers\":{\"archer\":{\"ammo_per_shot\":12}},"
                + "\"costs\":{\"tower_reload_ammo\":0}}"));
        Tower tower = new Tower(BlockPos.ORIGIN, TowerType.ARCHER, null);
        assertFalse(tower.needsReload());

        tower.consumeAmmo(); // 8 Schuss übrig, 12 nötig

        assertTrue(tower.needsReload());
        assertEquals(5, BalanceConfig.get().getInt("costs.tower_reload_ammo"));
    }

    @Test
    void unknownIdsAreReported() throws IOException {
        BalanceConfig.load(write("{\"waves\":{\"mob_pools\":{\"wave1\":[\"minecraft:zombi\",\"minecraft:creeper\"]}}}"));

        assertEquals(2, BalanceRegistry.validate(BalanceConfig.get()).size());
        assertEquals(1, BalanceRegistry.mobPool(BalanceConfig.get(), "waves.mob_pools.wave1").length);
    }

    @Test
    void typoInItemCostKeepsDefaultCostAndShortEntityIdsWork() throws IOException {
        BalanceConfig.load(write("{\"towers\":{\"archer\":{\"cost\":{\"minecraft:iron_ingo\":1}}},"
                + "\"waves\":{\"core_damage\":{\"default\":2,\"zombie\":9}}}"));

        assertEquals(10, TowerType.ARCHER.getCosts()[0].getCount());
        assertEquals(9, BalanceRegistry.coreDamage(BalanceConfig.get(), EntityType.ZOMBIE));
    }
}
