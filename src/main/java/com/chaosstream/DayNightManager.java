package com.chaosstream;

import com.chaosstream.combat.AlchemistBuffSystem;
import com.chaosstream.combat.ArmorBuffSystem;
import com.chaosstream.combat.FoodBuffSystem;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.revival.RevivalManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manager für Tag/Nacht-Zyklus und Events
 *
 * Erweitertes Timing:
 * - Tick 12000: Sonnenuntergang → Chaos-Check startet
 * - Tick 13000: Nacht beginnt → Waves starten (nach Check-Abschluss)
 * - Tick 23000: Tag beginnt
 */
public class DayNightManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("DayNightManager");

    // Day/Night-State
    private boolean wasDay = true;

    // Chaos-Check State
    private boolean chaosCheckTriggered = false;
    private boolean nightEventsExecuted = false;

    // Timing-Konstanten
    private static final long SUNSET_TICK = 12000;      // Sonnenuntergang → Check startet
    private static final long NIGHT_START_TICK = 13000; // Nacht beginnt → Waves
    private static final long DAY_START_TICK = 23000;   // Tag beginnt

    /**
     * Tick-Methode (wird von ChaosMod aufgerufen)
     */
    public void tick(MinecraftServer server) {
        ServerWorld world = server.getOverworld();
        long timeOfDay = world.getTimeOfDay() % 24000;

        // Neue Tageszeit-Logik mit Chaos-Check
        boolean isDay = timeOfDay < NIGHT_START_TICK || timeOfDay > DAY_START_TICK;

        // === CHAOS-CHECK TRIGGER (Sonnenuntergang, Tick 12000) ===
        if (timeOfDay >= SUNSET_TICK && timeOfDay < SUNSET_TICK + 20 && !chaosCheckTriggered) {
            LOGGER.info("=== SONNENUNTERGANG - CHAOS CHECK STARTET ===");
            ChaosCheckManager.getInstance().startChaosCheck(server);
            chaosCheckTriggered = true;
        }

        // === CHAOS-CHECK ANIMATION VERARBEITEN ===
        if (ChaosCheckManager.getInstance().isCheckInProgress()) {
            ChaosCheckManager.getInstance().tick(server);
        }

        // === TAG-WECHSEL ERKENNUNG ===
        if (!wasDay && isDay) {
            // Tag beginnt - Reset Flags
            chaosCheckTriggered = false;
            nightEventsExecuted = false;
            onDayStart(server);
        } else if (wasDay && !isDay) {
            // Nacht beginnt - aber warte auf Chaos-Check!
            if (!ChaosCheckManager.getInstance().isCheckInProgress() && !nightEventsExecuted) {
                onNightStart(server);
                nightEventsExecuted = true;
            }
        }

        // === NACHT-EVENTS NACHHOLEN (falls Check erst später fertig) ===
        if (!isDay && !nightEventsExecuted && !ChaosCheckManager.getInstance().isCheckInProgress()) {
            onNightStart(server);
            nightEventsExecuted = true;
        }

        wasDay = isDay;
    }

    /**
     * Event: Tag beginnt (Sonnenaufgang)
     */
    private void onDayStart(MinecraftServer server) {
        LOGGER.info("=== TAG BEGINNT ===");
        NightLogSummary.logAndReset();

        // 0. Tages-Zähler erhöhen (für Chaos-Berechnung)
        VillageManager vm = ChaosMod.getVillageManager();
        if (vm != null) {
            vm.incrementDaysSurvived();
        }

        // MO3: Nacht-Bilanz (Titel, Chat, Overlay-Karte)
        com.chaosstream.overlay.NightSummary.finishNight(server);

        // Base-Upgrade: XP für überlebte Nacht
        com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance()
            .awardNightSurvivedXP(ChaosMod.getChaosManager().getChaosLevel());

        // 1. Ressourcen-Generierung erfolgt nun kontinuierlich via ResourceManager.tick()
        // (Kein einmaliger Aufruf mehr bei Sonnenaufgang)

        // 2. Deaktiviere Essen-Buff
        FoodBuffSystem.deactivateNightBuffs(server);

        // 3. Deaktiviere Armor-Buff (NEU)
        ArmorBuffSystem.deactivateArmorBuffs(server);

        // 4. Deaktiviere Damage-Potion-Buff (NEU)
        AlchemistBuffSystem.deactivateDamagePotionBuff(server);

        // Überlebte Tage pro NPC zählen (Treue-Belohnung)
        NPCManager.getInstance().countSurvivedDay();

        // 5. Teleportiere Workers zu Arbeitsstellen
        NPCManager.getInstance().teleportWorkersToWorkplaces(server);

        // 6. Wechsel zu Tag-AI
        NPCManager.getInstance().switchAllToWorkMode(server);

        // 7. Check Permadeath
        RevivalManager.getInstance().checkPermadeath(server);

        // 7b. Wartende Viewer-NPCs nachrücken lassen (Permadeath hat ggf. Slots freigemacht)
        ChaosMod.getSpawnHandler().spawnWaitingWorkers(server);

        // 8. Expeditions-Freiwilligen-Pool leeren (Freiwilligkeit gilt nur für den jeweiligen Tag)
        com.chaosstream.npc.expedition.ExpeditionManager.getInstance().resetVolunteerPool();

        // MG12: alten Tagesauftrag vor der Saison-Auswertung abrechnen
        com.chaosstream.quest.DailyQuestManager.getInstance().evaluateDawn(server);

        // 9. MG8: Nacht für die Saison zählen (ggf. Sieg)
        com.chaosstream.season.SeasonManager.getInstance().onDawn(server);

        // 10. MG9: Upgrade-Karten zur Wahl stellen (nach der Saison-Auswertung)
        com.chaosstream.cards.UpgradeCardManager.getInstance().onDawn(server);

        // 11. MG12: Auftrag für den neuen Tag
        com.chaosstream.quest.DailyQuestManager.getInstance().drawNew(server);

        // 11. MG11: neue Wahl der Fallen-Richtung
        com.chaosstream.trap.TrapManager.getInstance().onDawn();

        // MO8: Recap nach jeder Nacht aktualisieren (nach Bilanz und Saison)
        com.chaosstream.recap.RecapManager.getInstance().export();
    }

    /**
     * Event: Nacht beginnt (Sonnenuntergang)
     */
    private void onNightStart(MinecraftServer server) {
        LOGGER.info("=== NACHT BEGINNT ===");

        // MO3: Startwerte für die Nacht-Bilanz
        com.chaosstream.overlay.NightSummary.startNight();
        com.chaosstream.bet.NightBets.getInstance().lock(); // MZ11: Einsatzschluss

        // 1. Reset Revival-Queue (NEU) - NPCs die nicht wiederbelebt wurden sind permanent tot
        RevivalManager.getInstance().resetQueueOnNightfall();

        // 2. Aktiviere Essen-Buff
        FoodBuffSystem.activateNightBuffs(server);

        // 3. Aktiviere Armor-Buff (NEU) - Schmied verteilt Rüstung (+20 HP)
        ArmorBuffSystem.activateArmorBuffs(server);

        // 4. Aktiviere Damage-Potion-Buff (NEU) - Alchemist verteilt Tränke (+25% Schaden)
        AlchemistBuffSystem.activateDamagePotionBuff(server);

        // 5. Wechsel zu Nacht-AI
        NPCManager.getInstance().switchAllToCombatMode(server);
    }
}
