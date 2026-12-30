package com.chaosstream;

import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.util.SlowMotionEffect;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * MG4: Game-Over als Show + weicher Neustart ("Neues Dorf").
 *
 * Ablauf (ca. 15 Sekunden, tickbasiert über {@link #tick(MinecraftServer)} aus WaveManager.onServerTick):
 * Zeitlupe + Titel + Explosionen → Titel mit Tagen/Chaos → Statistik im Chat →
 * Top-5-NPC-Rangliste → anklickbarer Knopf "[Neues Dorf]" (/chaos newvillage).
 *
 * Neustart ({@link #startNewVillage(MinecraftServer)}): Core-HP voll, Tage 0, Chaos 0,
 * Wellen zurückgesetzt. NPCs/Türme/Upgrades bleiben, Strafe: -50% aller Dorf-Ressourcen.
 *
 * Nur vom Server-Thread aufrufen.
 */
public class GameOverManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChaosMod.MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Random RANDOM = new Random();

    /** Anteil der Dorf-Ressourcen, der beim Neustart verloren geht */
    public static final double RESTART_RESOURCE_PENALTY = 0.5;

    // OBS-Export (atomar via Temp-Datei + Move)
    private static final Path EXPORT_FILE = Path.of("game-over.json");
    private static final Path EXPORT_TMP = Path.of("game-over.json.tmp");

    // Show-Zeitplan in Ticks (20 Ticks = 1 Sekunde)
    private static final int SHOW_DURATION_TICKS = 300;      // 15 Sekunden
    private static final int SLOWMO_UNTIL_TICK = 200;         // Zeitlupe für die ersten 10 s
    private static final int SLOWMO_INTERVAL = 40;            // SlowMotionEffect dauert 2 s → nachtriggern
    private static final int EXPLOSION_UNTIL_TICK = 80;       // Explosionskette in den ersten 4 s
    private static final int TITLE_STATS_TICK = 100;          // 2. Titel: Tage/Chaos
    private static final int CHAT_STATS_TICK = 180;           // Statistik im Chat
    private static final int CHAT_RANKING_TICK = 240;         // Top-5-Rangliste im Chat
    private static final int TOP_NPC_COUNT = 5;


    // Show-Zustand
    private boolean showActive = false;
    private int showTick = 0;
    private BlockPos corePos = null;
    private GameOverSnapshot snapshot = null;

    // Höchstes Chaos seit Rundenstart (nur Laufzeit, nicht persistiert)
    private int peakChaos = 0;

    private GameOverManager() {
    }

    public static GameOverManager getInstance() {
        return GameContext.get(GameOverManager.class, GameOverManager::new);
    }

    /**
     * @return true solange die Game-Over-Show läuft
     */
    public boolean isShowActive() {
        return showActive;
    }

    /**
     * Startet die Game-Over-Show (aufgerufen von WaveManager.handleGameOver).
     *
     * @param world   Overworld
     * @param corePos Position des zerstörten Dorfkerns
     */
    public void startShow(ServerWorld world, BlockPos corePos) {
        if (showActive) return;

        this.corePos = corePos;
        this.snapshot = createSnapshot();
        this.showActive = true;
        this.showTick = 0;

        // MO2/MO3: Ticker-Eintrag, keine Nacht-Bilanz nach Game-Over (eigene Show)
        com.chaosstream.bet.NightBets.getInstance().resolve(com.chaosstream.bet.NightBets.FELL,
            com.chaosstream.overlay.NightSummary.currentMvps()); // MZ11, vor abort()
        com.chaosstream.overlay.NightSummary.abort(); // MO8: verlorene Nacht, vor onDefeat
        com.chaosstream.overlay.EventTicker.add("gameover", "💀", "GAME OVER - der Dorfkern ist gefallen");

        com.chaosstream.season.SeasonManager.getInstance().onDefeat(world.getServer()); // MG8
        com.chaosstream.cards.UpgradeCardManager.getInstance().reset(world.getServer()); // MG9
        com.chaosstream.quest.DailyQuestManager.getInstance().reset(); // MG12
        exportJson(true);
        com.chaosstream.recap.RecapManager.getInstance().export(); // MO8
        LOGGER.info("Game-Over-Show gestartet (Tage: {}, Chaos: {}, Peak: {})",
            snapshot.daysSurvived, snapshot.chaosLevel, snapshot.peakChaos);
    }

    /**
     * Tick der Show + Peak-Chaos-Tracking. Wird jeden Server-Tick aus WaveManager.onServerTick aufgerufen
     * (vor Pause-/Waves-Checks, damit die Show immer zu Ende läuft).
     *
     * @param server Minecraft-Server
     */
    public void tick(MinecraftServer server) {
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        if (chaosManager != null) {
            peakChaos = Math.max(peakChaos, chaosManager.getChaosLevel());
        }

        if (!showActive) return;

        ServerWorld world = server.getOverworld();
        if (world == null) {
            showActive = false;
            return;
        }

        try {
            runShowStep(server, world, showTick);
        } catch (Exception e) {
            // Graceful Degradation: Show abbrechen, aber Knopf trotzdem anbieten
            LOGGER.error("Fehler in der Game-Over-Show - breche ab", e);
            sendRestartButton(server);
            showActive = false;
            return;
        }

        showTick++;
        if (showTick > SHOW_DURATION_TICKS) {
            showActive = false;
        }
    }

    private void runShowStep(MinecraftServer server, ServerWorld world, int t) {
        // Zeitlupe (SlowMotionEffect hält 2 s → regelmäßig nachtriggern)
        if (t < SLOWMO_UNTIL_TICK && t % SLOWMO_INTERVAL == 0) {
            SlowMotionEffect.trigger(server);
        }

        if (t == 0) {
            sendTitle(server, 10, 80, 20,
                Text.literal("DORF ZERSTÖRT").formatted(Formatting.DARK_RED, Formatting.BOLD),
                Text.literal("Die Monster haben gesiegt...").formatted(Formatting.GRAY));
            broadcast(server, Text.literal("§4§l☠ Der Dorfkern ist gefallen! ☠"));
        }

        // Explosionskette rund um den Kern
        if (corePos != null && t < EXPLOSION_UNTIL_TICK && t % 10 == 0) {
            double x = corePos.getX() + 0.5 + (RANDOM.nextDouble() - 0.5) * 8;
            double z = corePos.getZ() + 0.5 + (RANDOM.nextDouble() - 0.5) * 8;
            double y = corePos.getY() + 1.0 + RANDOM.nextDouble() * 2;
            world.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0, 0, 0, 0);
            world.playSound(null, x, y, z, SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS,
                com.chaosstream.util.SoundMix.v(1.5f), 0.6f + RANDOM.nextFloat() * 0.3f, 0L);
        }

        // Ambient-Partikel (Rauch + Seelen) während der ganzen Show
        if (corePos != null && t % 5 == 0) {
            double cx = corePos.getX() + 0.5;
            double cy = corePos.getY() + 1.0;
            double cz = corePos.getZ() + 0.5;
            world.spawnParticles(ParticleTypes.LARGE_SMOKE, cx, cy, cz, 15, 1.5, 1.0, 1.5, 0.05);
            world.spawnParticles(ParticleTypes.SOUL, cx, cy, cz, 6, 2.0, 1.0, 2.0, 0.05);
            world.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 8, 1.0, 0.5, 1.0, 0.03);
        }

        if (t == TITLE_STATS_TICK) {
            sendTitle(server, 10, 60, 20,
                Text.literal(snapshot.daysSurvived + " Tage überlebt").formatted(Formatting.GOLD, Formatting.BOLD),
                Text.literal("Höchstes Chaos: " + snapshot.peakChaos).formatted(Formatting.RED));
            playSoundAll(server, SoundEvents.BLOCK_BELL_USE, 1.0f, 0.5f);
        }

        if (t == CHAT_STATS_TICK) {
            sendStatistics(server);
            playSoundAll(server, SoundEvents.UI_TOAST_IN, 1.0f, 0.8f);
        }

        if (t == CHAT_RANKING_TICK) {
            sendRanking(server);
            playSoundAll(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 0.7f);
        }

        if (t == SHOW_DURATION_TICKS) {
            sendRestartButton(server);
        }
    }

    // ===== Chat-Ausgaben =====

    private void sendStatistics(MinecraftServer server) {
        broadcast(server, Text.literal(""));
        broadcast(server, Text.literal("§4§l═══════ GAME OVER - STATISTIK ═══════"));
        broadcast(server, Text.literal("§7Tage überlebt: §e" + snapshot.daysSurvived));
        broadcast(server, Text.literal("§7Chaos aktuell / Höchstwert: §c" + snapshot.chaosLevel
            + " §7/ §4" + snapshot.peakChaos));
        broadcast(server, Text.literal("§7Gesamt-Chaos (Stream): §c" + snapshot.totalChaos));
        broadcast(server, Text.literal("§7Wellen geschafft: §e" + snapshot.wavesCompleted));
        broadcast(server, Text.literal("§7Monster-Kills (NPCs): §a" + snapshot.totalKills));
        broadcast(server, Text.literal("§7NPCs gefallen: §c" + snapshot.npcsFallen
            + " §7(von " + snapshot.npcsSpawned + " gespawnt)"));
        broadcast(server, Text.literal("§7NPCs im Dorf: §b" + snapshot.npcCount));
    }

    private void sendRanking(MinecraftServer server) {
        broadcast(server, Text.literal(""));
        broadcast(server, Text.literal("§6§l══════ TOP " + TOP_NPC_COUNT + " VERTEIDIGER ══════"));
        if (snapshot.topNpcs.isEmpty()) {
            broadcast(server, Text.literal("§7Keine NPCs vorhanden."));
            return;
        }
        String[] medals = {"§6§l#1", "§f§l#2", "§c§l#3", "§7#4", "§7#5"};
        for (int i = 0; i < snapshot.topNpcs.size(); i++) {
            NpcEntry e = snapshot.topNpcs.get(i);
            String medal = i < medals.length ? medals[i] : "§7#" + (i + 1);
            broadcast(server, Text.literal(medal + " §e" + e.viewerName + " §7(" + e.npcClass + ") §f- Lvl "
                + e.level + " §8| §a" + e.kills + " Kills §8| §c" + e.damage + " Schaden"));
        }
    }

    private void sendRestartButton(MinecraftServer server) {
        MutableText button = Text.literal("[Neues Dorf]").styled(style -> style
            .withColor(Formatting.GREEN)
            .withBold(true)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/chaos newvillage"))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Text.literal(com.chaosstream.season.SeasonManager.getInstance().isEnabled()
                    ? "Startet eine neue Saison (Fortschritt zurück)"
                    : "Startet ein neues Dorf (-" + Math.round(RESTART_RESOURCE_PENALTY * 100) + "% Ressourcen)"))));

        broadcast(server, Text.literal(""));
        broadcast(server, Text.literal("§7Bereit für die nächste Runde? ").append(button));
        broadcast(server, Text.literal("§8(oder /chaos newvillage)"));
    }

    // ===== Neustart =====

    /** MG8: Höchst-Chaos für die neue Saison zurücksetzen. */
    public void resetPeakChaos() {
        peakChaos = 0;
    }

    /**
     * Weicher Neustart nach Game-Over: Core-HP voll, Tage 0, Chaos 0, Wellen frei.
     * NPCs, Türme, Wachtürme und Base-Upgrades bleiben erhalten; Ressourcen werden um
     * {@link #RESTART_RESOURCE_PENALTY} reduziert.
     *
     * @param server Minecraft-Server
     * @return Fehlermeldung oder null bei Erfolg
     */
    public String startNewVillage(MinecraftServer server) {
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (villageManager == null || !villageManager.hasVillageCore()) {
            return "Kein Dorfkern gesetzt! Nutze /chaos setvillage.";
        }
        if (!villageManager.isGameOver()) {
            return "Das Dorf steht noch - kein Game-Over aktiv.";
        }

        // Laufende Show abbrechen
        showActive = false;

        // MG11: Fallen gehören zum alten Dorf
        com.chaosstream.trap.TrapManager.getInstance().clear(server);

        // Dorfkern + Tage
        villageManager.startNewVillage();

        // Chaos zurücksetzen
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        if (chaosManager != null) {
            chaosManager.reset();
        }
        peakChaos = 0;

        // Wellenzustand freigeben (INACTIVE, Bossbars weg, Mobs/Boss weg)
        WaveManager waveManager = ChaosMod.getWaveManager();
        if (waveManager != null) {
            waveManager.resetForNewVillage(server);
        }

        // MG8: im Saison-Modus ersetzt der Saison-Reset Strafe und Comeback
        if (com.chaosstream.season.SeasonManager.getInstance().isEnabled()) {
            com.chaosstream.season.SeasonManager.getInstance().beginNewSeason(server);
            exportJson(false);
            return null;
        }

        // Ressourcen-Strafe
        int lost = applyResourcePenalty();

        // Ansage
        sendTitle(server, 10, 70, 20,
            Text.literal("Ein neues Dorf erhebt sich...").formatted(Formatting.GREEN, Formatting.BOLD),
            Text.literal("-" + Math.round(RESTART_RESOURCE_PENALTY * 100) + "% Ressourcen").formatted(Formatting.GRAY));
        broadcast(server, Text.literal(""));
        broadcast(server, Text.literal("§a§l═══ Ein neues Dorf erhebt sich... ═══"));
        broadcast(server, Text.literal("§7Der Kern ist wiederhergestellt. NPCs und Türme bleiben."));
        broadcast(server, Text.literal("§7Ressourcen-Verlust: §c-" + lost + " §7(-"
            + Math.round(RESTART_RESOURCE_PENALTY * 100) + "%)"));
        playSoundAll(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.2f);
        playSoundAll(server, SoundEvents.BLOCK_BEACON_ACTIVATE, 1.0f, 1.0f);

        ServerWorld world = server.getOverworld();
        BlockPos pos = villageManager.getVillageCorePos();
        if (world != null && pos != null) {
            world.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING,
                pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 120, 1.0, 1.5, 1.0, 0.4);
        }

        // MG3: Comeback (Bonus-Ressourcen + −1 Tier nächste Nacht) nach der Strafe
        try {
            ComebackManager.getInstance().triggerComeback(server);
        } catch (Exception e) {
            LOGGER.error("Comeback nach Neustart fehlgeschlagen", e);
        }

        exportJson(false);
        LOGGER.info("Neues Dorf gestartet (Ressourcen-Verlust: {})", lost);
        return null;
    }

    /**
     * Zieht {@link #RESTART_RESOURCE_PENALTY} aller Dorf-Ressourcen ab.
     *
     * @return Summe der verlorenen Ressourcen
     */
    private int applyResourcePenalty() {
        ResourceManager resourceManager = ResourceManager.getInstance();
        int totalLost = 0;
        for (Map.Entry<ResourceType, Integer> entry : resourceManager.getAllResources().entrySet()) {
            int amount = entry.getValue() == null ? 0 : entry.getValue();
            int loss = (int) Math.floor(amount * RESTART_RESOURCE_PENALTY);
            if (loss > 0 && resourceManager.consumeResource(entry.getKey(), loss)) {
                totalLost += loss;
            }
        }
        resourceManager.saveResources();
        return totalLost;
    }

    // ===== Snapshot + JSON =====

    private GameOverSnapshot createSnapshot() {
        GameOverSnapshot s = new GameOverSnapshot();
        VillageManager villageManager = ChaosMod.getVillageManager();
        ChaosManager chaosManager = ChaosMod.getChaosManager();
        StatsManager stats = StatsManager.getInstance();
        NPCManager npcManager = NPCManager.getInstance();

        s.daysSurvived = villageManager != null ? villageManager.getDaysSurvived() : 0;
        s.chaosLevel = chaosManager != null ? chaosManager.getChaosLevel() : 0;
        s.totalChaos = chaosManager != null ? chaosManager.getTotalChaos() : 0;
        s.peakChaos = Math.max(peakChaos, s.chaosLevel);
        s.wavesCompleted = stats.getTotalWavesCompleted();
        s.npcsFallen = stats.getTotalDefendersFallen();
        s.npcsSpawned = stats.getTotalDefendersSpawned();

        // Nur der aktuelle NPC je Zuschauer (ältere Einträge überspringen)
        List<WorkerNPC> workers = new ArrayList<>();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (npcManager.getWorkerByViewerName(worker.getViewerName()) == worker) {
                workers.add(worker);
                s.totalKills += worker.getKills();
            }
        }
        s.npcCount = workers.size();

        workers.sort(Comparator.comparingInt(WorkerNPC::getLevel)
            .thenComparingInt(WorkerNPC::getXP)
            .thenComparingInt(WorkerNPC::getKills)
            .reversed());
        for (int i = 0; i < Math.min(TOP_NPC_COUNT, workers.size()); i++) {
            WorkerNPC w = workers.get(i);
            NpcEntry e = new NpcEntry();
            e.viewerName = w.getViewerName();
            e.npcClass = w.getNpcClass() != null ? w.getNpcClass().getDisplayName() : "?";
            e.level = w.getLevel();
            e.xp = w.getXP();
            e.kills = w.getKills();
            e.damage = w.getDamageDealt();
            s.topNpcs.add(e);
        }
        return s;
    }

    /**
     * Schreibt game-over.json für OBS (atomar).
     *
     * @param active true = Game-Over-Show läuft/Dorf zerstört, false = neues Dorf gestartet
     */
    private void exportJson(boolean active) {
        JsonObject root = new JsonObject();
        root.addProperty("active", active);
        root.addProperty("timestamp", Instant.now().toString());

        if (snapshot != null) {
            JsonObject stats = new JsonObject();
            stats.addProperty("days_survived", snapshot.daysSurvived);
            stats.addProperty("chaos_level", snapshot.chaosLevel);
            stats.addProperty("peak_chaos", snapshot.peakChaos);
            stats.addProperty("total_chaos", snapshot.totalChaos);
            stats.addProperty("waves_completed", snapshot.wavesCompleted);
            stats.addProperty("monster_kills", snapshot.totalKills);
            stats.addProperty("npcs_fallen", snapshot.npcsFallen);
            stats.addProperty("npcs_spawned", snapshot.npcsSpawned);
            stats.addProperty("npc_count", snapshot.npcCount);
            root.add("stats", stats);

            JsonArray ranking = new JsonArray();
            int rank = 1;
            for (NpcEntry e : snapshot.topNpcs) {
                JsonObject o = new JsonObject();
                o.addProperty("rank", rank++);
                o.addProperty("viewer_name", e.viewerName);
                o.addProperty("class", e.npcClass);
                o.addProperty("level", e.level);
                o.addProperty("xp", e.xp);
                o.addProperty("kills", e.kills);
                o.addProperty("damage", e.damage);
                ranking.add(o);
            }
            root.add("top_npcs", ranking);
        }

        try {
            Files.writeString(EXPORT_TMP, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(EXPORT_TMP, EXPORT_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("game-over.json konnte nicht geschrieben werden: {}", e.getMessage());
        }
    }

    // ===== Hilfsmethoden =====

    private static void broadcast(MinecraftServer server, Text message) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(message, false);
        }
    }

    private static void sendTitle(MinecraftServer server, int fadeIn, int stay, int fadeOut, Text title, Text subtitle) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(fadeIn, stay, fadeOut));
            player.networkHandler.sendPacket(new SubtitleS2CPacket(subtitle));
            player.networkHandler.sendPacket(new TitleS2CPacket(title));
        }
    }

    private static void playSoundAll(MinecraftServer server, SoundEvent sound, float volume, float pitch) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.playSound(sound, SoundCategory.MASTER, com.chaosstream.util.SoundMix.v(volume), pitch);
        }
    }

    /** Momentaufnahme der Runde zum Zeitpunkt des Game-Overs */
    private static class GameOverSnapshot {
        int daysSurvived;
        int chaosLevel;
        int peakChaos;
        int totalChaos;
        int wavesCompleted;
        int totalKills;
        int npcsFallen;
        int npcsSpawned;
        int npcCount;
        final List<NpcEntry> topNpcs = new ArrayList<>();
    }

    /** Eintrag der Top-NPC-Rangliste */
    private static class NpcEntry {
        String viewerName;
        String npcClass;
        int level;
        int xp;
        int kills;
        int damage;
    }
}
