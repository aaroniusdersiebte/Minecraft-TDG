package com.chaosstream;

import com.chaosstream.npc.WorkerNPC;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Singleton für den Friedhof am Village-Core.
 * Platziert einen Grabstein für jeden permanent gestorbenen Worker-NPC.
 *
 * Eigene Persistenz (gravestones.json), da NPCManager.saveNPCs() DEAD-Worker
 * beim Speichern überspringt - Name/Klasse/Level müssen zum Todeszeitpunkt
 * gesichert werden.
 */
public class GravestoneManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("GravestoneManager");
    private static final String DATA_FILE = "gravestones.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();


    private static final Direction ROW_DIRECTION = Direction.SOUTH;
    private static final Direction COLUMN_DIRECTION = Direction.EAST;
    private static final int GRAVEYARD_START_OFFSET = 6;
    private static final int ROW_LENGTH = 5;
    private static final int COLUMN_SPACING = 2;
    private static final int ROW_SPACING = 3;
    private static final int MAX_FALLBACK_ATTEMPTS = 20;

    private final List<GravestoneEntry> gravestones = new ArrayList<>();
    // Archivierte Gräber (nach X Ingame-Tagen vom Friedhof entfernt, Daten bleiben erhalten)
    private final List<GravestoneEntry> archivedGravestones = new ArrayList<>();
    private int nextGridIndex = 0;

    private GravestoneManager() {
        load();
    }

    public static GravestoneManager getInstance() {
        return GameContext.get(GravestoneManager.class, GravestoneManager::new);
    }

    /**
     * Platziert einen Grabstein für einen permanent gestorbenen Worker.
     * Liest die NPC-Daten sofort aus, da der Worker aus NPCManager.saveNPCs() ausgeschlossen wird.
     */
    public synchronized void placeGravestone(ServerWorld world, WorkerNPC npc) {
        if (npc == null) return;

        GravestoneEntry entry = new GravestoneEntry();
        entry.viewerName = npc.getViewerName();
        entry.npcClassName = npc.getNpcClass().name();
        entry.level = npc.getLevel();
        entry.deathTimestamp = System.currentTimeMillis();
        entry.deathWorldTime = world != null ? world.getTime() : -1;
        entry.placed = false;
        entry.gridIndex = -1;

        if (world == null || !ChaosMod.getVillageManager().hasVillageCore()) {
            gravestones.add(entry);
            save();
            LOGGER.info("Grabstein für {} aufgeschoben (kein Village-Core)", entry.viewerName);
            return;
        }

        tryPlace(world, entry);
        gravestones.add(entry);
        save();
    }

    /**
     * Versucht noch nicht platzierte Grabsteine nachzuholen (z.B. sobald ein Core existiert).
     */
    public synchronized void flushPendingIfAny(MinecraftServer server) {
        if (server == null) return;
        boolean anyPending = gravestones.stream().anyMatch(g -> !g.placed);
        if (!anyPending) return;
        if (!ChaosMod.getVillageManager().hasVillageCore()) return;

        ServerWorld world = server.getOverworld();
        if (world == null) return;

        boolean changed = false;
        for (GravestoneEntry entry : gravestones) {
            if (entry.placed) continue;
            if (tryPlace(world, entry)) changed = true;
        }
        if (changed) save();
    }

    private boolean tryPlace(ServerWorld world, GravestoneEntry entry) {
        // Belegte Plätze aktiver Gräber überspringen (durch Archivierung können Lücken entstehen)
        Set<Integer> usedIndices = new HashSet<>();
        for (GravestoneEntry g : gravestones) {
            if (g.placed && g.gridIndex >= 0) usedIndices.add(g.gridIndex);
        }

        int gridIndex = nextGridIndex - 1;
        for (int attempt = 0; attempt < MAX_FALLBACK_ATTEMPTS; attempt++) {
            gridIndex++;
            while (usedIndices.contains(gridIndex)) gridIndex++;
            BlockPos pos = computeGravePosition(world, gridIndex);
            if (pos == null) continue;
            if (!isPositionSafe(world, pos)) continue;

            buildGravestoneStructure(world, pos, entry);
            playGravestoneEffects(world, pos);

            entry.position = pos;
            entry.gridIndex = gridIndex;
            entry.placed = true;
            nextGridIndex = gridIndex + 1;

            LOGGER.info("Grabstein platziert für {} an {}", entry.viewerName, pos);
            return true;
        }

        LOGGER.warn("Konnte keinen freien Grabstein-Platz finden für {} (verschoben)", entry.viewerName);
        return false;
    }

    private BlockPos computeGravePosition(ServerWorld world, int gridIndex) {
        BlockPos core = ChaosMod.getVillageManager().getVillageCorePos();
        if (core == null) return null;

        int row = gridIndex / ROW_LENGTH;
        int col = gridIndex % ROW_LENGTH;
        int colOffset = col - ROW_LENGTH / 2;

        BlockPos base = core
            .offset(ROW_DIRECTION, GRAVEYARD_START_OFFSET + row * ROW_SPACING)
            .offset(COLUMN_DIRECTION, colOffset * COLUMN_SPACING);

        return findGroundY(world, base, core.getY());
    }

    private BlockPos findGroundY(ServerWorld world, BlockPos columnPos, int startY) {
        for (int dy = -3; dy <= 3; dy++) {
            BlockPos candidate = new BlockPos(columnPos.getX(), startY + dy, columnPos.getZ());
            if (world.getBlockState(candidate).isReplaceable()
                && world.getBlockState(candidate.up()).isReplaceable()
                && !world.getBlockState(candidate.down()).isReplaceable()) {
                return candidate;
            }
        }
        return new BlockPos(columnPos.getX(), startY, columnPos.getZ());
    }

    private boolean isPositionSafe(ServerWorld world, BlockPos pos) {
        return world.getBlockState(pos).isReplaceable()
            && world.getBlockState(pos.up()).isReplaceable()
            && !world.getBlockState(pos.down()).isReplaceable();
    }

    private void buildGravestoneStructure(ServerWorld world, BlockPos pos, GravestoneEntry entry) {
        world.setBlockState(pos, Blocks.COBBLESTONE_WALL.getDefaultState());
        BlockPos signPos = pos.up();
        world.setBlockState(signPos, Blocks.OAK_SIGN.getDefaultState());
        writeSignText(world, signPos, entry);

        BlockPos lanternPos = pos.offset(COLUMN_DIRECTION, 1);
        if (isPositionSafe(world, lanternPos)) {
            world.setBlockState(lanternPos, Blocks.SOUL_LANTERN.getDefaultState());
        }
    }

    private void writeSignText(ServerWorld world, BlockPos signPos, GravestoneEntry entry) {
        if (world.getBlockEntity(signPos) instanceof SignBlockEntity sign) {
            String className = resolveClassDisplayName(entry.npcClassName);
            sign.changeText(text -> text
                .withMessage(0, Text.literal(entry.viewerName))
                .withMessage(1, Text.literal(className))
                .withMessage(2, Text.literal("Level " + entry.level))
                .withMessage(3, Text.literal("§8☠ Gefallen")), true);
        }
    }

    private String resolveClassDisplayName(String npcClassName) {
        try {
            return com.chaosstream.npc.NPCClass.valueOf(npcClassName).getDisplayName();
        } catch (Exception e) {
            return npcClassName;
        }
    }

    private void playGravestoneEffects(ServerWorld world, BlockPos pos) {
        world.spawnParticles(ParticleTypes.SOUL,
            pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5,
            20, 0.3, 0.5, 0.3, 0.02);
        world.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            8, 0.2, 0.3, 0.2, 0.01);
        world.playSound(null, pos, SoundEvents.BLOCK_SOUL_SAND_BREAK, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(1.0f), 0.7f);
        world.playSound(null, pos, SoundEvents.ENTITY_WITHER_AMBIENT, SoundCategory.AMBIENT, com.chaosstream.util.SoundMix.v(0.3f), 1.6f);
    }

    /**
     * Verschiebt Gräber, die länger als maxAgeTicks (Ingame-Weltzeit) bestehen, ins Archiv
     * und entfernt ihre Grabstein-Blöcke vom Friedhof. Der freie Platz wird wiederverwendet.
     * Alt-Einträge ohne Weltzeit (vor dem Archiv-Feature) starten ihre Frist ab jetzt.
     * Muss auf dem Server-Thread aufgerufen werden.
     *
     * @param world Overworld (für Weltzeit und Block-Entfernung)
     * @param maxAgeTicks Maximales Alter eines Grabs in Ticks
     * @return Liste der soeben archivierten Gräber (für Chat-Hinweise)
     */
    public synchronized List<GravestoneEntry> archiveExpiredGraves(ServerWorld world, long maxAgeTicks) {
        List<GravestoneEntry> archived = new ArrayList<>();
        if (world == null) return archived;

        long now = world.getTime();
        boolean changed = false;

        Iterator<GravestoneEntry> it = gravestones.iterator();
        while (it.hasNext()) {
            GravestoneEntry entry = it.next();

            // Abwärtskompatibilität: fehlende Weltzeit -> Frist beginnt jetzt
            if (entry.deathWorldTime < 0) {
                entry.deathWorldTime = now;
                changed = true;
                continue;
            }

            if (now - entry.deathWorldTime < maxAgeTicks) continue;

            if (entry.placed && entry.position != null) {
                removeGravestoneStructure(world, entry.position);
                if (entry.gridIndex >= 0 && entry.gridIndex < nextGridIndex) {
                    nextGridIndex = entry.gridIndex;  // Platz wieder freigeben
                }
            }
            entry.placed = false;
            entry.archivedWorldTime = now;

            it.remove();
            archivedGravestones.add(entry);
            archived.add(entry);
            changed = true;
            LOGGER.info("Grab von {} archiviert (älter als {} Ticks)", entry.viewerName, maxAgeTicks);
        }

        if (changed) save();
        return archived;
    }

    /**
     * Entfernt Schild, Mauer und Laterne eines Grabsteins (nur wenn die Blöcke noch passen).
     * Schild zuerst, damit es nicht als Item droppt, wenn die Mauer darunter verschwindet.
     */
    private void removeGravestoneStructure(ServerWorld world, BlockPos pos) {
        BlockPos signPos = pos.up();
        if (world.getBlockState(signPos).isOf(Blocks.OAK_SIGN)) {
            world.removeBlock(signPos, false);
        }
        if (world.getBlockState(pos).isOf(Blocks.COBBLESTONE_WALL)) {
            world.removeBlock(pos, false);
        }
        BlockPos lanternPos = pos.offset(COLUMN_DIRECTION, 1);
        if (world.getBlockState(lanternPos).isOf(Blocks.SOUL_LANTERN)) {
            world.removeBlock(lanternPos, false);
        }
        world.spawnParticles(ParticleTypes.SOUL,
            pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
            15, 0.3, 0.5, 0.3, 0.02);
    }

    public synchronized List<GravestoneEntry> getArchivedGravestones() {
        return new ArrayList<>(archivedGravestones);
    }

    public synchronized List<GravestoneEntry> getAllGravestones() {
        return new ArrayList<>(gravestones);
    }

    public synchronized int getGravestoneCount() {
        return gravestones.size();
    }

    // === Persistenz ===

    public synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonArray gravesArray = new JsonArray();
            for (GravestoneEntry entry : gravestones) {
                gravesArray.add(entryToJson(entry));
            }
            root.add("graves", gravesArray);

            JsonArray archivedArray = new JsonArray();
            for (GravestoneEntry entry : archivedGravestones) {
                archivedArray.add(entryToJson(entry));
            }
            root.add("archived_graves", archivedArray);
            root.addProperty("next_grid_index", nextGridIndex);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern von gravestones.json", e);
        }
    }

    private void load() {
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) return;

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null) return;

            gravestones.clear();
            JsonArray gravesArray = root.getAsJsonArray("graves");
            if (gravesArray != null) {
                for (int i = 0; i < gravesArray.size(); i++) {
                    gravestones.add(entryFromJson(gravesArray.get(i).getAsJsonObject()));
                }
            }

            // Archiv (fehlt in alten Dateien -> leer)
            archivedGravestones.clear();
            JsonArray archivedArray = root.getAsJsonArray("archived_graves");
            if (archivedArray != null) {
                for (int i = 0; i < archivedArray.size(); i++) {
                    archivedGravestones.add(entryFromJson(archivedArray.get(i).getAsJsonObject()));
                }
            }

            nextGridIndex = root.has("next_grid_index") ? root.get("next_grid_index").getAsInt() : gravestones.size();
            LOGGER.info("Grabsteine geladen: {} ({} platziert, {} archiviert)", gravestones.size(),
                gravestones.stream().filter(g -> g.placed).count(), archivedGravestones.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden von gravestones.json", e);
        }
    }

    private JsonObject entryToJson(GravestoneEntry entry) {
        JsonObject json = new JsonObject();
        if (entry.position != null) {
            json.addProperty("x", entry.position.getX());
            json.addProperty("y", entry.position.getY());
            json.addProperty("z", entry.position.getZ());
        }
        json.addProperty("viewer_name", entry.viewerName);
        json.addProperty("npc_class", entry.npcClassName);
        json.addProperty("level", entry.level);
        json.addProperty("death_time", entry.deathTimestamp);
        json.addProperty("death_world_time", entry.deathWorldTime);
        json.addProperty("grid_index", entry.gridIndex);
        json.addProperty("placed", entry.placed);
        if (entry.archivedWorldTime >= 0) {
            json.addProperty("archived_world_time", entry.archivedWorldTime);
        }
        return json;
    }

    private GravestoneEntry entryFromJson(JsonObject json) {
        GravestoneEntry entry = new GravestoneEntry();
        if (json.has("x") && json.has("y") && json.has("z")) {
            entry.position = new BlockPos(
                json.get("x").getAsInt(),
                json.get("y").getAsInt(),
                json.get("z").getAsInt());
        }
        entry.viewerName = json.get("viewer_name").getAsString();
        entry.npcClassName = json.get("npc_class").getAsString();
        entry.level = json.get("level").getAsInt();
        entry.deathTimestamp = json.get("death_time").getAsLong();
        // Abwärtskompatibel: fehlende Weltzeit = -1 (wird beim nächsten Check nachgetragen)
        entry.deathWorldTime = json.has("death_world_time") ? json.get("death_world_time").getAsLong() : -1;
        entry.archivedWorldTime = json.has("archived_world_time") ? json.get("archived_world_time").getAsLong() : -1;
        entry.gridIndex = json.has("grid_index") ? json.get("grid_index").getAsInt() : -1;
        entry.placed = json.has("placed") && json.get("placed").getAsBoolean();
        return entry;
    }

    public static class GravestoneEntry {
        public BlockPos position;
        public String viewerName;
        public String npcClassName;
        public int level;
        public long deathTimestamp;
        /** Weltzeit (world.getTime()) beim Tod, -1 = unbekannt (Alt-Daten) */
        public long deathWorldTime = -1;
        /** Weltzeit der Archivierung, -1 = nicht archiviert */
        public long archivedWorldTime = -1;
        public int gridIndex;
        public boolean placed;
    }
}
