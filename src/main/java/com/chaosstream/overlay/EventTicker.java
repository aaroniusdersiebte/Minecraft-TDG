package com.chaosstream.overlay;

import com.chaosstream.ChaosSettingsManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Event-Ticker (MO2): die letzten Ereignisse für das Stream-Overlay
 * („xy hat TNT gespawnt“, „NPC z ist gefallen“).
 * Landet in overlay-state.json; optional zusätzlich als Actionbar
 * (event_ticker_actionbar in chaos-settings.json, Standard aus).
 * Thread-safe: add() wird auch aus dem FileWatcher-Thread aufgerufen.
 */
public final class EventTicker {
    /** Wie viele Ereignisse das Overlay bekommt. */
    public static final int MAX_EVENTS = 5;
    /** Anzeigedauer pro Ereignis in der Actionbar. */
    private static final int ACTIONBAR_TICKS = 60;
    /** Mehr wartende Actionbar-Meldungen verfallen (sonst läuft der Ticker minutenlang nach). */
    private static final int MAX_ACTIONBAR_BACKLOG = 3;

    public record Entry(long timestamp, String type, String icon, String text) {}

    private static final Deque<Entry> EVENTS = new ArrayDeque<>();
    private static final ConcurrentLinkedQueue<Entry> ACTIONBAR = new ConcurrentLinkedQueue<>();
    private static int actionbarCooldown = 0;

    private EventTicker() {}

    /**
     * Neues Ereignis in den Ticker schieben.
     * @param type Kategorie für Overlay-Farbe: viewer, death, levelup, wave, boss, revive, chaos, expedition, night, gameover
     * @param icon kurzes Symbol (Emoji)
     * @param text fertiger Text ohne §-Codes
     */
    public static void add(String type, String icon, String text) {
        if (text == null || text.isBlank()) return;
        Entry entry = new Entry(System.currentTimeMillis(), type, icon, stripFormatting(text));
        synchronized (EVENTS) {
            EVENTS.addFirst(entry);
            while (EVENTS.size() > MAX_EVENTS) EVENTS.removeLast();
        }
        if (ChaosSettingsManager.getInstance().isEventTickerActionbar()) {
            ACTIONBAR.add(entry);
            while (ACTIONBAR.size() > MAX_ACTIONBAR_BACKLOG) ACTIONBAR.poll();
        }
    }

    /** @return Ereignisse, neuestes zuerst, als JSON-Array */
    public static JsonArray toJson() {
        JsonArray array = new JsonArray();
        synchronized (EVENTS) {
            Iterator<Entry> it = EVENTS.iterator();
            while (it.hasNext()) {
                Entry e = it.next();
                JsonObject obj = new JsonObject();
                obj.addProperty("timestamp", e.timestamp());
                obj.addProperty("type", e.type());
                obj.addProperty("icon", e.icon());
                obj.addProperty("text", e.text());
                array.add(obj);
            }
        }
        return array;
    }

    /** Actionbar-Ausgabe, jeden Server-Tick aufrufen. */
    public static void tick(MinecraftServer server) {
        if (actionbarCooldown > 0) {
            actionbarCooldown--;
            return;
        }
        Entry entry = ACTIONBAR.poll();
        if (entry == null) return;
        if (!ChaosSettingsManager.getInstance().isEventTickerActionbar()) {
            ACTIONBAR.clear();
            return;
        }
        Text text = Text.literal("§e" + entry.icon() + " §f" + entry.text());
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(text, true);
        }
        actionbarCooldown = ACTIONBAR_TICKS;
    }

    /** Für Tests / Neustart. */
    public static void clear() {
        synchronized (EVENTS) {
            EVENTS.clear();
        }
        ACTIONBAR.clear();
    }

    static String stripFormatting(String text) {
        return text.replaceAll("§.", "").trim();
    }

    // ===== Abbildung der Visualizer-/Streamerbot-Commands =====

    /**
     * Ticker-Text für eingehende Command-Dateien (FileWatcher-Thread).
     * Commands mit eigener Erfolgsmeldung (spawn_worker, viewer_*) werden dort gemeldet.
     */
    public static void onCommand(String command, String who, int amount) {
        String name = (who == null || who.isBlank()) ? "Der Chat" : who;
        switch (command) {
            case "spawn_creeper" -> add("viewer", "💥", name + " hat einen Creeper geschickt");
            case "spawn_lootbox" -> add("viewer", "🎁", name + " hat eine Lootbox gespendet");
            case "spawn_tnt" -> add("viewer", "💣", name + " hat TNT gespawnt");
            case "random_teleport" -> add("viewer", "🌀", name + " hat den Streamer teleportiert");
            case "change_weather" -> add("viewer", "⛈", name + " hat das Wetter geändert");
            case "spawn_lightning" -> add("viewer", "⚡", name + " hat einen Blitz geschickt");
            case "spawn_helper" -> add("viewer", "🛡", name + " hat einen Helfer geschickt");
            case "give_buff" -> add("viewer", "✨", name + " hat einen Buff verteilt");
            case "spawn_food" -> add("viewer", "🍖", name + " hat Essen geschickt");
            case "heal_player" -> add("viewer", "❤", name + " hat den Streamer geheilt");
            case "create_villager" -> add("viewer", "🏠", name + " ist als Dorfbewohner eingezogen");
            case "add_chaos" -> {
                if (amount > 0) add("chaos", "⚡", "+" + amount + " Chaos von " + name);
            }
            default -> { }
        }
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        synchronized (EVENTS) {
            EVENTS.clear();
        }
        ACTIONBAR.clear();
        actionbarCooldown = 0;
    }
}
