package com.chaosstream.npc.goals;

import com.chaosstream.ChaosMod;
import com.chaosstream.VillageManager;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.ai.RangedAttackMob;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.WitchEntity;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.Set;

/**
 * Bewertete Zielwahl für die Kampf-Goals der Worker-NPCs.
 *
 * Höherer Score = besseres Ziel. Faktoren:
 * - Distanz zum NPC (nah = besser, Selbstverteidigung unter 4 Blöcken)
 * - Nähe des Gegners zum Village-Core
 * - Bedrohung (Creeper nahe Core/NPC, Boss, Support/Kommandant, Hexe, Fernkämpfer, Mauerbrecher)
 * - niedrige Rest-HP (Kill sichern)
 * - bereits zugewiesene Angreifer (Anti-Zerg)
 *
 * Der reine Rechenteil ({@link #score}) arbeitet nur mit primitiven Werten und ist ohne
 * Minecraft-Bootstrap testbar.
 */
public final class TargetScoring {
    private TargetScoring() {}

    /** Mindest-Vorsprung, den ein neues Ziel haben muss, damit ein laufender Kampf wechselt (Hysterese). */
    public static final double SWITCH_MARGIN = 20.0;

    /** Ab dieser Core-Distanz gibt es keinen Core-Bonus mehr. */
    static final double CORE_INFLUENCE_RANGE = 30.0;
    /** Unter dieser Core-Distanz gilt ein Gegner als "am Core". */
    static final double CORE_CRITICAL_RANGE = 6.0;
    /** Unter dieser NPC-Distanz gilt ein Gegner als direkte Bedrohung für den NPC. */
    static final double PERSONAL_RANGE = 4.0;

    /** Bedrohungsstufe eines Gegners. */
    public enum Threat {
        /** Normaler Nahkämpfer (Zombie, Spinne …). */
        NORMAL(0),
        /** Fernkämpfer (Skelett, Pillager, Blaze …). */
        RANGED(15),
        /** Mauerbrecher (chaos_brute / chaos_rammbock) – nur nahe Core relevant. */
        BREACHER(18),
        /** Hexe (Tränke, Heilung anderer Mobs). */
        WITCH(25),
        /** Creeper, der (noch) nicht nah an Core/NPC ist. */
        CREEPER_FAR(15),
        /** Boss (chaos_boss). */
        BOSS(30),
        /** Support/Kommandant (chaos_support / chaos_commander) – buffen andere Mobs. */
        SUPPORT(35),
        /** Creeper nahe Core oder NPC – höchste Priorität. */
        CREEPER_CLOSE(70);

        /** Score-Bonus dieser Stufe. */
        public final double bonus;

        Threat(double bonus) {
            this.bonus = bonus;
        }
    }

    /**
     * Reine Bewertungsfunktion (ohne Minecraft-Objekte).
     *
     * @param distWorker Distanz Gegner ↔ NPC in Blöcken
     * @param distCore   Distanz Gegner ↔ Core in Blöcken, {@code Double.NaN} wenn kein Core existiert
     * @param threat     Bedrohungsstufe
     * @param hpFraction Rest-HP des Gegners (0..1)
     * @param assigned   Anzahl ANDERER NPCs, die diesen Gegner bereits angreifen
     * @return Score (höher = besser)
     */
    public static double score(double distWorker, double distCore, Threat threat, double hpFraction, int assigned) {
        double s = 0.0;

        // 1. Distanz zum NPC: jeder Block kostet
        s -= 1.5 * distWorker;
        if (distWorker <= PERSONAL_RANGE) {
            s += 25.0; // Selbstverteidigung
        }

        // 2. Nähe zum Core
        if (!Double.isNaN(distCore)) {
            s += Math.max(0.0, CORE_INFLUENCE_RANGE - distCore) * 1.5;
            if (distCore <= CORE_CRITICAL_RANGE) {
                s += 20.0;
            }
        }

        // 3. Bedrohung
        s += threat.bonus;

        // 4. Kill sichern: angeschlagene Gegner bevorzugen
        double hp = Math.max(0.0, Math.min(1.0, hpFraction));
        s += (1.0 - hp) * 20.0;

        // 5. Anti-Zerg: jeder weitere Angreifer macht das Ziel unattraktiver
        int others = Math.max(0, assigned);
        s -= others * 18.0;
        if (others >= CombatGoals.MAX_NPCS_PER_TARGET) {
            s -= 60.0;
        }
        return s;
    }

    /**
     * Ordnet einen Gegner einer Bedrohungsstufe zu.
     *
     * @param mob        Gegner
     * @param distWorker Distanz zum NPC
     * @param distCore   Distanz zum Core (NaN = kein Core)
     * @return Bedrohungsstufe
     */
    public static Threat classify(HostileEntity mob, double distWorker, double distCore) {
        if (mob instanceof CreeperEntity) {
            boolean close = distWorker <= CORE_CRITICAL_RANGE
                || (!Double.isNaN(distCore) && distCore <= CORE_CRITICAL_RANGE + 2.0);
            return close ? Threat.CREEPER_CLOSE : Threat.CREEPER_FAR;
        }
        Set<String> tags = mob.getCommandTags();
        if (tags.contains("chaos_support") || tags.contains("chaos_commander")) {
            return Threat.SUPPORT;
        }
        if (tags.contains("chaos_boss")) {
            return Threat.BOSS;
        }
        if (mob instanceof WitchEntity) {
            return Threat.WITCH;
        }
        if ((tags.contains("chaos_brute") || tags.contains("chaos_rammbock"))
            && !Double.isNaN(distCore) && distCore <= 15.0) {
            return Threat.BREACHER;
        }
        if (mob instanceof RangedAttackMob) {
            return Threat.RANGED;
        }
        return Threat.NORMAL;
    }

    /**
     * Bewertet einen konkreten Gegner aus Sicht eines NPCs.
     *
     * @param worker    bewertender NPC
     * @param mob       Gegner
     * @param corePos   Core-Position oder null
     * @param isCurrent true wenn der Gegner das aktuelle Ziel des NPCs ist (eigene Anti-Zerg-Registrierung abziehen)
     * @return Score (höher = besser)
     */
    public static double score(CustomWorkerEntity worker, HostileEntity mob, BlockPos corePos, boolean isCurrent) {
        double distWorker = Math.sqrt(worker.squaredDistanceTo(mob));
        double distCore = corePos == null ? Double.NaN
            : Math.sqrt(mob.squaredDistanceTo(corePos.getX() + 0.5, corePos.getY(), corePos.getZ() + 0.5));
        Threat threat = classify(mob, distWorker, distCore);
        float max = mob.getMaxHealth();
        double hpFrac = max > 0 ? mob.getHealth() / max : 1.0;
        int assigned = CombatGoals.getAssignedCount(mob.getUuid());
        if (isCurrent) {
            assigned = Math.max(0, assigned - 1);
        }
        return score(distWorker, distCore, threat, hpFrac, assigned);
    }

    /**
     * Wählt das beste Ziel aus den Kandidaten.
     *
     * @param worker     bewertender NPC
     * @param candidates Kandidaten (bereits nach Reichweite gefiltert)
     * @param corePos    Core-Position oder null
     * @param current    aktuelles Ziel (oder null) – wird beim Anti-Zerg-Zähler nicht doppelt gezählt
     * @return bestes Ziel oder null
     */
    public static HostileEntity selectBest(CustomWorkerEntity worker, List<HostileEntity> candidates,
                                           BlockPos corePos, HostileEntity current) {
        HostileEntity best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (HostileEntity mob : candidates) {
            double s = score(worker, mob, corePos, mob == current);
            if (s > bestScore) {
                bestScore = s;
                best = mob;
            }
        }
        return best;
    }

    /**
     * Prüft, ob es ein deutlich besseres Ziel als das aktuelle gibt (Hysterese {@link #SWITCH_MARGIN}).
     *
     * @param worker     bewertender NPC
     * @param current    aktuelles Ziel (nicht null)
     * @param candidates Kandidaten
     * @param corePos    Core-Position oder null
     * @return neues Ziel oder null, wenn beim aktuellen bleiben
     */
    public static HostileEntity findBetter(CustomWorkerEntity worker, HostileEntity current,
                                           List<HostileEntity> candidates, BlockPos corePos) {
        if (current == null) return null;
        double currentScore = score(worker, current, corePos, true);
        HostileEntity best = null;
        double bestScore = currentScore + SWITCH_MARGIN;
        for (HostileEntity mob : candidates) {
            if (mob == current) continue;
            double s = score(worker, mob, corePos, false);
            if (s > bestScore) {
                bestScore = s;
                best = mob;
            }
        }
        return best;
    }

    /**
     * Core-Position, falls ein Core existiert.
     *
     * @return Core-Position oder null
     */
    public static BlockPos corePosOrNull() {
        VillageManager vm = ChaosMod.getVillageManager();
        return vm != null && vm.hasVillageCore() ? vm.getVillageCorePos() : null;
    }

    /**
     * Anti-Zerg-Filter: entfernt Gegner, die schon {@code MAX_NPCS_PER_TARGET} Angreifer haben
     * (das eigene aktuelle Ziel zählt den NPC selbst nicht mit). Sind alle "voll", bleibt die Liste unverändert.
     *
     * @param candidates Kandidaten
     * @param current    aktuelles Ziel oder null
     * @return gefilterte Liste
     */
    public static List<HostileEntity> filterAvailable(List<HostileEntity> candidates, HostileEntity current) {
        List<HostileEntity> available = candidates.stream()
            .filter(mob -> {
                int assigned = CombatGoals.getAssignedCount(mob.getUuid());
                if (mob == current) assigned--;
                return assigned < CombatGoals.MAX_NPCS_PER_TARGET;
            })
            .toList();
        return available.isEmpty() ? candidates : available;
    }

    /** Pure Hysterese-Entscheidung (testbar). */
    static boolean shouldSwitch(double currentScore, double candidateScore) {
        return candidateScore > currentScore + SWITCH_MARGIN;
    }
}
