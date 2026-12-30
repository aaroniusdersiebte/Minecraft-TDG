package com.chaosstream.quest;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.GameContext;
import com.chaosstream.VillageManager;
import com.chaosstream.WallBlueprintManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.TheoreticalFlowCalculator;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.XPManager;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.season.SeasonManager;
import com.chaosstream.util.DataFiles;
import com.chaosstream.util.SoundMix;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * MG12: Tagesaufträge. Ab Tagesanbruch gilt ein Ziel bis zum nächsten Morgen; wer es schafft, bekommt
 * Rohstoffe und NPC-XP. Stand: {@code <welt>/chaosstream/daily-quest.json}. Nur vom Server-Thread aufrufen.
 */
public final class DailyQuestManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE = "daily-quest.json";
    private static final String[] SIDES = {"Ost", "Süd", "West", "Nord"};
    /** Nur tagsüber nachträglich vergeben; den Morgen übernimmt onDawn. */
    private static final long SUNSET_TICK = 12000;

    private final Random random = new Random();
    private QuestState state = new QuestState();

    private DailyQuestManager() {
        load();
    }

    public static DailyQuestManager getInstance() {
        return GameContext.get(DailyQuestManager.class, DailyQuestManager::new);
    }

    // ===== Ablauf =====

    /** Tagesanbruch, vor der Saison-Auswertung (ein Saison-Ende verwirft den Auftrag samt Belohnung). */
    public void evaluateDawn(MinecraftServer server) {
        VillageManager vm = ChaosMod.getVillageManager();
        Boolean success = state.resolveAtDawn(vm != null && vm.hasVillageCore() && !vm.isGameOver());
        if (success == null) return;
        save();
        if (success) reward(server); else announceFailure(server);
    }

    /** Tagesanbruch, nach Saison und Karten: Auftrag für den neuen Tag. */
    public void drawNew(MinecraftServer server) {
        state.clear();
        if (canAssign()) assign(server);
        save();
    }

    /** Alle 20 Ticks: erster Auftrag, Fortschritt. */
    public void tick(MinecraftServer server) {
        if (server.getPlayerManager().getPlayerList().isEmpty()) return;
        if (state.type == null) {
            if (server.getOverworld().getTimeOfDay() % 24000 < SUNSET_TICK && canAssign() && assign(server)) save();
            return;
        }
        if (!state.isActive()) return;

        switch (state.type) {
            case STOCK -> update(server, ResourceManager.getInstance()
                .getResourceCount(ResourceType.fromString(state.resource)));
            case WALL_SIDE -> checkWall(server);
            default -> {
            }
        }
    }

    private boolean canAssign() {
        if (!state.enabled) return false;
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm == null || !vm.hasVillageCore() || vm.isGameOver()) return false;
        SeasonManager season = SeasonManager.getInstance();
        return !season.isEnabled() || season.getState().isRunning();
    }

    /** Zieht einen erfüllbaren Auftrag, möglichst nicht denselben wie zuletzt. */
    private boolean assign(MinecraftServer server) {
        BalanceConfig config = BalanceConfig.get();
        VillageManager vm = ChaosMod.getVillageManager();
        boolean waves = ChaosSettingsManager.getInstance().isWavesEnabled();

        WallBlueprintManager.SideStatus[] sides = WallBlueprintManager.getInstance()
            .getSideStatus(server.getOverworld(), vm.getVillageCorePos());
        int worstSide = 0;
        for (int i = 1; i < sides.length; i++) {
            if (sides[i].missing() > sides[worstSide].missing()) worstSide = i;
        }
        List<ResourceType> produced = new ArrayList<>();
        TheoreticalFlowCalculator.getInstance().calculateProductionRates().forEach((type, rate) -> {
            if (type.isRawResource() && rate > 0) produced.add(type);
        });

        List<QuestType> options = new ArrayList<>();
        if (sides[worstSide].missing() >= config.getInt("quests.wall_side.min_missing")) options.add(QuestType.WALL_SIDE);
        if (waves && NPCManager.getInstance().getAllWorkers().stream()
                .anyMatch(w -> w.getState() == WorkerNPC.WorkerState.ACTIVE)) {
            options.add(QuestType.NO_NPC_DEATH);
        }
        if (waves) {
            options.add(QuestType.CORE_UNTOUCHED);
            options.add(QuestType.KILLS);
        }
        if (!produced.isEmpty()) options.add(QuestType.STOCK);
        if (options.size() > 1) options.remove(state.lastType);
        if (options.isEmpty()) return false;

        QuestType type = options.get(random.nextInt(options.size()));
        switch (type) {
            case WALL_SIDE -> {
                state.start(type, 100);
                state.side = worstSide;
                state.blueprintHash = sides[worstSide].hash();
                state.progress = sides[worstSide].percent();
            }
            case KILLS -> state.start(type, Math.min(config.getInt("quests.kills.max"),
                config.getInt("quests.kills.target")
                    + config.getInt("quests.kills.per_night") * vm.getDaysSurvived()));
            case STOCK -> {
                ResourceType resource = produced.get(random.nextInt(produced.size()));
                double rate = TheoreticalFlowCalculator.getInstance().calculateProductionRates().get(resource);
                int stock = ResourceManager.getInstance().getResourceCount(resource);
                int amount = Math.max(config.getInt("quests.stock.min_amount"),
                    (int) Math.ceil(rate * config.getInt("quests.stock.production_minutes")));
                state.start(type, stock + amount);
                state.resource = resource.name();
                state.progress = stock;
            }
            default -> state.start(type, 0);
        }

        broadcast(server, "§b§l🎯 Tagesauftrag: §r§f" + title() + " §7→ §a" + rewardText());
        sound(server, SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value());
        EventTicker.add("quest", "🎯", "Tagesauftrag: " + title());
        return true;
    }

    private void checkWall(MinecraftServer server) {
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm == null || !vm.hasVillageCore()) return;
        WallBlueprintManager.SideStatus side = WallBlueprintManager.getInstance()
            .getSideStatus(server.getOverworld(), vm.getVillageCorePos())[state.side];
        if (side.hash() != state.blueprintHash) {
            // Neuer Blueprint: sonst wäre der Auftrag durch Neu-Erfassen erfüllbar.
            // tick() vergibt nur tagsüber neu (kein geschenkter Auftrag kurz vor dem Morgen).
            reset();
            return;
        }
        // Ungeladene Blöcke sind unbekannt, nicht intakt
        if (side.unloaded() == 0) update(server, side.percent());
    }

    private void update(MinecraftServer server, int value) {
        if (!state.progress(value)) return;
        save();
        reward(server);
    }

    // ===== Ereignisse =====

    public void onMonsterKill() {
        if (!state.isActive(QuestType.KILLS)) return;
        MinecraftServer server = ChaosMod.getServer();
        if (server != null) update(server, state.progress + 1);
    }

    public void onNpcDeath() {
        failIf(QuestType.NO_NPC_DEATH);
    }

    /** Dorfkern hat HP verloren. */
    public void onCoreDamaged() {
        failIf(QuestType.CORE_UNTOUCHED);
    }

    private void failIf(QuestType type) {
        if (!state.isActive(type)) return;
        state.fail();
        save();
        MinecraftServer server = ChaosMod.getServer();
        if (server != null) announceFailure(server);
    }

    /** Game Over, neue Saison oder Admin-Reset: Auftrag ohne Belohnung verwerfen. */
    public void reset() {
        state.clear();
        save();
    }

    public void setEnabled(boolean enabled) {
        state.enabled = enabled;
        if (!enabled) state.clear();
        save();
    }

    // ===== Belohnung =====

    private void reward(MinecraftServer server) {
        BalanceConfig config = BalanceConfig.get();
        String path = "quests." + state.type.id();
        int amount = config.getInt(path + ".reward_resources");
        int xp = config.getInt(path + ".reward_xp");

        ResourceManager resources = ResourceManager.getInstance();
        for (ResourceType type : ResourceType.values()) {
            if (type.isRawResource()) resources.addResource(type, amount);
        }
        resources.saveResources();
        for (WorkerNPC worker : new ArrayList<>(NPCManager.getInstance().getAllWorkers())) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                XPManager.getInstance().awardXP(worker.getUuid(), xp, "Tagesauftrag");
            }
        }

        broadcast(server, "§a§l✔ Tagesauftrag geschafft: §r§f" + title() + " §7→ §a" + rewardText());
        sound(server, SoundEvents.ENTITY_PLAYER_LEVELUP);
        EventTicker.add("quest", "✅", "Tagesauftrag geschafft: " + title());
        LOGGER.info("Tagesauftrag geschafft: {}", title());
    }

    private void announceFailure(MinecraftServer server) {
        broadcast(server, "§c✘ Tagesauftrag gescheitert: §7" + title());
        EventTicker.add("quest", "❌", "Tagesauftrag gescheitert: " + title());
    }

    // ===== Anzeige =====

    private String title() {
        return switch (state.type) {
            case WALL_SIDE -> "Mauer " + SIDES[state.side] + " auf 100 %";
            case NO_NPC_DEATH -> "Kein NPC-Tod bis zum Morgen";
            case CORE_UNTOUCHED -> "Dorfkern bleibt bis zum Morgen unbeschädigt";
            case KILLS -> "Besiegt " + state.target + " Monster";
            case STOCK -> "Lagert " + state.target + " " + ResourceType.fromString(state.resource).getDisplayName();
        };
    }

    private String rewardText() {
        BalanceConfig config = BalanceConfig.get();
        String path = "quests." + state.type.id();
        return "+" + config.getInt(path + ".reward_resources") + " je Rohstoff, +"
            + config.getInt(path + ".reward_xp") + " NPC-XP";
    }

    private String progressText() {
        if (state.status == QuestState.Status.DONE) return "geschafft";
        if (state.status == QuestState.Status.FAILED) return "gescheitert";
        return switch (state.type) {
            case WALL_SIDE -> state.progress + " %";
            case KILLS, STOCK -> state.progress + "/" + state.target;
            default -> "läuft";
        };
    }

    /** @return Abschnitt "quest" für overlay-state.json */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("enabled", state.enabled);
        boolean present = state.type != null;
        json.addProperty("title", present ? title() : null);
        json.addProperty("status", present ? state.status.name().toLowerCase(java.util.Locale.ROOT) : null);
        json.addProperty("progress", present ? progressText() : null);
        json.addProperty("reward", present ? rewardText() : null);
        return json;
    }

    /** @return Zeile für Sidebar und /chaos quest, null ohne Auftrag */
    public String describe() {
        return state.type == null ? null : title() + " (" + progressText() + ")";
    }

    // ===== Persistenz =====

    public void save() {
        try (Writer writer = DataFiles.atomicWriter(DataFiles.world(FILE))) {
            GSON.toJson(state, writer);
        } catch (IOException e) {
            LOGGER.error("{} konnte nicht gespeichert werden", FILE, e);
        }
    }

    private void load() {
        state = new QuestState();
        File file = DataFiles.world(FILE);
        if (!file.exists()) return;
        try (Reader reader = DataFiles.reader(file)) {
            QuestState loaded = GSON.fromJson(reader, QuestState.class);
            // Unbekannter Typ/Status (ältere oder kaputte Datei) → kein Auftrag
            if (loaded != null) {
                if (loaded.type == null || loaded.status == null) loaded.clear();
                state = loaded;
            }
        } catch (Exception e) {
            LOGGER.error("{} konnte nicht gelesen werden", FILE, e);
        }
    }

    private static void broadcast(MinecraftServer server, String message) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal(message), false);
        }
    }

    private static void sound(MinecraftServer server, SoundEvent sound) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.playSound(sound, SoundCategory.PLAYERS, SoundMix.v(1.0f), 1.0f);
        }
    }
}
