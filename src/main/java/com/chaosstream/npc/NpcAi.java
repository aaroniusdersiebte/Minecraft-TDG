package com.chaosstream.npc;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.npc.goals.AutoOpenIronDoorGoal;
import com.chaosstream.npc.goals.CombatGoals;
import com.chaosstream.npc.goals.FleeToSafetyGoal;
import com.chaosstream.npc.goals.FollowerGoals;
import com.chaosstream.npc.goals.GoToPointGoal;
import com.chaosstream.npc.goals.GoalReset;
import com.chaosstream.npc.goals.PatrolNearCoreGoal;
import com.chaosstream.npc.goals.ReloadTowerGoal;
import com.chaosstream.npc.goals.SupportGoals;
import com.chaosstream.npc.goals.WorkGoals;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** KI-Zuweisung: Tag, Nacht, Follower, Reset und der Tag/Nacht-Wechsel. */
final class NpcAi {
    private static final Logger LOGGER = LoggerFactory.getLogger("NPCManager");

    private final NPCManager manager;

    NpcAi(NPCManager manager) {
        this.manager = manager;
    }

    /**
     * Wendet AI an basierend auf Klasse und Tageszeit
     */
    void applyAI(CustomWorkerEntity worker, NPCClass npcClass) {
        // Cleare existierende Goals
        GoalReset.resetAll(worker); // stoppt laufende + verwaiste Goals (Freeze-Fix)

        // KEIN Brain-System mehr nötig - CustomWorkerEntity nutzt GoalSelector nativ!

        // Wende Tag-AI an (Default beim Spawn)
        applyWorkModeAI(worker, npcClass);

        LOGGER.debug("Initial AI angewandt für {} (Tag-Modus)", npcClass.getDisplayName());
    }

    /**
     * Wendet Tag-AI an (Arbeiten)
     *
     * NEU: FleeToSafetyGoal (P0) + AutoOpenIronDoorGoal (P11)
     */
    void applyWorkModeAI(CustomWorkerEntity worker, NPCClass npcClass) {
        // Cleare Goals (remove all)
        GoalReset.resetAll(worker); // stoppt laufende + verwaiste Goals (Freeze-Fix)

        // KEIN Brain-System mehr nötig!

        // KRITISCH: Stoppe Navigation beim AI-Wechsel (verhindert dass alte Paths weiterlaufen)
        worker.getNavigation().stop();

        // Hole Workplace-Position für Binding-Goals
        com.chaosstream.economy.WorkplaceManager wpManager = com.chaosstream.economy.WorkplaceManager.getInstance();
        BlockPos workplace = wpManager.getWorkplace(npcClass);

        // ========== PRIORITÄT 0: HÖCHSTE - FLUCHT ==========
        // Flucht bei kritischer HP (unterbricht ALLES)
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));

        // ========== PRIORITÄT 1: KAMPF (NICHT für Schmied!) ==========
        // Greife Mobs an (auch tagsüber!) - HÖHERE Priorität als Arbeit!
        // ABER: Schmied hat Tower-Reload als höchste Priorität!
        if (npcClass != NPCClass.BLACKSMITH) {
            worker.goalSelector.add(1, new CombatGoals.AttackHostileMobsGoal(worker, npcClass));
        }

        // ========== PRIORITÄT 2: WORKPLACE-BINDING ==========
        // ABER: Builder muss mobil sein um Wände zu reparieren → KEIN StayAtWorkplace!
        // ABER: Schmied muss mobil sein um Türme nachzuladen → KEIN StayAtWorkplace!
        // FIX: Priorität 2 statt 0, damit Kampf Vorrang hat!
        if (workplace != null && npcClass != NPCClass.BUILDER && npcClass != NPCClass.BLACKSMITH) {
            worker.goalSelector.add(2, new WorkGoals.StayAtWorkplaceGoal(worker, workplace));

            // Priorität 4: Wandere in kleinem Radius (Idle-Animation, niedrige Priorität)
            worker.goalSelector.add(4, new WorkGoals.WanderNearWorkplaceGoal(worker, workplace));
        }

        // ========== PRIORITÄT 3: ARBEIT ==========
        // Klassen-spezifische Tag-AI (nach Kampf und Workplace-Binding)
        switch (npcClass) {
            // SAMMLER: Gehe zu Workplace, sammle Ressourcen
            case STONE_MINER, IRON_MINER, GOLD_MINER, FARMER,
                 MUSHROOM_COLLECTOR, WOOD_COLLECTOR -> {  // NEU: Pilz- und Holz-Sammler
                worker.goalSelector.add(3, new WorkGoals.MoveToWorkplaceGoal(worker, npcClass));
            }

            // VERARBEITER: Bleibe bei Workplace, verarbeite Ressourcen
            case COOK, ALCHEMIST, BLASTER -> {  // NEU: Blaster hinzugefügt
                worker.goalSelector.add(3, new WorkGoals.WorkAtWorkplaceGoal(worker, npcClass));
            }

            // BLACKSMITH: Spezial - lädt auch tagsüber Türme nach!
            case BLACKSMITH -> {
                // Priorität 1: Tower-Reload hat HÖCHSTE Priorität (kein Kampf für Schmied!)
                worker.goalSelector.add(1, new ReloadTowerGoal(worker));
                // Priorität 3: Normale Arbeit wenn keine Türme Reload brauchen
                worker.goalSelector.add(3, new WorkGoals.WorkAtWorkplaceGoal(worker, npcClass));
                // Priorität 5: Kampf nur als letzte Option (niedrigste Arbeitspriorität)
                worker.goalSelector.add(5, new CombatGoals.AttackHostileMobsGoal(worker, npcClass));
            }

            // SUPPORTER: Heile/Repariere
            case HEALER -> {
                worker.goalSelector.add(3, new WorkGoals.HealNearbyGoal(worker));
            }
            case BUILDER -> {
                worker.goalSelector.add(2, new WorkGoals.RepairCoreGoal(worker)); // Core-Repair wichtiger
                worker.goalSelector.add(3, new WorkGoals.RepairWallGoal(worker)); // Wall Repair P3
            }
        }

        // ========== PRIORITÄT 6: MANUELLES PATROL-ZIEL (MAP-Tab Klick) ==========
        // Unterbricht passive Goals, aber nicht aktiven Kampf/Arbeit (P0-P5)
        worker.goalSelector.add(6, new GoToPointGoal(worker));

        // ========== PRIORITÄT 10+: NIEDRIG ==========
        // Passive Regeneration (sehr niedrig - interferiert nicht mit anderen Goals)
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));

        // NEU: Türen automatisch öffnen/schließen (niedrigste Priorität, läuft immer)
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));
    }

    /**
     * Wendet Nacht-AI an (Kämpfen ODER Reloading für Blacksmith)
     *
     * NEU: FleeToSafetyGoal (P0) + PatrolNearCoreGoal (P2) + AutoOpenIronDoorGoal (P11)
     * BLACKSMITH: Spezielle AI mit ReloadTowerGoal statt Combat!
     */
    void applyCombatModeAI(CustomWorkerEntity worker, NPCClass npcClass) {
        // Cleare Goals (remove all)
        GoalReset.resetAll(worker); // stoppt laufende + verwaiste Goals (Freeze-Fix)

        // KEIN Brain-System mehr nötig!

        // KRITISCH: Stoppe Navigation beim AI-Wechsel
        worker.getNavigation().stop();

        // ========== BLACKSMITH SPEZIAL: TOWER RELOAD AI ==========
        if (npcClass.reloadsTowersAtNight()) {
            applyBlacksmithNightAI(worker);
            return;
        }

        // ========== SUPPORTER SPEZIAL: HEALER & BUILDER kämpfen nicht ==========
        // Sie tragen zur Nachtverteidigung bei: Heilen bzw. Reparieren
        if (npcClass == NPCClass.HEALER) {
            applyHealerNightAI(worker);
            return;
        }
        if (npcClass == NPCClass.BUILDER) {
            applyBuilderNightAI(worker);
            return;
        }

        // ========== STANDARD COMBAT AI ==========
        // FIX: Eindeutige Prioritäten (vorher: Flee UND DefendCore beide auf P0)

        // ========== PRIORITÄT 0: FLUCHT ==========
        // Flucht bei kritischer HP (unterbricht ALLES)
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));

        // ========== PRIORITÄT 1: CORE-VERTEIDIGUNG ==========
        worker.goalSelector.add(1, new CombatGoals.DefendCoreGoal(worker, npcClass));

        // ========== PRIORITÄT 2: KAMPF ==========
        // Normale Mobs angreifen
        worker.goalSelector.add(2, new CombatGoals.AttackHostileMobsGoal(worker, npcClass));

        // ========== PRIORITÄT 3: PATROL ==========
        // Patrouilliere in Core-Nähe wenn kein Kampf aktiv
        worker.goalSelector.add(3, new PatrolNearCoreGoal(worker));

        // ========== PRIORITÄT 6: MANUELLES PATROL-ZIEL (MAP-Tab Klick) ==========
        worker.goalSelector.add(6, new GoToPointGoal(worker));

        // ========== PRIORITÄT 10+: NIEDRIG ==========
        // Passive Regeneration (sehr niedrig - interferiert nicht mit Kampf-Goals)
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));

        // Türen automatisch öffnen/schließen (niedrigste Priorität)
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));

        LOGGER.debug("Nacht-AI angewandt für {}: Flee(P0) + DefendCore(P1) + Attack(P2) + Patrol(P3) + AutoDoor(P11)",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
    }

    /**
     * Nacht-AI für HEALER: Heilt Kämpfer statt selbst zu kämpfen
     */
    private void applyHealerNightAI(CustomWorkerEntity worker) {
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));
        worker.goalSelector.add(1, new WorkGoals.HealNearbyGoal(worker));
        worker.goalSelector.add(2, new PatrolNearCoreGoal(worker));
        worker.goalSelector.add(6, new GoToPointGoal(worker));
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));

        LOGGER.debug("Nacht-AI angewandt für Healer {}: Flee(P0) + Heal(P1) + Patrol(P2) - KEIN KAMPF!",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
    }

    /**
     * Nacht-AI für BUILDER: Notreparaturen an Core und Wänden statt Kampf
     */
    private void applyBuilderNightAI(CustomWorkerEntity worker) {
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));
        worker.goalSelector.add(1, new WorkGoals.RepairCoreGoal(worker));
        worker.goalSelector.add(2, new WorkGoals.RepairWallGoal(worker, true)); // Nacht-Reparatur erlaubt
        worker.goalSelector.add(3, new PatrolNearCoreGoal(worker));
        worker.goalSelector.add(6, new GoToPointGoal(worker));
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));

        LOGGER.debug("Nacht-AI angewandt für Builder {}: Flee(P0) + RepairCore(P1) + RepairWall(P2) + Patrol(P3) - KEIN KAMPF!",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
    }

    /**
     * Spezielle Nacht-AI für Blacksmith (Tower-Reloading statt Kampf)
     *
     * Der Schmied kämpft NICHT mehr nachts - seine Hauptaufgabe ist das
     * Nachladen von Türmen die unter 40% Munition haben.
     */
    private void applyBlacksmithNightAI(CustomWorkerEntity worker) {
        // ========== PRIORITÄT 0: FLUCHT ==========
        // Flucht bei kritischer HP (Sicherheit geht vor!)
        worker.goalSelector.add(0, new FleeToSafetyGoal(worker));

        // ========== PRIORITÄT 1: TOWER RELOAD (HÖCHSTE ARBEITS-PRIORITÄT) ==========
        // Schmied lädt Türme nach die unter 40% Munition haben
        worker.goalSelector.add(1, new ReloadTowerGoal(worker));

        // ========== PRIORITÄT 2: PATROL ==========
        // Patrouilliere in Core-Nähe wenn keine Türme Nachladen brauchen
        worker.goalSelector.add(2, new PatrolNearCoreGoal(worker));

        // ========== PRIORITÄT 6: MANUELLES PATROL-ZIEL (MAP-Tab Klick) ==========
        worker.goalSelector.add(6, new GoToPointGoal(worker));

        // ========== PRIORITÄT 10+: NIEDRIG ==========
        // Passive Regeneration
        worker.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(worker));

        // Türen automatisch öffnen/schließen
        worker.goalSelector.add(11, new AutoOpenIronDoorGoal(worker));

        LOGGER.debug("Nacht-AI angewandt für Schmied {}: FleeToSafety(P0) + ReloadTower(P1) + Patrol(P2) + AutoDoor(P11) - KEIN KAMPF!",
            worker.getCustomName() != null ? worker.getCustomName().getString() : "Unknown");
    }

    /**
     * Wendet Follower-AI an (wird von FollowerManager aufgerufen)
     * Follower behalten ihre AI bei Tag/Nacht-Wechsel!
     *
     * NEU: FleeToSafetyGoal (P0) + AutoOpenIronDoorGoal (P11)
     */
    void applyFollowerAI(CustomWorkerEntity entity) {
        // Cleare existierende Goals
        LOGGER.info("applyFollowerAI: Clearing existing goals for {}", entity.getCustomName());
        GoalReset.resetAll(entity); // stoppt laufende + verwaiste Goals (Freeze-Fix)
        entity.getNavigation().stop();

        // KEIN Brain-System mehr nötig - CustomWorkerEntity nutzt GoalSelector nativ!

        // Stelle sicher dass AI enabled ist
        entity.setAiDisabled(false);

        // FOLLOWER-AI (Tag UND Nacht!)
        WorkerNPC worker = manager.getWorkerByEntityUUID(entity.getUuid());
        if (worker != null) {
            // ========== PRIORITÄT 0: HÖCHSTE ==========
            // NEU: Flucht bei kritischer HP
            LOGGER.info("applyFollowerAI: Adding FleeToSafetyGoal (P0)");
            entity.goalSelector.add(0, new FleeToSafetyGoal(entity));

            // ========== PRIORITÄT 1: KAMPF ==========
            // FollowerCombatGoal (Intelligentes Kampfverhalten - greift nur Mobs in Reichweite an)
            LOGGER.info("applyFollowerAI: Adding FollowerCombatGoal (P1)");
            entity.goalSelector.add(1, new FollowerGoals.FollowerCombatGoal(entity, worker.getNpcClass()));

            // ========== PRIORITÄT 2: FOLGEN ==========
            // FollowPlayerGoal (Folgen wenn kein Kampf)
            LOGGER.info("applyFollowerAI: Adding FollowPlayerGoal (P2)");
            FollowerGoals.FollowPlayerGoal followGoal = new FollowerGoals.FollowPlayerGoal(entity);
            entity.goalSelector.add(2, followGoal);

            // ========== PRIORITÄT 10+: NIEDRIG ==========
            // PassiveRegenGoal (mit erhöhtem Wert für Follower)
            LOGGER.info("applyFollowerAI: Adding PassiveRegenGoal (P10)");
            entity.goalSelector.add(10, new SupportGoals.PassiveRegenGoal(entity));

            // NEU: Türen automatisch öffnen/schließen
            LOGGER.info("applyFollowerAI: Adding AutoOpenIronDoorGoal (P11)");
            entity.goalSelector.add(11, new AutoOpenIronDoorGoal(entity));
        } else {
            LOGGER.warn("applyFollowerAI: Worker nicht gefunden für Entity {}", entity.getUuid());
        }

        LOGGER.info("Follower-AI angewandt für {} - {} Goals aktiv",
            entity.getCustomName(),
            entity.goalSelector.getGoals().size());
    }

    /**
     * Sicherer AI-Reset: stoppt laufende UND verwaiste Goals ({@link GoalReset}) und setzt die
     * zum aktuellen Zustand passende KI neu (Follower / Nacht / Tag).
     *
     * @param entity   NPC-Entity
     * @param npcClass Klasse des NPCs
     */
    void safeResetAI(CustomWorkerEntity entity, NPCClass npcClass) {
        if (entity == null || entity.getServer() == null) {
            LOGGER.warn("safeResetAI: Entity oder Server ist null!");
            return;
        }
        LOGGER.info("safeResetAI: AI-Reset für {}", entity.getCustomName());
        GoalReset.resetAll(entity);
        entity.setAiDisabled(false);
        reapplyCurrentAI(entity, npcClass);
    }

    /**
     * Wendet die KI an, die zum aktuellen Zustand passt (Follower / Nacht / Tag).
     */
    private void reapplyCurrentAI(CustomWorkerEntity entity, NPCClass npcClass) {
        WorkerNPC worker = manager.getWorkerByEntityUUID(entity.getUuid());
        if (worker == null) {
            LOGGER.warn("AI-Reset: Worker nicht gefunden für Entity {}", entity.getUuid());
            return;
        }
        if (worker.isFollowing()) {
            applyFollowerAI(entity);
            return;
        }
        boolean isNight = false;
        if (entity.getWorld() instanceof ServerWorld serverWorld) {
            long timeOfDay = serverWorld.getTimeOfDay() % 24000;
            isNight = timeOfDay >= 13000 && timeOfDay < 23000;
        }
        // Wie switchAllToCombatMode: nachts bekommt JEDE Klasse ihre Nacht-KI (Healer/Builder/Blacksmith Spezial-KI)
        if (isNight) {
            applyCombatModeAI(entity, npcClass);
        } else {
            applyWorkModeAI(entity, npcClass);
        }
    }

    /**
     * Wechselt alle NPCs zu Tag-AI (Arbeiten)
     */
    void switchAllToWorkMode(MinecraftServer server) {
        LOGGER.info("Wechsle alle NPCs zu Tag-AI (Arbeiten)");

        // CLEANUP: Entferne tote/verschwundene NPCs
        cleanupDeadNPCs();

        int switched = 0;

        for (WorkerNPC worker : manager.workers.values()) {
            // SKIP Follower - sie behalten ihre AI!
            if (worker.isFollowing()) {
                continue;
            }

            // SKIP Expedition - NPC ist unterwegs, keine AI-Anwendung nötig
            if (worker.isOnExpedition()) {
                continue;
            }

            // NULL-Check für EntityUUID
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) {
                continue;
            }

            CustomWorkerEntity entity = manager.entities.get(entityUUID);
            if (entity != null && entity.isAlive()) {
                applyWorkModeAI(entity, worker.getNpcClass());
                switched++;
            }
        }

        LOGGER.info("{} NPCs zu Tag-AI gewechselt (Follower übersprungen)", switched);
    }

    /**
     * Wechselt alle NPCs zu Nacht-AI (Kämpfen)
     */
    void switchAllToCombatMode(MinecraftServer server) {
        LOGGER.info("Wechsle alle NPCs zu Nacht-AI (Kämpfen)");

        // CLEANUP: Entferne tote/verschwundene NPCs
        cleanupDeadNPCs();

        int switched = 0;

        for (WorkerNPC worker : manager.workers.values()) {
            // SKIP Follower - sie behalten ihre AI!
            if (worker.isFollowing()) {
                continue;
            }

            // SKIP Expedition - NPC ist unterwegs, keine AI-Anwendung nötig
            if (worker.isOnExpedition()) {
                continue;
            }

            // NULL-Check für EntityUUID (kann null sein wenn Worker noch nie gespawnt wurde)
            UUID entityUUID = worker.getEntityUUID();
            if (entityUUID == null) {
                continue;
            }

            CustomWorkerEntity entity = manager.entities.get(entityUUID);
            if (entity != null && entity.isAlive()) {
                applyCombatModeAI(entity, worker.getNpcClass());
                switched++;
            }
        }

        LOGGER.info("{} NPCs zu Nacht-AI gewechselt (Follower übersprungen)", switched);
    }

    /**
     * Cleanup: Entfernt tote/verschwundene NPCs aus den Maps
     * Wird bei Tag/Nacht-Wechsel aufgerufen
     */
    private void cleanupDeadNPCs() {
        List<WorkerNPC> toMarkDead = new ArrayList<>();

        for (WorkerNPC worker : manager.workers.values()) {
            // ⚠️ Nur ACTIVE Workers checken (INACTIVE/DEAD ignorieren)
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                continue;
            }

            UUID entityUUID = worker.getEntityUUID();
            CustomWorkerEntity entity = manager.entities.get(entityUUID);

            // Check: Entity fehlt oder ist tot?
            if (entity == null || !entity.isAlive() || entity.isRemoved()) {
                toMarkDead.add(worker);
            }
        }

        // Markiere als DEAD (statt zu löschen!)
        for (WorkerNPC worker : toMarkDead) {
            LOGGER.info("Cleanup: Worker {} ist gestorben/verschwunden - markiere als DEAD",
                worker.getViewerName());
            manager.markWorkerDead(worker.getUuid());
        }

        if (!toMarkDead.isEmpty()) {
            LOGGER.info("Cleanup: {} Workers als DEAD markiert", toMarkDead.size());
        }
    }
}
