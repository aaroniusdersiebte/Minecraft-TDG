package com.chaosstream.season;

import com.chaosstream.GameContext;
import com.chaosstream.ChaosManager;
import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.WaveManager;
import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.stats.NPCStat;
import com.chaosstream.npc.stats.XPManager;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.util.CameraMoment;
import com.chaosstream.util.DataFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * MG8: Saisons aus N Nächten mit Finale, Sieg/Niederlage und Meta-Fortschritt.
 * Zahlen stehen unter "season" in {@code chaos-balance.json}. Nur vom Server-Thread aufrufen.
 */
public final class SeasonManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE = "season.json";
    private static final int TOP_DEFENDERS = 5;
    private static final long RESTART_TICK = 11000; // vor Chaos-Check und Boss-Ankündigung
    private static final long DAWN_TICK = 23000;


    private SeasonState state = new SeasonState();

    private SeasonManager() {
        load();
    }

    public static SeasonManager getInstance() {
        return GameContext.get(SeasonManager.class, SeasonManager::new);
    }

    /** Server-Start: Stand der geladenen Welt lesen und Core-HP-Bonus setzen. */
    public void onServerStart() {
        load();
        syncCoreBonus();
    }

    // ===== Abfragen =====

    public boolean isEnabled() {
        return state.enabled;
    }

    public SeasonState getState() {
        return state;
    }

    public int nightsPerSeason() {
        return BalanceConfig.get().getInt("season.nights");
    }

    /** @return true, wenn die aktuelle/kommende Nacht das Finale ist */
    public boolean isFinaleNight() {
        VillageManager vm = ChaosMod.getVillageManager();
        return state.enabled && vm != null && vm.hasVillageCore() && !vm.isGameOver()
            && state.isFinaleNight(nightsPerSeason());
    }

    /** @return Chaos-Aufschlag der Schwierigkeitsstufe auf die Wellen */
    public int chaosBonus() {
        return state.enabled ? state.difficulty * BalanceConfig.get().getInt("season.chaos_per_difficulty") : 0;
    }

    public int winsOf(String viewerName) {
        return state.winsOf(viewerName);
    }

    /** @return Höhe eines Start-Bonus oder 0, wenn Saison aus oder noch nicht freigeschaltet */
    public int unlockedAmount(String unlock) {
        if (!state.enabled) return 0;
        return unlockedAmount(BalanceConfig.get(), unlock, state.played, state.wins);
    }

    static int unlockedAmount(BalanceConfig config, String unlock, int played, int wins) {
        String path = "season.unlocks." + unlock;
        boolean unlocked = played >= config.getInt(path + ".seasons") && wins >= config.getInt(path + ".wins");
        return unlocked ? config.getInt(path + ".amount") : 0;
    }

    private int startResources() {
        return unlockedAmount("start_resources") + unlockedAmount("start_resources_2");
    }

    private int coreHpBonus() {
        return unlockedAmount("core_hp") + unlockedAmount("core_hp_2");
    }

    private int startLevelBonus() {
        return unlockedAmount("start_level");
    }

    /** Start-Bonus für einen neuen bzw. zurückgesetzten NPC (Level + passende Stats). */
    public void applyStartBonus(WorkerNPC worker) {
        int bonus = startLevelBonus();
        if (bonus <= 0) return;
        worker.setLevel(1 + bonus);
        worker.getStats().addStat(NPCStat.STRENGTH, bonus);
        worker.getStats().addStat(NPCStat.VITALITY, bonus * 2);
    }

    // ===== Ablauf =====

    public void tick(MinecraftServer server) {
        if (!state.enabled || !SeasonState.WON.equals(state.result)) return;
        long timeOfDay = server.getOverworld().getTimeOfDay() % 24000;
        // Nach einem Sieg startet die nächste Saison spätestens kurz vor Sonnenuntergang
        if (timeOfDay >= RESTART_TICK && timeOfDay < DAWN_TICK) {
            startAfterVictory(server);
        }
    }

    /** Tagesanbruch (DayNightManager). */
    public void onDawn(MinecraftServer server) {
        VillageManager vm = ChaosMod.getVillageManager();
        if (!state.enabled || vm == null || !vm.hasVillageCore() || vm.isGameOver() || !state.isRunning()) return;

        int nights = nightsPerSeason();
        if (state.isFinaleNight(nights) && !state.finaleBossStarted) {
            broadcast(server, Text.literal("§c§lDas Finale zählt nicht: §r§cDie Boss-Welle kam nie. "
                + "Heute Nacht noch einmal!"));
        } else if (state.completeNight(nights)) {
            finish(server, true);
        } else {
            broadcast(server, Text.literal("§6Saison " + state.number + ": §f" + state.nightsCompleted + "/"
                + nights + " Nächte überstanden"
                + (state.isFinaleNight(nights) ? " §4§l- Heute Nacht ist das FINALE!" : "")));
            save();
        }
    }

    /** Die Boss-Welle des Finales läuft an (WaveManager). */
    public void onBossWave() {
        if (isFinaleNight() && !state.finaleBossStarted) {
            state.finaleBossStarted = true;
            save();
        }
    }

    /** Dorfkern gefallen (GameOverManager). */
    public void onDefeat(MinecraftServer server) {
        if (!state.enabled || !state.isRunning()) return;
        finish(server, false);
    }

    private void finish(MinecraftServer server, boolean won) {
        List<WorkerNPC> workers = new ArrayList<>();
        NPCManager npcs = NPCManager.getInstance();
        for (WorkerNPC worker : npcs.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.DEAD
                    && worker.getState() != WorkerNPC.WorkerState.INACTIVE
                    && npcs.getWorkerByViewerName(worker.getViewerName()) == worker) {
                workers.add(worker);
            }
        }
        workers.sort(Comparator.comparingInt(WorkerNPC::getLevel)
            .thenComparingInt(WorkerNPC::getXP)
            .thenComparingInt(WorkerNPC::getKills)
            .reversed());

        List<String> defenders = workers.stream().limit(TOP_DEFENDERS)
            .map(w -> w.getViewerName() + " (Lv " + w.getLevel() + ", " + w.getKills() + " Kills)")
            .toList();
        List<String> participants = workers.stream().map(WorkerNPC::getViewerName).toList();

        state.finish(won, defenders, participants,
            BalanceConfig.get().getInt("season.max_difficulty"), System.currentTimeMillis());
        save();
        com.chaosstream.recap.RecapManager.getInstance()
            .addSeason(state.number, won, state.nightsCompleted, defenders); // MO8

        EventTicker.add("season", won ? "🏆" : "💀",
            "Saison " + state.number + (won ? " GEWONNEN!" : " verloren nach " + state.nightsCompleted + " Nächten"));
        LOGGER.info("Saison {} beendet: {} nach {} Nächten", state.number, state.result, state.nightsCompleted);

        // Die Niederlage zeigt die Game-Over-Show
        if (!won) return;

        CameraMoment.custom("§6§l🏆 SAISON " + state.number + " GEWONNEN!",
            "§fDas Dorf hat das Finale überstanden", SoundEvents.UI_TOAST_CHALLENGE_COMPLETE);
        broadcast(server, Text.literal("§6§l═══ SAISON " + state.number + " GEWONNEN ═══"));
        for (String line : defenders) broadcast(server, Text.literal("§e★ " + line));
        broadcast(server, Text.literal("§7Nächste Schwierigkeitsstufe: §c" + state.difficulty));

        MutableText button = Text.literal("[Neue Saison]").styled(style -> style
            .withColor(Formatting.GREEN)
            .withBold(true)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/chaos season next")));
        broadcast(server, button.append(Text.literal(" §8(startet sonst vor Sonnenuntergang)")));
    }

    /** Nach einem Sieg: Dorf, Chaos, Wellen und Fortschritt zurücksetzen. */
    public String startAfterVictory(MinecraftServer server) {
        if (!SeasonState.WON.equals(state.result)) {
            return SeasonState.LOST.equals(state.result)
                ? "Nach einer Niederlage: /chaos newvillage"
                : "Die Saison läuft noch.";
        }
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm != null) vm.startNewVillage();
        ChaosManager chaos = ChaosMod.getChaosManager();
        if (chaos != null) chaos.reset();
        com.chaosstream.GameOverManager.getInstance().resetPeakChaos();
        WaveManager waves = ChaosMod.getWaveManager();
        if (waves != null) waves.resetForNewVillage(server);
        beginNewSeason(server);
        return null;
    }

    /**
     * Neue Saison: Ressourcen, Base-Upgrades und NPC-Level/Stats auf Anfang, Start-Boni anwenden.
     * NPCs, Türme und Mauern bleiben. Dorf/Chaos/Wellen setzt der Aufrufer vorher zurück.
     */
    public void beginNewSeason(MinecraftServer server) {
        state.startNext();
        save();

        ResourceManager resources = ResourceManager.getInstance();
        resources.resetAllResources();
        int startResources = startResources();
        if (startResources > 0) {
            for (ResourceType type : ResourceType.values()) {
                if (type.isRawResource()) resources.addResource(type, startResources);
            }
            resources.saveResources();
        }

        com.chaosstream.cards.UpgradeCardManager.getInstance().reset(server); // MG9
        com.chaosstream.quest.DailyQuestManager.getInstance().reset(); // MG12
        BaseUpgradeManager.getInstance().resetProgress(server);
        XPManager.getInstance().clearPendingLevelUps();
        NPCManager.getInstance().resetProgression();

        syncCoreBonus();
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm != null) vm.resetHP();

        CameraMoment.custom("§a§lSaison " + state.number,
            "§f" + nightsPerSeason() + " Nächte - Stufe " + state.difficulty, SoundEvents.BLOCK_BEACON_ACTIVATE);
        broadcast(server, Text.literal("§a§lSaison " + state.number + " beginnt! §r§7" + nightsPerSeason()
            + " Nächte, Stufe " + state.difficulty));
        if (startResources > 0 || coreHpBonus() > 0 || startLevelBonus() > 0) {
            broadcast(server, Text.literal("§7Start-Boni: " + describeBonuses()));
        }
        EventTicker.add("season", "⚔", "Saison " + state.number + " beginnt (Stufe " + state.difficulty + ")");
    }

    public String describeBonuses() {
        List<String> parts = new ArrayList<>();
        if (startResources() > 0) parts.add("+" + startResources() + " je Rohstoff");
        if (coreHpBonus() > 0) parts.add("+" + coreHpBonus() + " Core-HP");
        if (startLevelBonus() > 0) parts.add("NPCs +" + startLevelBonus() + " Level");
        return parts.isEmpty() ? "noch keine" : String.join(", ", parts);
    }

    public void setEnabled(boolean enabled) {
        state.enabled = enabled;
        VillageManager vm = ChaosMod.getVillageManager();
        // Niederlage, danach im Endlosmodus neu aufgebaut: nicht in "verloren" hängen bleiben
        if (enabled && SeasonState.LOST.equals(state.result) && vm != null && !vm.isGameOver()) {
            state.startNext();
        }
        syncCoreBonus();
        save();
    }

    private void syncCoreBonus() {
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm != null) vm.setSeasonBonusHP(coreHpBonus());
    }

    /** @return Abschnitt "season" für overlay-state.json */
    public JsonObject toOverlayJson() {
        JsonObject json = new JsonObject();
        int nights = nightsPerSeason();
        json.addProperty("enabled", state.enabled);
        json.addProperty("number", state.number);
        json.addProperty("night", Math.min(nights, state.nightsCompleted + 1));
        json.addProperty("nights", nights);
        json.addProperty("finale", isFinaleNight());
        json.addProperty("difficulty", state.difficulty);
        json.addProperty("wins", state.wins);
        json.addProperty("played", state.played);
        json.addProperty("result", state.result);
        return json;
    }

    // ===== Persistenz =====

    public void save() {
        try (Writer writer = DataFiles.atomicWriter(DataFiles.world(FILE))) {
            GSON.toJson(state, writer);
        } catch (IOException e) {
            LOGGER.error("season.json konnte nicht gespeichert werden", e);
        }
    }

    private void load() {
        state = new SeasonState();
        File file = DataFiles.world(FILE);
        if (!file.exists()) return;
        try (Reader reader = DataFiles.reader(file)) {
            SeasonState loaded = GSON.fromJson(reader, SeasonState.class);
            if (loaded != null) state = loaded;
        } catch (Exception e) {
            LOGGER.error("season.json konnte nicht gelesen werden", e);
        }
    }

    private static void broadcast(MinecraftServer server, Text message) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(message, false);
        }
    }
}
