package com.chaosstream.cards;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.GameContext;
import com.chaosstream.VillageManager;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.network.CardStatePacket;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.season.SeasonManager;
import com.chaosstream.util.DataFiles;
import com.chaosstream.util.SoundMix;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.Random;

/**
 * MG9: Upgrade-Karten zwischen den Nächten. Bei Tagesanbruch stehen 3 Karten zur Wahl, der Chat stimmt
 * ab ({@code !karte 1/2/3}), Sieger-Karten stapeln sich bis Game Over bzw. Saisonwechsel.
 * Stand: {@code <welt>/chaosstream/upgrade-cards.json}, für den Visualizer {@code card-vote.json}.
 * Nur vom Server-Thread aufrufen.
 */
public final class UpgradeCardManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE = "upgrade-cards.json";
    private static final String EXCHANGE_FILE = "card-vote.json";
    private static final long SUNSET_TICK = 12000;
    private static final long DAWN_TICK = 23000;
    /** So lange zeigen HUD und Overlay das Ergebnis. */
    private static final long RESULT_SHOW_MS = 15_000;

    private final Random random = new Random();
    private CardState state = new CardState();
    private long lastTickMs = System.currentTimeMillis();
    private long resultUntilMs;
    private boolean hudVisible;
    private String lastExport = "";

    private UpgradeCardManager() {
        load();
        CardEffects.apply(state.stacks, BalanceConfig.get());
    }

    public static UpgradeCardManager getInstance() {
        return GameContext.get(UpgradeCardManager.class, UpgradeCardManager::new);
    }

    // ===== Ablauf =====

    /** Tagesanbruch (DayNightManager, nach der Saison-Auswertung). */
    public void onDawn(MinecraftServer server) {
        if (state.open) resolve(server);
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm == null || !vm.hasVillageCore() || vm.isGameOver()) return;
        SeasonManager season = SeasonManager.getInstance();
        if (season.isEnabled() && !season.getState().isRunning()) return; // Saison vorbei → Reset folgt

        int heal = CardEffects.flat(CardEffect.CORE_DAWN_HEAL);
        if (heal > 0) vm.repairCore(heal, null);
        startRound(server);
    }

    /** @return false, wenn keine Karte mehr stapelbar ist */
    public boolean startRound(MinecraftServer server) {
        BalanceConfig config = BalanceConfig.get();
        long durationMs = config.getInt("cards.vote_seconds") * 1000L;
        if (!state.startRound(System.currentTimeMillis(), durationMs, config.getInt("cards.max_stacks"), random)) {
            return false;
        }
        lastTickMs = System.currentTimeMillis();
        save();

        broadcast(server, "§6§l═══ UPGRADE-KARTEN ═══ §r§7Chat: §e!karte 1/2/3");
        for (int i = 0; i < state.offer.size(); i++) {
            UpgradeCard card = UpgradeCard.byId(state.offer.get(i));
            broadcast(server, "§e" + (i + 1) + ". §l" + card.title() + " §r§a" + card.bonusText(config)
                + " §7| §c" + card.malusText(config));
        }
        title(server, "§6§lUpgrade-Karten", "§fStimmt ab: §e!karte 1, 2 oder 3");
        EventTicker.add("cards", "🃏", "Upgrade-Karten: stimmt mit !karte 1/2/3 ab");
        publish(server);
        return true;
    }

    /** Beendet die Abstimmung sofort. @return Sieger oder null */
    public UpgradeCard resolve(MinecraftServer server) {
        int coreBonusBefore = CardEffects.flat(CardEffect.CORE_MAX_HP);
        UpgradeCard winner = state.resolve(random);
        if (winner == null) return null;

        BalanceConfig config = BalanceConfig.get();
        CardEffects.apply(state.stacks, config);
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm != null) vm.onCardCoreBonus(CardEffects.flat(CardEffect.CORE_MAX_HP) - coreBonusBefore);
        resultUntilMs = System.currentTimeMillis() + RESULT_SHOW_MS;
        save();

        String stack = state.stacks.get(winner.id()) > 1 ? " §7(x" + state.stacks.get(winner.id()) + ")" : "";
        broadcast(server, "§6§l🃏 Gewählt: " + winner.title() + stack + " §r§a" + winner.bonusText(config)
            + " §7| §c" + winner.malusText(config));
        title(server, "§6§l" + winner.title(), "§a" + winner.bonusText(config) + " §7| §c" + winner.malusText(config));
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.playSound(SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, SoundMix.v(1.0f), 1.0f);
        }
        EventTicker.add("cards", "🃏", "Karte gewählt: " + winner.title());
        publish(server);
        return winner;
    }

    /** @return true, wenn die Stimme gezählt wurde */
    public boolean vote(String voter, int choice) {
        return state.vote(voter, choice);
    }

    public boolean isOpen() {
        return state.open;
    }

    public long getRoundId() {
        return state.roundId;
    }

    /** Game Over, neues Dorf oder neue Saison: alle Karten verfallen. Mehrfach aufrufbar. */
    public void reset(MinecraftServer server) {
        state.clear();
        resultUntilMs = 0;
        CardEffects.reset();
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm != null) vm.onCardCoreBonus(0);
        save();
        if (server != null) publish(server);
    }

    /** Alle 20 Ticks aufrufen: Countdown (steht in der Pause), Abstimmungsende, Anzeigen. */
    public void tick(MinecraftServer server) {
        long now = System.currentTimeMillis();
        long elapsed = now - lastTickMs;
        lastTickMs = now;

        if (state.open) {
            if (!ChaosSettingsManager.getInstance().isPaused()) state.remainingMs -= elapsed;
            long timeOfDay = server.getOverworld().getTimeOfDay() % 24000;
            // Spätestens zum Sonnenuntergang muss die Karte für die Nacht feststehen
            if (state.remainingMs <= 0 || (timeOfDay >= SUNSET_TICK && timeOfDay < DAWN_TICK)) {
                resolve(server);
                return;
            }
        }
        publish(server);
    }

    // ===== Anzeige =====

    /** @return Abschnitt "cards" für overlay-state.json, card-vote.json und HUD (ohne Zeitstempel) */
    public JsonObject toJson() {
        BalanceConfig config = BalanceConfig.get();
        boolean showResult = !state.open && state.lastWinner != null && System.currentTimeMillis() < resultUntilMs;
        JsonObject json = new JsonObject();
        json.addProperty("round_id", state.roundId);
        json.addProperty("open", state.open);
        json.addProperty("paused", ChaosSettingsManager.getInstance().isPaused());
        json.addProperty("remaining_seconds", state.open ? Math.max(0, (state.remainingMs + 999) / 1000) : 0);
        json.addProperty("show_result", showResult);

        JsonArray options = new JsonArray();
        if (state.open || showResult) {
            int[] tally = state.tally();
            for (int i = 0; i < state.offer.size(); i++) {
                UpgradeCard card = UpgradeCard.byId(state.offer.get(i));
                if (card == null) continue;
                JsonObject option = new JsonObject();
                option.addProperty("choice", i + 1);
                option.addProperty("title", card.title());
                option.addProperty("bonus", card.bonusText(config));
                option.addProperty("malus", card.malusText(config));
                option.addProperty("votes", tally[i]);
                option.addProperty("winner", showResult && card.id().equals(state.lastWinner));
                options.add(option);
            }
        }
        json.add("options", options);

        UpgradeCard winner = state.lastWinner != null ? UpgradeCard.byId(state.lastWinner) : null;
        json.addProperty("winner", winner != null ? winner.title() : null);

        JsonArray active = new JsonArray();
        state.stacks.forEach((id, count) -> {
            UpgradeCard card = UpgradeCard.byId(id);
            if (card == null) return;
            JsonObject entry = new JsonObject();
            entry.addProperty("title", card.title());
            entry.addProperty("count", count);
            active.add(entry);
        });
        json.add("active", active);
        return json;
    }

    /** card-vote.json und HUD aktualisieren. */
    private void publish(MinecraftServer server) {
        JsonObject json = toJson();
        String text = GSON.toJson(json);
        if (!text.equals(lastExport)) {
            lastExport = text;
            try (Writer writer = DataFiles.atomicWriter(DataFiles.exchange(EXCHANGE_FILE))) {
                writer.write(text);
            } catch (IOException e) {
                LOGGER.error("{} konnte nicht geschrieben werden: {}", EXCHANGE_FILE, e.getMessage());
            }
        }

        boolean visible = state.open || json.get("show_result").getAsBoolean();
        if (!visible && !hudVisible) return;
        hudVisible = visible; // nach dem Ende geht genau ein leeres Paket raus
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PacketByteBuf buf = PacketByteBufs.create();
            new CardStatePacket(text).write(buf);
            ServerPlayNetworking.send(player, CardStatePacket.ID, buf);
        }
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
        state = new CardState();
        File file = DataFiles.world(FILE);
        if (!file.exists()) return;
        try (Reader reader = DataFiles.reader(file)) {
            CardState loaded = GSON.fromJson(reader, CardState.class);
            if (loaded != null) state = loaded;
        } catch (Exception e) {
            LOGGER.error("{} konnte nicht gelesen werden", FILE, e);
        }
    }

    private static void broadcast(MinecraftServer server, String message) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal(message), false);
        }
    }

    private static void title(MinecraftServer server, String title, String subtitle) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(subtitle)));
            player.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(title)));
        }
    }
}
