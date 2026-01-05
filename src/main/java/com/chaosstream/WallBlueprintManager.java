package com.chaosstream;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Speichert eine Blueprint-Liste für Mauer-Positionen (Builder-Reparatur).
 */
public class WallBlueprintManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("WallBlueprintManager");
    private static final String DATA_FILE = "wall-blueprint.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final TagKey<Block> WALL_BLOCKS =
        TagKey.of(RegistryKeys.BLOCK, new Identifier("chaosstream", "wall_blocks"));

    private static WallBlueprintManager instance;

    private final Map<BlockPos, Identifier> blueprint = new HashMap<>();

    private WallBlueprintManager() {
        load();
    }

    public static WallBlueprintManager getInstance() {
        if (instance == null) {
            instance = new WallBlueprintManager();
        }
        return instance;
    }

    /**
     * Speichert alle Wall-Blocks in einem Radius als Blueprint.
     */
    public synchronized void setBlueprintFromWorld(ServerWorld world, BlockPos center, int radius) {
        blueprint.clear();

        BlockPos min = center.add(-radius, -radius, -radius);
        BlockPos max = center.add(radius, radius, radius);

        for (BlockPos pos : BlockPos.iterate(min, max)) {
            BlockState state = world.getBlockState(pos);
            if (!state.isIn(WALL_BLOCKS)) continue;

            Identifier id = Registries.BLOCK.getId(state.getBlock());
            blueprint.put(pos.toImmutable(), id);
        }

        save();
        LOGGER.info("Wall blueprint gespeichert ({} Blocks, Radius {})", blueprint.size(), radius);
    }

    /**
     * Gibt einen fehlenden Wall-Block zurück (oder null wenn alles ok).
     */
    public synchronized WallBlockTarget findNextMissingBlock(ServerWorld world) {
        for (Map.Entry<BlockPos, Identifier> entry : blueprint.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = world.getBlockState(pos);
            if (state.isIn(WALL_BLOCKS)) continue;

            Block block = Registries.BLOCK.get(entry.getValue());
            if (block == Blocks.AIR) {
                block = Blocks.BRICKS;
            }
            return new WallBlockTarget(pos, block);
        }
        return null;
    }

    public synchronized int getBlueprintSize() {
        return blueprint.size();
    }

    public synchronized void save() {
        try (FileWriter writer = new FileWriter(DATA_FILE)) {
            List<WallBlockEntry> entries = new ArrayList<>();
            for (Map.Entry<BlockPos, Identifier> entry : blueprint.entrySet()) {
                BlockPos pos = entry.getKey();
                entries.add(new WallBlockEntry(pos.getX(), pos.getY(), pos.getZ(), entry.getValue().toString()));
            }
            GSON.toJson(entries, writer);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Wall-Blueprint", e);
        }
    }

    public synchronized void load() {
        File file = new File(DATA_FILE);
        if (!file.exists()) return;

        try (FileReader reader = new FileReader(file)) {
            WallBlockEntry[] entries = GSON.fromJson(reader, WallBlockEntry[].class);
            if (entries == null) return;

            blueprint.clear();
            for (WallBlockEntry entry : entries) {
                BlockPos pos = new BlockPos(entry.x, entry.y, entry.z);
                blueprint.put(pos, new Identifier(entry.blockId));
            }
            LOGGER.info("Wall blueprint geladen ({} Blocks)", blueprint.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Wall-Blueprint", e);
        }
    }

    public record WallBlockTarget(BlockPos pos, Block block) {}

    private record WallBlockEntry(int x, int y, int z, String blockId) {}
}
