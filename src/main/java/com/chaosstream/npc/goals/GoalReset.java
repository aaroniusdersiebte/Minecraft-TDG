package com.chaosstream.npc.goals;

import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.goal.GoalSelector;
import net.minecraft.entity.ai.goal.PrioritizedGoal;
import net.minecraft.entity.mob.MobEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Sicheres Zurücksetzen eines GoalSelectors.
 *
 * Hintergrund (MC 1.20.1): {@code GoalSelector.clear()} entfernt Goals nur aus dem Set, stoppt sie aber
 * NICHT. Ein laufendes Goal bleibt dann in {@code goalsByControl} als "running" stehen, belegt
 * MOVE/LOOK/TARGET dauerhaft und wird nie mehr getickt → NPC friert ein (nur Prio 0 kann es verdrängen).
 * Außerdem läuft dessen {@code stop()} nie → z. B. Anti-Zerg-Zählung in CombatGoals leakt.
 */
public final class GoalReset {
    private GoalReset() {}

    /**
     * Stoppt alle laufenden Goals (auch verwaiste aus früheren clear()-Aufrufen) und leert den Selector.
     *
     * @param mob Mob, dessen goalSelector zurückgesetzt wird
     */
    public static void resetAll(MobEntity mob) {
        GoalSelector selector = mob.goalSelector;
        // 1. Laufende Goals im Set sauber stoppen (ruft Goal.stop() → States/Zählungen werden freigegeben)
        List<PrioritizedGoal> running = new ArrayList<>();
        selector.getRunningGoals().forEach(running::add);
        running.forEach(PrioritizedGoal::stop);
        // 2. Verwaiste Einträge in goalsByControl stoppen + entfernen
        Map<Goal.Control, PrioritizedGoal> byControl = selector.goalsByControl;
        for (PrioritizedGoal g : new ArrayList<>(byControl.values())) {
            if (g.isRunning()) g.stop();
        }
        byControl.clear();
        // 3. Erst jetzt leeren
        selector.clear(g -> true);
        mob.getNavigation().stop();
    }

    /**
     * Zählt Goals, die eine Control belegen, aber nicht mehr im Goal-Set stehen (Ursache für Freezes).
     *
     * @param mob zu prüfender Mob
     * @return Anzahl verwaister Control-Belegungen
     */
    public static int countOrphans(MobEntity mob) {
        GoalSelector selector = mob.goalSelector;
        Set<PrioritizedGoal> goals = selector.getGoals();
        int orphans = 0;
        for (PrioritizedGoal g : selector.goalsByControl.values()) {
            if (g.isRunning() && !goals.contains(g)) orphans++;
        }
        return orphans;
    }

    /**
     * Prüft, ob gerade irgendein Goal des gegebenen Typs läuft.
     *
     * @param mob  Mob
     * @param type Goal-Klasse
     * @return true wenn ein solches Goal läuft
     */
    public static boolean isRunning(MobEntity mob, Class<? extends Goal> type) {
        return mob.goalSelector.getRunningGoals().anyMatch(g -> type.isInstance(g.getGoal()));
    }

    /**
     * Prüft, ob ein Goal des Typs im Selector registriert ist.
     *
     * @param mob  Mob
     * @param type Goal-Klasse
     * @return true wenn vorhanden
     */
    public static boolean has(MobEntity mob, Class<? extends Goal> type) {
        return mob.goalSelector.getGoals().stream().anyMatch(g -> type.isInstance(g.getGoal()));
    }
}
