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


    private final Map<BlockPos, Identifier> blueprint = new HashMap<>();

    // Cache für Mauer-Status (GUI/Overlay) - Neuberechnung höchstens alle 5 Sekunden
    private static final long WALL_STATUS_CACHE_MS = 5000;
    private WallStatus cachedWallStatus = new WallStatus(100, 0, 0);
    private long lastWallStatusTime = 0;

    private WallBlueprintManager() {
        load();
    }

    public static WallBlueprintManager getInstance() {
        return GameContext.get(WallBlueprintManager.class, WallBlueprintManager::new);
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

        invalidateWallStatus();
        save();
        LOGGER.info("Wall blueprint gespeichert ({} Blocks, Radius {})", blueprint.size(), radius);
    }

    /**
     * Gibt den fehlenden Wall-Block zurück, der am nächsten am Village Core liegt
     * (oder null wenn alles ok). Ohne gesetzten Core: erster gefundener Treffer.
     */
    public synchronized WallBlockTarget findNextMissingBlock(ServerWorld world) {
        VillageManager villageManager = ChaosMod.getVillageManager();
        BlockPos corePos = (villageManager != null && villageManager.hasVillageCore())
            ? villageManager.getVillageCorePos() : null;

        BlockPos bestPos = null;
        Identifier bestId = null;
        double bestDistSq = Double.MAX_VALUE;

        for (Map.Entry<BlockPos, Identifier> entry : blueprint.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = world.getBlockState(pos);
            if (state.isIn(WALL_BLOCKS)) continue;

            if (corePos == null) {
                bestPos = pos;
                bestId = entry.getValue();
                break;
            }

            double distSq = pos.getSquaredDistance(corePos);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                bestPos = pos;
                bestId = entry.getValue();
            }
        }

        if (bestPos == null) return null;

        Block block = Registries.BLOCK.get(bestId);
        if (block == Blocks.AIR) {
            block = Blocks.BRICKS;
        }
        return new WallBlockTarget(bestPos, block);
    }

    /**
     * Liefert den Mauer-Status (Soll- vs. Ist-Blöcke), gecacht für 5 Sekunden.
     * Muss auf dem Server-Thread aufgerufen werden (Welt-Zugriff).
     * Blöcke in nicht geladenen Chunks werden als intakt gezählt (kein Chunk-Laden).
     *
     * @param world Welt, in der die Mauer steht
     * @return aktueller (ggf. gecachter) Mauer-Status
     */
    public synchronized WallStatus getWallStatus(ServerWorld world) {
        long now = System.currentTimeMillis();
        if (world == null || now - lastWallStatusTime < WALL_STATUS_CACHE_MS) {
            return cachedWallStatus;
        }
        lastWallStatusTime = now;

        int total = blueprint.size();
        if (total == 0) {
            cachedWallStatus = new WallStatus(100, 0, 0);
            return cachedWallStatus;
        }

        int missing = 0;
        for (BlockPos pos : blueprint.keySet()) {
            // Nicht geladene Chunks überspringen, damit keine Chunks synchron geladen werden
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            if (!world.getBlockState(pos).isIn(WALL_BLOCKS)) {
                missing++;
            }
        }

        int percent = (int) Math.round((total - missing) * 100.0 / total);
        cachedWallStatus = new WallStatus(percent, missing, total);
        return cachedWallStatus;
    }

    /**
     * Erzwingt Neuberechnung des Mauer-Status beim nächsten Aufruf.
     */
    private void invalidateWallStatus() {
        lastWallStatusTime = 0;
        lastSectorTime = 0;
    }

    // ==================== SEKTOR-ANALYSE (Gegner-KI: Schwachstellen) ====================

    /** Anzahl Winkel-Sektoren rund um den Core für die Schwachstellen-Analyse. */
    public static final int SECTOR_COUNT = 16;
    private static final long SECTOR_CACHE_MS = 5000;
    private WallSector[] cachedSectors = null;
    private BlockPos cachedSectorCore = null;
    private long lastSectorTime = 0;

    /**
     * Teilt die Soll-Mauer in {@link #SECTOR_COUNT} Winkel-Sektoren um den Core (Winkel = atan2(dz, dx))
     * und liefert je Sektor fehlende Blöcke, den dem Core nächsten fehlenden Block und den maximalen
     * horizontalen Mauer-Radius. Gecacht für 5 Sekunden; nicht geladene Chunks zählen als intakt.
     * Muss auf dem Server-Thread aufgerufen werden.
     *
     * @param world   Welt mit der Mauer
     * @param corePos Position des Village Cores
     * @return Sektor-Array (Index = Sektor) oder null, wenn keine Mauer (Blueprint leer) existiert
     */
    public synchronized WallSector[] getSectorAnalysis(ServerWorld world, BlockPos corePos) {
        if (world == null || corePos == null || blueprint.isEmpty()) return null;
        long now = System.currentTimeMillis();
        if (cachedSectors != null && corePos.equals(cachedSectorCore) && now - lastSectorTime < SECTOR_CACHE_MS) {
            return cachedSectors;
        }
        lastSectorTime = now;
        cachedSectorCore = corePos;

        int[] missing = new int[SECTOR_COUNT];
        int[] total = new int[SECTOR_COUNT];
        double[] maxRadius = new double[SECTOR_COUNT];
        BlockPos[] nearestMissing = new BlockPos[SECTOR_COUNT];
        double[] nearestMissingDistSq = new double[SECTOR_COUNT];
        java.util.Arrays.fill(nearestMissingDistSq, Double.MAX_VALUE);

        for (BlockPos pos : blueprint.keySet()) {
            double dx = pos.getX() + 0.5 - (corePos.getX() + 0.5);
            double dz = pos.getZ() + 0.5 - (corePos.getZ() + 0.5);
            int sector = sectorOf(dx, dz);
            double radius = Math.sqrt(dx * dx + dz * dz);
            total[sector]++;
            if (radius > maxRadius[sector]) maxRadius[sector] = radius;

            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            if (world.getBlockState(pos).isIn(WALL_BLOCKS)) continue;

            missing[sector]++;
            double distSq = dx * dx + dz * dz;
            if (distSq < nearestMissingDistSq[sector]) {
                nearestMissingDistSq[sector] = distSq;
                nearestMissing[sector] = pos;
            }
        }

        WallSector[] result = new WallSector[SECTOR_COUNT];
        for (int i = 0; i < SECTOR_COUNT; i++) {
            result[i] = new WallSector(i, missing[i], total[i], nearestMissing[i], maxRadius[i]);
        }
        cachedSectors = result;
        return result;
    }

    /**
     * Sektor-Index für einen horizontalen Versatz relativ zum Core.
     *
     * @param dx X-Versatz zum Core
     * @param dz Z-Versatz zum Core
     * @return Sektor 0..SECTOR_COUNT-1
     */
    public static int sectorOf(double dx, double dz) {
        double angle = Math.atan2(dz, dx); // -PI..PI
        if (angle < 0) angle += Math.PI * 2;
        int sector = (int) (angle / (Math.PI * 2) * SECTOR_COUNT);
        return Math.min(SECTOR_COUNT - 1, Math.max(0, sector));
    }

    /**
     * Mauerseite eines Versatzes zum Core.
     *
     * @return 0=Ost, 1=Süd, 2=West, 3=Nord
     */
    public static int sideOf(double dx, double dz) {
        if (Math.abs(dx) >= Math.abs(dz)) return dx >= 0 ? 0 : 2;
        return dz >= 0 ? 1 : 3;
    }

    /**
     * MG12: Zustand der vier Mauerseiten (ungecacht). Ungeladene Blöcke zählen getrennt.
     * Muss auf dem Server-Thread aufgerufen werden.
     */
    public synchronized SideStatus[] getSideStatus(ServerWorld world, BlockPos corePos) {
        int[] total = new int[4];
        int[] missing = new int[4];
        int[] unloaded = new int[4];
        long[] hash = new long[4];
        for (BlockPos pos : blueprint.keySet()) {
            int side = sideOf(pos.getX() - corePos.getX(), pos.getZ() - corePos.getZ());
            total[side]++;
            hash[side] += pos.asLong() * 31 + 1;
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
                unloaded[side]++;
            } else if (!world.getBlockState(pos).isIn(WALL_BLOCKS)) {
                missing[side]++;
            }
        }
        SideStatus[] result = new SideStatus[4];
        for (int i = 0; i < 4; i++) {
            result[i] = new SideStatus(total[i], missing[i], unloaded[i], hash[i]);
        }
        return result;
    }

    public synchronized int getBlueprintSize() {
        return blueprint.size();
    }

    /**
     * Base-Upgrade: schreibt alle Blueprint-Positionen auf den neuen Tier-Block um
     * und tauscht (falls eine Welt übergeben wird) sofort alle aktuell stehenden
     * Wall-Blocks in der Welt gegen den neuen Block aus (sofortiges visuelles Feedback).
     */
    public synchronized void upgradeBlueprintTier(ServerWorld world, Identifier newBlockId) {
        Block newBlock = Registries.BLOCK.get(newBlockId);

        for (Map.Entry<BlockPos, Identifier> entry : blueprint.entrySet()) {
            BlockPos pos = entry.getKey();
            entry.setValue(newBlockId);

            if (world != null && world.getBlockState(pos).isIn(WALL_BLOCKS)) {
                world.setBlockState(pos, newBlock.getDefaultState());
            }
        }

        invalidateWallStatus();
        save();
        LOGGER.info("Wall blueprint auf {} aktualisiert ({} Blöcke)", newBlockId, blueprint.size());
    }

    public synchronized void save() {
        try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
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
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) return;

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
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

    public record SideStatus(int total, int missing, int unloaded, long hash) {
        /** Abgerundet: 100 erst, wenn wirklich nichts fehlt. */
        public int percent() {
            return total == 0 ? 100 : (total - missing) * 100 / total;
        }
    }

    /**
     * Mauer-Status: Prozent intakt, fehlende Blöcke, Soll-Blöcke gesamt.
     */
    public record WallStatus(int healthPercent, int missingBlocks, int totalBlocks) {}

    /**
     * Mauer-Sektor um den Core: fehlende/gesamte Soll-Blöcke, nächster fehlender Block (oder null)
     * und maximaler horizontaler Abstand eines Soll-Blocks vom Core (0 = keine Mauer im Sektor).
     */
    public record WallSector(int index, int missing, int total, BlockPos nearestMissing, double maxRadius) {}

    private record WallBlockEntry(int x, int y, int z, String blockId) {}
}
