package com.chaosstream.npc.goals;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reine Logik der bewerteten Zielwahl (ohne Minecraft-Objekte).
 */
class TargetScoringTest {

    @Test
    void creeperAmCoreSchlaegtFernenZombie() {
        double creeper = TargetScoring.score(20.0, 2.0, TargetScoring.Threat.CREEPER_CLOSE, 1.0, 0);
        double zombie = TargetScoring.score(25.0, 40.0, TargetScoring.Threat.NORMAL, 1.0, 0);
        assertTrue(creeper > zombie, "Creeper am Core muss vor fernem Zombie gewählt werden");
    }

    @Test
    void naherGegnerSchlaegtFernenGleichenTyp() {
        double near = TargetScoring.score(3.0, 20.0, TargetScoring.Threat.NORMAL, 1.0, 0);
        double far = TargetScoring.score(15.0, 20.0, TargetScoring.Threat.NORMAL, 1.0, 0);
        assertTrue(near > far);
    }

    @Test
    void angeschlagenerGegnerWirdBevorzugt() {
        double hurt = TargetScoring.score(10.0, 15.0, TargetScoring.Threat.NORMAL, 0.1, 0);
        double full = TargetScoring.score(10.0, 15.0, TargetScoring.Threat.NORMAL, 1.0, 0);
        assertTrue(hurt > full);
    }

    @Test
    void antiZergBestraftVolleZiele() {
        double free = TargetScoring.score(10.0, 15.0, TargetScoring.Threat.NORMAL, 1.0, 0);
        double crowded = TargetScoring.score(10.0, 15.0, TargetScoring.Threat.NORMAL, 1.0, CombatGoals.MAX_NPCS_PER_TARGET);
        assertTrue(free - crowded >= 60.0);
    }

    @Test
    void ohneCoreZaehltNurDistanzUndBedrohung() {
        double witch = TargetScoring.score(10.0, Double.NaN, TargetScoring.Threat.WITCH, 1.0, 0);
        double zombie = TargetScoring.score(10.0, Double.NaN, TargetScoring.Threat.NORMAL, 1.0, 0);
        assertEquals(TargetScoring.Threat.WITCH.bonus, witch - zombie, 1e-9);
    }

    @Test
    void hystereseVerhindertFlattern() {
        assertFalse(TargetScoring.shouldSwitch(50.0, 50.0 + TargetScoring.SWITCH_MARGIN));
        assertTrue(TargetScoring.shouldSwitch(50.0, 50.0 + TargetScoring.SWITCH_MARGIN + 0.1));
    }

    @Test
    void postenWinkelDeterministischUndImBereich() {
        UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        double a = PatrolNearCoreGoal.postAngle(id);
        assertEquals(a, PatrolNearCoreGoal.postAngle(id), 0.0);
        for (int i = 0; i < 50; i++) {
            double angle = PatrolNearCoreGoal.postAngle(UUID.randomUUID());
            assertTrue(angle >= 0.0 && angle < 2.0 * Math.PI);
        }
    }
}
