package com.chaosstream.npc.expedition;

import com.chaosstream.ChaosMod;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.NPCStat;
import com.chaosstream.npc.stats.StatContainer;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

/**
 * Singleton für den kompletten Expeditions-Modus: Freiwilligen-Pool (Viewer-Opt-in via !expedition),
 * aktive Expeditionen (Party-Bildung, Schwierigkeit, Auflösung) und deren Persistenz.
 */
public class ExpeditionManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ExpeditionManager");
    private static ExpeditionManager instance;
    private static final String DATA_FILE = "expeditions.json";
    private static final String CHAT_EVENTS_FILE = "expedition-events.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_CHAT_UPDATES = 6;
    private static final long CHAT_EVENT_RETENTION_MILLIS = 3 * 60 * 1000L;

    private final List<ExpeditionVolunteer> volunteerPool = new ArrayList<>();
    private final Map<UUID, ActiveExpedition> activeExpeditions = new LinkedHashMap<>();
    private final List<ChatEvent> recentChatEvents = new ArrayList<>();
    private final Random random = new Random();
    private BlockPos gatePos = null; // null = Village-Core als Default (spec.md Abschnitt 5)

    private ExpeditionManager() {
        loadExpeditions();
    }

    public static ExpeditionManager getInstance() {
        if (instance == null) {
            instance = new ExpeditionManager();
        }
        return instance;
    }

    /**
     * Trägt den Worker eines Viewers als Freiwilligen ein. Nimmt bewusst die primitiven Felder statt
     * eines {@code WorkerNPC} entgegen, damit dieser Manager unabhängig von der NPC-Klasse getestet werden kann.
     * @return true wenn eingetragen, false bei fehlendem/inaktivem NPC oder bereits vorhandenem Eintrag
     */
    public synchronized boolean addVolunteer(String viewerName, UUID workerUuid, boolean workerActive) {
        if (viewerName == null || workerUuid == null || !workerActive) {
            return false;
        }
        if (isVolunteer(workerUuid)) {
            return false;
        }

        volunteerPool.add(new ExpeditionVolunteer(viewerName, workerUuid, System.currentTimeMillis()));
        LOGGER.info("Neuer Expeditions-Freiwilliger: {}", viewerName);
        return true;
    }

    public synchronized boolean isVolunteer(UUID workerUuid) {
        return volunteerPool.stream().anyMatch(v -> v.workerUuid().equals(workerUuid));
    }

    public synchronized List<ExpeditionVolunteer> getVolunteers() {
        return Collections.unmodifiableList(new ArrayList<>(volunteerPool));
    }

    public synchronized void removeVolunteer(UUID workerUuid) {
        volunteerPool.removeIf(v -> v.workerUuid().equals(workerUuid));
    }

    /**
     * Leert den Freiwilligen-Pool. Wird bei Tagesanfang (DayNightManager.onDayStart) aufgerufen -
     * Freiwilligkeit gilt nur für den jeweiligen Tag.
     */
    public synchronized void resetVolunteerPool() {
        int count = volunteerPool.size();
        volunteerPool.clear();
        if (count > 0) {
            LOGGER.info("Expeditions-Freiwilligen-Pool geleert ({} Einträge)", count);
        }
    }

    /**
     * Erfolgschance steigt um 10%/fehlendem Mitglied unter 3, gedeckelt bei 95% (spec.md Abschnitt 4).
     */
    public static double scaleSuccessChance(double baseSuccessChance, int partySize) {
        double adjusted = baseSuccessChance + (3 - partySize) * 0.10;
        return Math.min(0.95, adjusted);
    }

    /**
     * Todeschance sinkt um 3%/fehlendem Mitglied unter 3, mindestens 1% (spec.md Abschnitt 4).
     */
    public static double scaleDeathChance(double baseDeathChance, int partySize) {
        double adjusted = baseDeathChance - (3 - partySize) * 0.03;
        return Math.max(0.01, adjusted);
    }

    /**
     * Individueller Stat-Bonus: STR + DEF + HP/5 (spec.md Abschnitt 4).
     */
    public static double powerScore(StatContainer stats) {
        if (stats == null) {
            return 0.0;
        }
        return stats.getStat(NPCStat.STRENGTH) + stats.getStat(NPCStat.DEFENSE)
            + stats.getStat(NPCStat.VITALITY) / 5.0;
    }

    /**
     * Erfolgs-Bonus aus Power-Score, gedeckelt bei 15% (spec.md Abschnitt 4).
     */
    public static double successBonusFor(StatContainer stats) {
        return Math.min(0.15, powerScore(stats) * 0.01);
    }

    public enum Outcome { SUCCESS, INJURED, DEATH }

    /**
     * Reine Auflösungs-Funktion (spec.md Abschnitt 7). Rolls werden übergeben statt intern
     * gewürfelt, damit Grenzwerte deterministisch testbar sind.
     */
    public static Outcome rollOutcome(double adjustedSuccessChance, double successBonus,
                                       double adjustedDeathChance, double successRoll, double deathRoll) {
        double totalSuccessChance = Math.min(1.0, adjustedSuccessChance + successBonus);
        if (successRoll < totalSuccessChance) {
            return Outcome.SUCCESS;
        }
        if (deathRoll < adjustedDeathChance) {
            return Outcome.DEATH;
        }
        return Outcome.INJURED;
    }

    /**
     * Skaliert eine Loot-Menge nach Anzahl erfolgreicher Mitglieder relativ zur Gruppengröße,
     * gerundet (spec.md Abschnitt 7).
     */
    public static int scaleLootAmount(int rawAmount, int successCount, int partySize) {
        if (partySize <= 0 || successCount <= 0) {
            return 0;
        }
        return Math.round(rawAmount * (successCount / (float) partySize));
    }

    /**
     * Chat-Update-Intervall: clamp(duration/5, 60s, 180s) (spec.md Abschnitt 6).
     */
    public static long computeUpdateIntervalMillis(ExpeditionQuest quest) {
        long intervalSeconds = quest.getDurationSeconds() / 5;
        intervalSeconds = Math.max(60, Math.min(180, intervalSeconds));
        return intervalSeconds * 1000L;
    }

    // === Party-Bildung & Lifecycle ===

    /**
     * Startet eine Expedition mit bis zu 3 Mitgliedern. Ungültige Mitglieder (nicht ACTIVE oder
     * bereits unterwegs) werden gefiltert statt einen Fehler zu werfen (spec.md NFR). Leer nach
     * Filterung → keine Expedition.
     */
    public synchronized Optional<ActiveExpedition> startExpedition(List<WorkerNPC> requestedMembers,
                                                                     ExpeditionQuest quest, long now) {
        if (requestedMembers == null || requestedMembers.isEmpty() || quest == null) {
            return Optional.empty();
        }

        List<WorkerNPC> validMembers = new ArrayList<>();
        for (WorkerNPC member : requestedMembers) {
            if (member != null
                && member.getState() == WorkerNPC.WorkerState.ACTIVE
                && !member.isOnExpedition()
                && validMembers.size() < 3) {
                validMembers.add(member);
            }
        }

        if (validMembers.isEmpty()) {
            return Optional.empty();
        }

        BlockPos gate = getGate();

        List<UUID> memberUuids = new ArrayList<>();
        for (WorkerNPC member : validMembers) {
            member.setOnExpedition(true);
            memberUuids.add(member.getUuid());
            if (gate != null) {
                // Läuft sichtbar zum Marker; GoToPointGoal despawnt bei Ankunft (Abschnitt 5)
                member.setPatrolTarget(gate);
            }
        }

        long endsAt = now + quest.getDurationSeconds() * 1000L;
        long nextUpdateAt = now + computeUpdateIntervalMillis(quest);

        ActiveExpedition expedition = new ActiveExpedition(
            UUID.randomUUID(), memberUuids, quest, now, endsAt, nextUpdateAt, 0);
        activeExpeditions.put(expedition.getId(), expedition);
        saveExpeditions();

        LOGGER.info("Expedition gestartet: {} ({} Mitglieder, endet in {}s)",
            quest.getDisplayName(), memberUuids.size(), quest.getDurationSeconds());
        return Optional.of(expedition);
    }

    public synchronized List<ActiveExpedition> getActiveExpeditions() {
        return Collections.unmodifiableList(new ArrayList<>(activeExpeditions.values()));
    }

    // === Expeditions-Marker (Gate) ===

    /**
     * Setzt den Expeditions-Marker (analog {@code setworkplace}).
     */
    public synchronized void setGate(BlockPos pos) {
        this.gatePos = pos;
        saveExpeditions();
        LOGGER.info("Expeditions-Marker gesetzt bei {}", pos);
    }

    /**
     * Gibt den Expeditions-Marker zurück, oder die Village-Core-Position falls keiner gesetzt ist
     * (spec.md Abschnitt 5). Kann null sein, falls auch kein Village-Core existiert.
     */
    public synchronized BlockPos getGate() {
        if (gatePos != null) {
            return gatePos;
        }
        return ChaosMod.getVillageManager().hasVillageCore()
            ? ChaosMod.getVillageManager().getVillageCorePos()
            : null;
    }

    /**
     * Tick: löst fällige Expeditionen auf (spec.md Abschnitt 7). Timestamp-basiert statt
     * Tick-basiert, damit ein Server-Neustart die verbleibende Zeit nicht zurücksetzt.
     */
    public synchronized void tick(MinecraftServer server) {
        if (activeExpeditions.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        List<ActiveExpedition> due = new ArrayList<>();
        for (ActiveExpedition expedition : activeExpeditions.values()) {
            if (expedition.isDue(now)) {
                due.add(expedition);
            }
        }

        for (ActiveExpedition expedition : due) {
            resolveExpedition(expedition, server);
            activeExpeditions.remove(expedition.getId());
        }

        if (!due.isEmpty()) {
            saveExpeditions();
        }

        writeDueChatEvents(now);
    }

    /**
     * Schreibt Chat-Update-Events für noch laufende Expeditionen, deren nextUpdateAt erreicht ist
     * (spec.md Abschnitt 6). Maximal 6 Updates pro Expedition (Anti-Spam-Cap).
     */
    private void writeDueChatEvents(long now) {
        boolean changed = false;
        NPCManager npcManager = NPCManager.getInstance();

        for (ActiveExpedition expedition : activeExpeditions.values()) {
            if (expedition.getUpdatesSent() >= MAX_CHAT_UPDATES || now < expedition.getNextUpdateAt()) {
                continue;
            }

            List<UUID> members = expedition.getMemberUuids();
            if (!members.isEmpty()) {
                WorkerNPC representative = npcManager.getWorkerByUUID(members.get(0));
                String viewerName = representative != null ? representative.getViewerName() : "Unbekannt";
                recentChatEvents.add(new ChatEvent(viewerName, now));
                changed = true;
            }

            expedition.setNextUpdateAt(now + computeUpdateIntervalMillis(expedition.getQuest()));
            expedition.incrementUpdatesSent();
        }

        if (changed) {
            recentChatEvents.removeIf(e -> now - e.timestamp() > CHAT_EVENT_RETENTION_MILLIS);
            writeChatEvents();
        }
    }

    private record ChatEvent(String viewerName, long timestamp) {}

    private void writeChatEvents() {
        try {
            JsonObject root = new JsonObject();
            JsonArray array = new JsonArray();
            for (ChatEvent event : recentChatEvents) {
                JsonObject json = new JsonObject();
                json.addProperty("viewer_name", event.viewerName());
                json.addProperty("timestamp", event.timestamp());
                array.add(json);
            }
            root.add("events", array);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(CHAT_EVENTS_FILE)) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Schreiben der Expeditions-Chat-Events", e);
        }
    }

    private void resolveExpedition(ActiveExpedition expedition, MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();
        ServerWorld world = server.getOverworld();
        BlockPos returnPos = ChaosMod.getVillageManager().hasVillageCore()
            ? ChaosMod.getVillageManager().getVillageCorePos()
            : BlockPos.ORIGIN;

        ExpeditionQuest quest = expedition.getQuest();
        int partySize = expedition.getPartySize();
        double adjustedSuccess = scaleSuccessChance(quest.getBaseSuccessChance(), partySize);
        double adjustedDeath = scaleDeathChance(quest.getBaseDeathChance(), partySize);

        int successCount = 0;
        for (UUID memberUuid : expedition.getMemberUuids()) {
            WorkerNPC worker = npcManager.getWorkerByUUID(memberUuid);
            if (worker == null) {
                // Sollte nicht passieren (Worker werden nie gelöscht), defensiv trotzdem abgesichert
                continue;
            }

            double successBonus = successBonusFor(worker.getStats());
            Outcome outcome = rollOutcome(adjustedSuccess, successBonus, adjustedDeath,
                random.nextDouble(), random.nextDouble());

            switch (outcome) {
                case SUCCESS -> {
                    successCount++;
                    npcManager.onExpeditionReturn(worker, world, returnPos, true);
                }
                case INJURED -> npcManager.onExpeditionReturn(worker, world, returnPos, false);
                case DEATH -> npcManager.onExpeditionDeath(worker, world);
            }

            LOGGER.info("Expedition '{}': {} -> {}", quest.getDisplayName(), worker.getViewerName(), outcome);
        }

        if (successCount > 0) {
            creditLoot(quest, successCount, partySize);
        }

        // MO1: Ausgang in die Events von overlay-state.json
        com.chaosstream.overlay.EventTicker.add("expedition", "🧭", "Expedition " + quest.getDisplayName()
            + " beendet: " + successCount + "/" + partySize + " erfolgreich");
    }

    private void creditLoot(ExpeditionQuest quest, int successCount, int partySize) {
        ResourceManager resourceManager = ResourceManager.getInstance();

        for (ExpeditionQuest.LootRoll loot : quest.getGuaranteedLoot()) {
            int raw = loot.min() + random.nextInt(loot.max() - loot.min() + 1);
            int scaled = scaleLootAmount(raw, successCount, partySize);
            if (scaled > 0) {
                resourceManager.addResource(loot.type(), scaled);
            }
        }

        ExpeditionQuest.BonusLoot bonus = quest.getBonusLoot();
        if (bonus != null && random.nextDouble() < bonus.chance()) {
            int raw = bonus.min() + random.nextInt(bonus.max() - bonus.min() + 1);
            int scaled = scaleLootAmount(raw, successCount, partySize);
            if (scaled > 0) {
                resourceManager.addResource(bonus.type(), scaled);
            }
        }
    }

    // === Persistenz (expeditions.json, timestamp-basiert - spec.md Abschnitt 8) ===

    public synchronized void saveExpeditions() {
        try {
            JsonObject root = new JsonObject();
            JsonArray array = new JsonArray();

            for (ActiveExpedition expedition : activeExpeditions.values()) {
                JsonObject json = new JsonObject();
                json.addProperty("id", expedition.getId().toString());

                JsonArray membersJson = new JsonArray();
                for (UUID uuid : expedition.getMemberUuids()) {
                    membersJson.add(uuid.toString());
                }
                json.add("members", membersJson);

                json.addProperty("quest", expedition.getQuest().name());
                json.addProperty("started_at", expedition.getStartedAt());
                json.addProperty("ends_at", expedition.getEndsAt());
                json.addProperty("next_update_at", expedition.getNextUpdateAt());
                json.addProperty("updates_sent", expedition.getUpdatesSent());

                array.add(json);
            }

            root.add("active_expeditions", array);

            if (gatePos != null) {
                JsonObject gateJson = new JsonObject();
                gateJson.addProperty("x", gatePos.getX());
                gateJson.addProperty("y", gatePos.getY());
                gateJson.addProperty("z", gatePos.getZ());
                root.add("gate", gateJson);
            }

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(DATA_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern der Expeditionen", e);
        }
    }

    private void loadExpeditions() {
        File file = com.chaosstream.util.DataFiles.world(DATA_FILE);
        if (!file.exists()) {
            return;
        }

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            JsonArray array = root != null ? root.getAsJsonArray("active_expeditions") : null;
            if (array == null) {
                return;
            }

            for (int i = 0; i < array.size(); i++) {
                JsonObject json = array.get(i).getAsJsonObject();

                UUID id = UUID.fromString(json.get("id").getAsString());

                List<UUID> members = new ArrayList<>();
                for (JsonElement el : json.getAsJsonArray("members")) {
                    members.add(UUID.fromString(el.getAsString()));
                }

                ExpeditionQuest quest = ExpeditionQuest.valueOf(json.get("quest").getAsString());
                long startedAt = json.get("started_at").getAsLong();
                long endsAt = json.get("ends_at").getAsLong();
                long nextUpdateAt = json.get("next_update_at").getAsLong();
                int updatesSent = json.get("updates_sent").getAsInt();

                activeExpeditions.put(id,
                    new ActiveExpedition(id, members, quest, startedAt, endsAt, nextUpdateAt, updatesSent));
            }

            if (root.has("gate")) {
                JsonObject gateJson = root.getAsJsonObject("gate");
                gatePos = new BlockPos(
                    gateJson.get("x").getAsInt(),
                    gateJson.get("y").getAsInt(),
                    gateJson.get("z").getAsInt());
            }

            LOGGER.info("Expeditionen geladen: {} aktiv", activeExpeditions.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden der Expeditionen", e);
        }
    }
}
