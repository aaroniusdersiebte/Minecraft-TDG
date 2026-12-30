package com.chaosstream.npc.expedition;

import com.chaosstream.npc.stats.NPCStat;
import com.chaosstream.npc.stats.StatContainer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 2: Schwierigkeits-Skalierung, Auflösungs-Rolls und Loot-Skalierung (spec.md Abschnitt 4+7).
 * Bewusst beschränkt auf reine statische Funktionen ohne WorkerNPC/NPCClass: Deren Konstruktion
 * berührt Minecraft-Item-Registries, die außerhalb des laufenden Spiels nicht bootstrapped sind
 * (siehe andere Tests in diesem Projekt - "manuelles In-Game-Testing erforderlich" für Entity-Code).
 * Party-Start-Filterung (startExpedition) ist daher Teil der manuellen Phase-2-Verifikation.
 */
public class ExpeditionResolutionTest {

    // === rollOutcome ===

    @Test
    public void testRollOutcomeSuccessWhenRollBelowThreshold() {
        ExpeditionManager.Outcome outcome = ExpeditionManager.rollOutcome(0.65, 0.0, 0.08, 0.5, 0.5);
        assertEquals(ExpeditionManager.Outcome.SUCCESS, outcome);
    }

    @Test
    public void testRollOutcomeDeathWhenSuccessFailsButDeathRollBelowThreshold() {
        ExpeditionManager.Outcome outcome = ExpeditionManager.rollOutcome(0.5, 0.0, 0.1, 0.9, 0.05);
        assertEquals(ExpeditionManager.Outcome.DEATH, outcome);
    }

    @Test
    public void testRollOutcomeInjuredWhenBothRollsFail() {
        ExpeditionManager.Outcome outcome = ExpeditionManager.rollOutcome(0.5, 0.0, 0.1, 0.9, 0.5);
        assertEquals(ExpeditionManager.Outcome.INJURED, outcome);
    }

    @Test
    public void testRollOutcomeCombinedSuccessChanceClampsAt100Percent() {
        // 95% + 15% Bonus = 110%, darf nicht über 100% hinaus "übersichern"
        ExpeditionManager.Outcome outcome = ExpeditionManager.rollOutcome(0.95, 0.15, 0.01, 0.99, 0.0);
        assertEquals(ExpeditionManager.Outcome.SUCCESS, outcome);
    }

    // === powerScore / successBonusFor ===

    @Test
    public void testPowerScoreCombinesStrDefAndHp() {
        StatContainer stats = new StatContainer();
        stats.addStat(NPCStat.STRENGTH, 5);
        stats.addStat(NPCStat.DEFENSE, 3);
        stats.addStat(NPCStat.VITALITY, 10);

        assertEquals(5 + 3 + 10 / 5.0, ExpeditionManager.powerScore(stats), 0.0001);
    }

    @Test
    public void testSuccessBonusCapsAt15Percent() {
        StatContainer stats = new StatContainer();
        stats.addStat(NPCStat.STRENGTH, 50);

        assertEquals(0.15, ExpeditionManager.successBonusFor(stats), 0.0001);
    }

    @Test
    public void testSuccessBonusForNullStatsIsZero() {
        assertEquals(0.0, ExpeditionManager.successBonusFor(null), 0.0001);
    }

    // === scaleLootAmount ===

    @Test
    public void testScaleLootAmountScalesProportionallyToSuccessCount() {
        // 10 * 2/3 = 6.67 -> gerundet 7
        assertEquals(7, ExpeditionManager.scaleLootAmount(10, 2, 3));
    }

    @Test
    public void testScaleLootAmountFullWhenAllSucceed() {
        assertEquals(10, ExpeditionManager.scaleLootAmount(10, 3, 3));
    }

    @Test
    public void testScaleLootAmountZeroWhenNoSuccess() {
        assertEquals(0, ExpeditionManager.scaleLootAmount(10, 0, 3));
    }

    // === computeUpdateIntervalMillis ===

    @Test
    public void testComputeUpdateIntervalMillisClampsToLowerBound() {
        // MINE: 5 Min = 300s / 5 = 60s -> genau an der unteren Grenze
        assertEquals(60_000L, ExpeditionManager.computeUpdateIntervalMillis(ExpeditionQuest.MINE));
    }

    @Test
    public void testComputeUpdateIntervalMillisClampsToUpperBound() {
        // DEPTHS: 20 Min = 1200s / 5 = 240s -> gedeckelt auf 180s
        assertEquals(180_000L, ExpeditionManager.computeUpdateIntervalMillis(ExpeditionQuest.DEPTHS));
    }

    @Test
    public void testComputeUpdateIntervalMillisUnclamped() {
        // RUINS: 10 Min = 600s / 5 = 120s -> innerhalb der Grenzen
        assertEquals(120_000L, ExpeditionManager.computeUpdateIntervalMillis(ExpeditionQuest.RUINS));
    }
}
