package com.chaosstream.revival;

import com.chaosstream.GameContext;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.ChaosMod;
import com.chaosstream.GravestoneManager;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.stats.StatContainer;
import com.google.gson.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.*;

/**
 * Singleton Manager für Revival-System
 */
public class RevivalManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("RevivalManager");
    private static final String DATA_FILE = "revival-queue.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long TICKS_PER_DAY = 24000L;           // Ein Ingame-Tag in Ticks
    private static final long GRAVE_ARCHIVE_AFTER_DAYS = 7L;    // Gräber nach X Ingame-Tagen archivieren

    private final RevivalQueue queue = new RevivalQueue();
    private int ticksSinceRevival = 0;
    private int revivalInterval = 6000;  // 5 Min (default: 1 Heiler)
    private int activeHealerCount = 0;   // Aktive Heiler (0 = keine Wiederbelebung)

    private RevivalManager() {
        loadQueue();
    }

    public static RevivalManager getInstance() {
        return GameContext.get(RevivalManager.class, RevivalManager::new);
    }

    /**
     * Fügt toten NPC zur Queue hinzu
     */
    public void addToQueue(com.chaosstream.npc.WorkerNPC npc, long deathTime, BlockPos deathPos) {
        queue.add(npc, deathTime, deathPos);
        LOGGER.info("NPC zur Revival-Queue hinzugefügt: {}", npc.getViewerName());
        saveQueue();
    }

    /**
     * Tick-Methode (nur tagsüber und NUR wenn Heiler vorhanden!)
     * NPCs werden NICHT in der Nacht wiederbelebt.
     * NPCs werden NICHT wiederbelebt wenn keine Heiler arbeiten.
     */
    public void tick(MinecraftServer server) {
        // NUR tagsüber wiederbeleben (vor 13000 Ticks = vor Nachtanbruch)
        long dayTime = server.getOverworld().getTimeOfDay() % 24000;
        if (dayTime >= 13000) {
            // Es ist Nacht - keine Wiederbelebung
            return;
        }

        if (queue.size() == 0) return;

        // Update Revival-Interval basierend auf Heiler-Anzahl
        updateRevivalInterval();

        // WICHTIG: Ohne Heiler keine Wiederbelebung!
        if (activeHealerCount == 0) {
            // Timer pausiert wenn keine Heiler arbeiten
            return;
        }

        ticksSinceRevival++;

        if (ticksSinceRevival >= revivalInterval) {
            processNextRevival(server);
            ticksSinceRevival = 0;
        }
    }

    /**
     * Update Revival-Intervall basierend auf Heiler-Anzahl
     * Bei 0 Heilern: Keine Wiederbelebung (Intervall ignoriert)
     */
    private void updateRevivalInterval() {
        Map<NPCClass, Integer> counts = NPCManager.getInstance().getWorkerCountByClass();
        activeHealerCount = 0;
        for (Map.Entry<NPCClass, Integer> entry : counts.entrySet()) {
            if (entry.getKey().heals()) activeHealerCount += entry.getValue();
        }

        // Intervall nur relevant wenn Heiler vorhanden
        revivalInterval = switch (activeHealerCount) {
            case 0 -> 6000;     // Kein Revival (aber speichern für GUI)
            case 1 -> 6000;     // 5 Min
            case 2 -> 3600;     // 3 Min
            default -> 2400;    // 2 Min (3+ Heiler)
        };
    }

    /**
     * Verarbeitet nächstes Revival
     */
    private void processNextRevival(MinecraftServer server) {
        RevivalQueue.RevivalEntry entry = queue.poll();
        if (entry == null) return;

        // Check Ressourcen: Essen (MP8: chaos-balance.json "costs.revival_food")
        int foodCost = BalanceConfig.get().getInt("costs.revival_food");
        ResourceManager resourceManager = ResourceManager.getInstance();
        if (!resourceManager.consumeResource(ResourceType.FOOD, foodCost)) {
            LOGGER.warn("Nicht genug Essen für Revival! (benötigt: {})", foodCost);
            queue.add(entry.npc, entry.deathTime, entry.deathPos);  // Zurück in Queue
            return;
        }

        // Tracking für Resource-Flow Overlay
        com.chaosstream.economy.ResourceFlowTracker.getInstance()
            .recordConsumption(ResourceType.FOOD, foodCost, "REVIVAL");

        // Respawn
        ServerWorld world = server.getOverworld();
        BlockPos spawnPos = ChaosMod.getVillageManager().getVillageCorePos();
        if (spawnPos == null) spawnPos = entry.deathPos;

        NPCManager.getInstance().respawnNPC(world, spawnPos, entry.npc);
        com.chaosstream.speech.SpeechManager.getInstance().event( // MZ14
            NPCManager.getInstance().getEntityByWorkerUUID(entry.npc.getUuid()),
            com.chaosstream.speech.SpeechManager.Line.RESCUE);
        com.chaosstream.overlay.NightSummary.onRevive();
        com.chaosstream.recap.RecapManager.getInstance().recordRevive(); // MO8

        LOGGER.info("NPC wiederbelebt: {}", entry.npc.getViewerName());
        saveQueue();
    }

    /**
     * Check Permadeath (bei Tag-Ende)
     */
    public void checkPermadeath(MinecraftServer server) {
        // Hinweis: Die Revival-Queue selbst wird bei jedem Nachtanbruch geleert
        // (resetQueueOnNightfall) - dort bleibt kein NPC länger als einen Tag.
        // Hier werden die Gräber permanent toter NPCs nach GRAVE_ARCHIVE_AFTER_DAYS archiviert.
        if (server == null) return;
        ServerWorld world = server.getOverworld();
        if (world == null) return;

        List<GravestoneManager.GravestoneEntry> archived = GravestoneManager.getInstance()
            .archiveExpiredGraves(world, GRAVE_ARCHIVE_AFTER_DAYS * TICKS_PER_DAY);

        for (GravestoneManager.GravestoneEntry entry : archived) {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                player.sendMessage(Text.literal("§8§l[FRIEDHOF] §r§7Das Grab von §e" + entry.viewerName
                    + " §7wurde nach §f" + GRAVE_ARCHIVE_AFTER_DAYS + " Tagen §7ins Archiv verlegt. Ruhe in Frieden."), false);
            }
        }

        LOGGER.debug("Permadeath-Check: {} Gräber archiviert", archived.size());
    }

    /**
     * Resettet die Revival-Queue bei Nachtanbruch (13000 Ticks)
     * NPCs die noch nicht wiederbelebt wurden, werden DEAD markiert
     */
    public void resetQueueOnNightfall() {
        int pendingCount = queue.size();

        if (pendingCount > 0) {
            LOGGER.warn("=== NACHT-RESET: {} NPCs in Revival-Queue werden DEAD markiert! ===", pendingCount);

            // Markiere alle NPCs in Queue als DEAD (permanent tot)
            for (RevivalQueue.RevivalEntry entry : queue.getAll()) {
                // KRITISCH: Setze Worker-State auf DEAD
                entry.npc.setState(com.chaosstream.npc.WorkerNPC.WorkerState.DEAD);
                LOGGER.info("NPC {} ist permanent tot (Revival-Queue Reset)", entry.npc.getViewerName());
                com.chaosstream.recap.RecapManager.getInstance().markPermanent(entry.npc.getViewerName()); // MO8

                // Grabstein setzen, BEVOR NPCManager.saveNPCs() den DEAD-Worker verwirft
                MinecraftServer server = ChaosMod.getServer();
                if (server != null) {
                    com.chaosstream.GravestoneManager.getInstance().placeGravestone(server.getOverworld(), entry.npc);
                }
            }

            // Leere Queue
            queue.clear();
            saveQueue();

            // NPCs speichern (State-Änderung persistieren)
            NPCManager.getInstance().saveNPCs();

            LOGGER.warn("Revival-Queue geleert. Diese NPCs können erst nach Server-Neustart zurückkehren.");
        }
    }

    // === Persistenz ===

    public void saveQueue() {
        try {
            JsonObject root = new JsonObject();
            JsonArray queueArray = new JsonArray();

            for (RevivalQueue.RevivalEntry entry : queue.getAll()) {
                JsonObject entryJson = new JsonObject();
                entryJson.addProperty("uuid", entry.npc.getUuid().toString());
                entryJson.addProperty("viewer_name", entry.npc.getViewerName());
                entryJson.addProperty("class", entry.npc.getNpcClass().name());
                entryJson.addProperty("class_version", 2);
                entryJson.addProperty("level", entry.npc.getLevel());
                entryJson.addProperty("death_time", entry.deathTime);

                JsonObject posJson = new JsonObject();
                posJson.addProperty("x", entry.deathPos.getX());
                posJson.addProperty("y", entry.deathPos.getY());
                posJson.addProperty("z", entry.deathPos.getZ());
                entryJson.add("death_pos", posJson);

                queueArray.add(entryJson);
            }

            root.add("queue", queueArray);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Revival-Queue", e);
        }
    }

    private void loadQueue() {
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) {
            LOGGER.info("Keine revival-queue.json gefunden");
            return;
        }

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonArray queueArray = root.getAsJsonArray("queue");

            if (queueArray == null) return;

            for (int i = 0; i < queueArray.size(); i++) {
                JsonObject entryJson = queueArray.get(i).getAsJsonObject();

                UUID uuid = UUID.fromString(entryJson.get("uuid").getAsString());
                String viewerName = entryJson.get("viewer_name").getAsString();
                NPCClass npcClass = NPCClass.fromSave(entryJson.get("class").getAsString(),
                    entryJson.has("class_version") ? entryJson.get("class_version").getAsInt() : 0,
                    entryJson.has("level") ? entryJson.get("level").getAsInt() : 1);
                long deathTime = entryJson.get("death_time").getAsLong();

                JsonObject posJson = entryJson.getAsJsonObject("death_pos");
                BlockPos deathPos = new BlockPos(
                    posJson.get("x").getAsInt(),
                    posJson.get("y").getAsInt(),
                    posJson.get("z").getAsInt()
                );

                // Revival: Worker wird als INACTIVE geladen (kann später reaktiviert werden)
                com.chaosstream.npc.WorkerNPC npc = new com.chaosstream.npc.WorkerNPC(
                    uuid, viewerName, npcClass, null, 0, 0, deathPos, deathTime,
                    com.chaosstream.npc.WorkerNPC.WorkerState.INACTIVE,
                    0, 1, new StatContainer(), null, new java.util.EnumMap<>(com.chaosstream.economy.ResourceType.class));
                queue.add(npc, deathTime, deathPos);
            }

            LOGGER.info("Revival-Queue geladen: {} NPCs", queue.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Revival-Queue", e);
        }
    }

    // ===== GUI Getter-Methoden =====

    /**
     * Gibt die Revival-Queue zurück (für GUI)
     */
    public RevivalQueue getQueue() {
        return queue;
    }

    /**
     * Gibt den Namen des NPCs zurück, der gerade wiederbelebt wird (erster in Queue)
     * @return NPC-Name oder null wenn Queue leer ODER keine Heiler aktiv
     */
    public String getCurrentlyRevivingName() {
        if (queue.size() == 0) return null;
        // Ohne Heiler wird niemand aktiv wiederbelebt
        if (activeHealerCount == 0) return null;
        List<com.chaosstream.npc.WorkerNPC> next = queue.getNextRevivals(1);
        return next.isEmpty() ? null : next.get(0).getViewerName();
    }

    /**
     * Gibt die verbleibende Zeit bis zum nächsten Revival in Sekunden zurück
     * @return Sekunden oder 0 wenn Queue leer
     */
    public int getRemainingRevivalSeconds() {
        if (queue.size() == 0) return 0;
        int remainingTicks = revivalInterval - ticksSinceRevival;
        return Math.max(0, remainingTicks / 20); // Ticks zu Sekunden
    }

    /**
     * Gibt das aktuelle Revival-Intervall in Sekunden zurück
     * @return Revival-Intervall in Sekunden
     */
    public int getRevivalIntervalSeconds() {
        return revivalInterval / 20;
    }

    /**
     * Gibt die Klasse des NPCs zurück, der gerade wiederbelebt wird
     * @return NPCClass oder null wenn Queue leer ODER keine Heiler aktiv
     */
    public String getCurrentlyRevivingClass() {
        if (queue.size() == 0) return null;
        // Ohne Heiler wird niemand aktiv wiederbelebt
        if (activeHealerCount == 0) return null;
        List<com.chaosstream.npc.WorkerNPC> next = queue.getNextRevivals(1);
        return next.isEmpty() ? null : next.get(0).getNpcClass().getDisplayName();
    }

    /**
     * Gibt die Anzahl der aktiven Heiler zurück
     * @return Anzahl der Heiler (0 = keine Wiederbelebung möglich)
     */
    public int getActiveHealerCount() {
        return activeHealerCount;
    }

    /**
     * Gibt die Geschwindigkeitsstufe basierend auf Heiler-Anzahl zurück
     * @return "Keine Heiler" / "Normal" / "Schnell" / "Sehr schnell"
     */
    public String getRevivalSpeedLabel() {
        return switch (activeHealerCount) {
            case 0 -> "Pausiert";
            case 1 -> "Normal (5 Min)";
            case 2 -> "Schnell (3 Min)";
            default -> "Sehr schnell (2 Min)";
        };
    }

    // ===== VIEWER INSTANT REVIVE =====

    /**
     * Sofortige Wiederbelebung eines NPCs durch Viewer-Command
     * Überspringt die Warteschlange und Ressourcen-Kosten
     *
     * @param npcName Name des NPCs der wiederbelebt werden soll
     * @param server MinecraftServer
     * @return true wenn erfolgreich, false wenn NPC nicht in Queue gefunden
     */
    public boolean instantRevive(String npcName, MinecraftServer server) {
        // Suche NPC in Queue by Name
        RevivalQueue.RevivalEntry foundEntry = null;
        for (RevivalQueue.RevivalEntry entry : queue.getAll()) {
            if (entry.npc.getViewerName().equalsIgnoreCase(npcName)) {
                foundEntry = entry;
                break;
            }
        }

        if (foundEntry == null) {
            LOGGER.warn("Instant Revive: NPC {} nicht in Revival-Queue gefunden", npcName);
            return false;
        }

        // Entferne aus Queue
        queue.remove(foundEntry);

        // Spawn-Position: Core oder Death-Position
        ServerWorld world = server.getOverworld();
        BlockPos spawnPos = ChaosMod.getVillageManager().getVillageCorePos();
        if (spawnPos == null) spawnPos = foundEntry.deathPos;

        // Respawn NPC
        NPCManager.getInstance().respawnNPC(world, spawnPos, foundEntry.npc);
        com.chaosstream.speech.SpeechManager.getInstance().event( // MZ14
            NPCManager.getInstance().getEntityByWorkerUUID(foundEntry.npc.getUuid()),
            com.chaosstream.speech.SpeechManager.Line.RESCUE);
        com.chaosstream.overlay.NightSummary.onRevive();
        com.chaosstream.recap.RecapManager.getInstance().recordRevive(); // MO8

        // Visuelle Effekte: Totem-Partikel
        world.spawnParticles(
            net.minecraft.particle.ParticleTypes.TOTEM_OF_UNDYING,
            spawnPos.getX() + 0.5, spawnPos.getY() + 1.0, spawnPos.getZ() + 0.5,
            50, 0.5, 1.0, 0.5, 0.3
        );

        // Sound-Effekt: Totem
        world.playSound(
            null, spawnPos,
            net.minecraft.sound.SoundEvents.ITEM_TOTEM_USE,
            net.minecraft.sound.SoundCategory.PLAYERS,
            com.chaosstream.util.SoundMix.v(1.0f), 1.0f
        );

        LOGGER.info("Instant Revive: NPC {} sofort wiederbelebt!", npcName);
        saveQueue();
        return true;
    }

    /**
     * Prüft ob ein NPC in der Revival-Queue ist
     * @param npcName Name des NPCs
     * @return true wenn in Queue
     */
    public boolean isInQueue(String npcName) {
        for (RevivalQueue.RevivalEntry entry : queue.getAll()) {
            if (entry.npc.getViewerName().equalsIgnoreCase(npcName)) {
                return true;
            }
        }
        return false;
    }
}
