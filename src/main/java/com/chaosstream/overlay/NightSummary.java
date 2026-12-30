package com.chaosstream.overlay;

import com.chaosstream.ChaosManager;
import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.bet.NightBets;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.recap.RecapManager;
import com.chaosstream.util.CameraMoment;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Nacht-Zusammenfassung (MO3): bei Tagesanbruch Titel + Chat + Overlay-Karte mit
 * Monster-Kills, MVP-NPC, Wiederbelebungen, gefallenen NPCs und Chaos-Veränderung.
 * Nachtbeginn/Tagesanbruch kommen vom DayNightManager (Server-Thread).
 */
public final class NightSummary {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    /** So lange zeigt das Overlay die Karte (Overlay liest shown_until). */
    public static final long CARD_DURATION_MS = 20_000;

    private static final AtomicInteger KILLS = new AtomicInteger();
    private static final AtomicInteger NPC_DEATHS = new AtomicInteger();
    private static final AtomicInteger REVIVES = new AtomicInteger();

    private static volatile boolean recording = false;
    private static int chaosAtStart = 0;
    private static int coreHpAtStart = 0;
    private static final Map<UUID, Integer> killsAtStart = new HashMap<>();
    private static volatile JsonObject lastSummary = null;

    private NightSummary() {}

    // ===== Zähler (Aufruf aus NightLogSummary / RevivalManager) =====

    public static void onKill() {
        if (recording) KILLS.incrementAndGet();
    }

    public static void onNpcDeath() {
        if (recording) NPC_DEATHS.incrementAndGet();
    }

    public static void onRevive() {
        if (recording) REVIVES.incrementAndGet();
    }

    // ===== Lebenszyklus =====

    /** Nachtbeginn: Startwerte merken. */
    public static void startNight() {
        KILLS.set(0);
        NPC_DEATHS.set(0);
        REVIVES.set(0);
        killsAtStart.clear();
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            killsAtStart.put(worker.getUuid(), worker.getKills());
        }
        ChaosManager chaos = ChaosMod.getChaosManager();
        chaosAtStart = chaos != null ? chaos.getChaosLevel() : 0;
        VillageManager vm = ChaosMod.getVillageManager();
        coreHpAtStart = vm != null && vm.hasVillageCore() ? vm.getCoreHP() : 0;
        recording = true;
        RecapManager.getInstance().touch(); // MO8: Stream-Beginn
    }

    /** Nacht durch Game-Over beendet: keine Bilanz zeigen, aber als verloren in den Recap (MO8). */
    public static void abort() {
        if (!recording) return;
        recording = false;
        // Der Recap darf die Game-Over-Show nie abbrechen
        try {
            VillageManager vm = ChaosMod.getVillageManager();
            int night = vm != null ? vm.getDaysSurvived() + 1 : 0;
            RecapManager.getInstance().addNight(collect(night), false);
        } catch (Exception e) {
            LOGGER.error("Verlorene Nacht fehlt im Stream-Recap", e);
        }
    }

    /** Tagesanbruch: Zusammenfassung zeigen. */
    public static void finishNight(MinecraftServer server) {
        if (!recording) return;
        recording = false;

        VillageManager vm = ChaosMod.getVillageManager();
        NightBets.getInstance().resolve(vm != null && vm.hasVillageCore() ? NightBets.HELD : NightBets.VOID,
            topKillers()); // MZ11
        JsonObject json = collect(vm != null ? vm.getDaysSurvived() : 0);
        lastSummary = json;
        if (vm != null && vm.hasVillageCore()) {
            RecapManager.getInstance().addNight(json, true); // MO8: ohne Dorfkern zählt die Nacht nicht
        }

        int night = json.get("night").getAsInt();
        int kills = json.get("kills").getAsInt();
        int deaths = json.get("npc_deaths").getAsInt();
        int revives = json.get("revives").getAsInt();
        int chaosNow = json.get("chaos_end").getAsInt();
        int chaosDelta = json.get("chaos_delta").getAsInt();
        String mvpText = json.get("mvp_name").isJsonNull() ? "-"
            : json.get("mvp_name").getAsString() + " (" + json.get("mvp_kills").getAsInt() + ")";

        String chaosText = (chaosDelta >= 0 ? "+" : "") + chaosDelta;

        // Titel beim Streamer (über die Kamera-Moment-Warteschlange)
        CameraMoment.custom("§6☀ Nacht " + night + " überstanden!",
            "§f" + kills + " Kills §7· §eMVP " + mvpText + " §7· §dChaos " + chaosText,
            SoundEvents.UI_TOAST_CHALLENGE_COMPLETE);

        // Chat-Karte
        String[] lines = {
            "§6§l☀ NACHT " + night + " – BILANZ",
            "§7Monster besiegt: §f" + kills,
            "§7MVP: §e" + mvpText,
            "§7Gefallen: §c" + deaths + " §7· Wiederbelebt: §a" + revives,
            "§7Chaos: §f" + chaosAtStart + " → " + chaosNow + " §7(" + chaosText + ")"
        };
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            for (String line : lines) player.sendMessage(Text.literal(line), false);
        }

        EventTicker.add("night", "☀", "Nacht " + night + " überstanden: " + kills + " Kills, MVP " + mvpText);
        LOGGER.info("Nacht-Bilanz {}: {} Kills, MVP {}, {} gefallen, {} wiederbelebt, Chaos {}",
            night, kills, mvpText, deaths, revives, chaosText);
    }

    /** MZ11: MVPs der laufenden Nacht, leer ohne Aufzeichnung. Vor {@link #abort()} aufrufen. */
    public static List<String> currentMvps() {
        return recording ? topKillers() : List.of();
    }

    /** Alle NPCs mit den meisten Kills dieser Nacht (mindestens 1). */
    private static List<String> topKillers() {
        List<String> names = new ArrayList<>();
        int best = 1;
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            int nightKills = worker.getKills() - killsAtStart.getOrDefault(worker.getUuid(), 0);
            if (nightKills < best) continue;
            if (nightKills > best) names.clear();
            best = nightKills;
            names.add(worker.getViewerName());
        }
        return names;
    }

    /** Werte der laufenden Nacht als JSON (ohne Nebenwirkungen). */
    private static JsonObject collect(int night) {
        // MVP = meiste Kills in dieser Nacht
        WorkerNPC mvp = null;
        int mvpKills = 0;
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            // Nicht in der Liste = erst in dieser Nacht gespawnt (alle Kills zählen)
            int nightKills = worker.getKills() - killsAtStart.getOrDefault(worker.getUuid(), 0);
            if (nightKills > mvpKills) {
                mvpKills = nightKills;
                mvp = worker;
            }
        }

        ChaosManager chaos = ChaosMod.getChaosManager();
        int chaosNow = chaos != null ? chaos.getChaosLevel() : 0;

        VillageManager vm = ChaosMod.getVillageManager();
        int coreHp = vm != null && vm.hasVillageCore() ? vm.getCoreHP() : 0;
        int coreMax = vm != null && vm.hasVillageCore() ? vm.getMaxCoreHP() : 0;

        long now = System.currentTimeMillis();
        JsonObject json = new JsonObject();
        json.addProperty("night", night);
        json.addProperty("kills", KILLS.get());
        json.addProperty("npc_deaths", NPC_DEATHS.get());
        json.addProperty("revives", REVIVES.get());
        json.addProperty("mvp_name", mvp != null ? mvp.getViewerName() : null);
        json.addProperty("mvp_class", mvp != null && mvp.getNpcClass() != null ? mvp.getNpcClass().getDisplayName() : null);
        json.addProperty("mvp_kills", mvpKills);
        json.addProperty("chaos_start", chaosAtStart);
        json.addProperty("chaos_end", chaosNow);
        json.addProperty("chaos_delta", chaosNow - chaosAtStart);
        json.addProperty("core_hp_start", coreHpAtStart);
        json.addProperty("core_hp", coreHp);
        json.addProperty("core_max", coreMax);
        json.addProperty("created_at", now);
        json.addProperty("shown_until", now + CARD_DURATION_MS);
        return json;
    }

    /** @return letzte Zusammenfassung oder null (für overlay-state.json) */
    public static JsonObject getLastSummary() {
        return lastSummary;
    }

    public static boolean isRecording() {
        return recording;
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        recording = false;
        KILLS.set(0);
        NPC_DEATHS.set(0);
        REVIVES.set(0);
        killsAtStart.clear();
        chaosAtStart = 0;
        coreHpAtStart = 0;
        lastSummary = null;
    }
}
