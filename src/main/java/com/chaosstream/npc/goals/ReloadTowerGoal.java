package com.chaosstream.npc.goals;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.ChaosMod;
import com.chaosstream.Tower;
import com.chaosstream.TowerManager;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.npc.stats.XPManager;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumSet;

/**
 * BLACKSMITH-GOAL: Turm-Nachladen
 *
 * Trigger: Turm hat <40% Munition (unter 8)
 * Crafting: 1 Eisen = 2 Munition
 * XP Award: 15 XP pro Reload-Aktion
 *
 * HÖCHSTE PRIORITÄT nachts - ersetzt Kampf für Schmied
 */
public class ReloadTowerGoal extends Goal {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-reload-goal");

    private final CustomWorkerEntity worker;
    private Tower targetTower;

    // Konfiguration
    private static final double RELOAD_RANGE = 3.0;      // Muss innerhalb 3 Blöcke sein
    private static final int RELOAD_COOLDOWN = 20;       // 1 Sekunde zwischen Reloads (schneller!)
    private static final int XP_PER_RELOAD = 15;         // XP vergeben

    // State
    private int reloadCooldown = 0;
    private int updateTicks = 0;
    private static final int UPDATE_INTERVAL = 20;       // Check jede Sekunde

    public ReloadTowerGoal(CustomWorkerEntity worker) {
        this.worker = worker;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        // Performance: Nur alle UPDATE_INTERVAL Ticks prüfen
        if (updateTicks < UPDATE_INTERVAL) {
            updateTicks++;
            return false;
        }
        updateTicks = 0;

        // Cooldown prüfen
        if (reloadCooldown > 0) {
            reloadCooldown--;
            LOGGER.debug("[ReloadGoal] {} - Cooldown aktiv: {}", getWorkerName(), reloadCooldown);
            return false;
        }

        // Haben wir Munition zum Nachladen?
        ResourceManager resourceManager = ResourceManager.getInstance();
        int ammoCount = resourceManager.getResourceCount(ResourceType.AMMO);
        if (ammoCount < ammoPerReload()) {
            LOGGER.debug("[ReloadGoal] {} - Keine Munition verfügbar ({}/{})",
                    getWorkerName(), ammoCount, ammoPerReload());
            return false;
        }

        // Finde Turm der Nachladen braucht
        TowerManager towerManager = ChaosMod.getTowerManager();
        if (towerManager == null) {
            LOGGER.warn("[ReloadGoal] {} - TowerManager ist NULL!", getWorkerName());
            return false;
        }

        // Debug: Zeige alle Türme und deren Munitionsstand
        var allTowers = towerManager.getAllTowers();
        if (allTowers.isEmpty()) {
            LOGGER.debug("[ReloadGoal] {} - Keine Türme vorhanden", getWorkerName());
            return false;
        }

        for (Tower t : allTowers) {
            LOGGER.debug("[ReloadGoal] Turm bei {} - Munition: {}/{} ({}%) - needsReload: {}",
                    t.getPosition(), t.getCurrentAmmo(), t.getMaxAmmo(),
                    (int)(t.getAmmoPercentage() * 100), t.needsReload());
        }

        targetTower = towerManager.getNearestTowerNeedingReload(worker.getBlockPos());

        if (targetTower == null) {
            LOGGER.debug("[ReloadGoal] {} - Kein Turm braucht Nachladen (alle >40%)", getWorkerName());
            return false;
        }

        LOGGER.info("[ReloadGoal] Schmied {} findet Turm bei {} (Munition: {}/{})",
                getWorkerName(), targetTower.getPosition(),
                targetTower.getCurrentAmmo(), targetTower.getMaxAmmo());

        return true;
    }

    @Override
    public boolean shouldContinue() {
        if (targetTower == null) return false;

        // Weiter bis Turm VOLL ist oder keine Munition mehr
        // NICHT needsReload() verwenden - das stoppt bei 40%!
        boolean towerNotFull = targetTower.getCurrentAmmo() < targetTower.getMaxAmmo();
        boolean hasAmmo = ResourceManager.getInstance()
                .getResourceCount(ResourceType.AMMO) >= ammoPerReload();

        if (!towerNotFull) {
            LOGGER.info("[ReloadGoal] {} - Turm ist VOLL ({}/{}), stoppe Nachladen",
                    getWorkerName(), targetTower.getCurrentAmmo(), targetTower.getMaxAmmo());
        }
        if (!hasAmmo) {
            LOGGER.info("[ReloadGoal] {} - Keine Munition mehr, stoppe Nachladen", getWorkerName());
        }

        return towerNotFull && hasAmmo;
    }

    @Override
    public void start() {
        if (targetTower != null) {
            BlockPos towerPos = targetTower.getPosition();
            worker.getNavigation().startMovingTo(
                    towerPos.getX() + 0.5,
                    towerPos.getY(),
                    towerPos.getZ() + 0.5,
                    0.6  // Bewegungsgeschwindigkeit
            );

            LOGGER.info("[ReloadGoal] Schmied {} bewegt sich zu Turm bei {}",
                    getWorkerName(), towerPos);
        }
    }

    @Override
    public void tick() {
        // Death Check
        if (GoalBase.checkAndHandleDeath(worker)) return;

        if (targetTower == null) {
            LOGGER.warn("[ReloadGoal] {} - targetTower ist NULL in tick()!", getWorkerName());
            stop();
            return;
        }

        BlockPos towerPos = targetTower.getPosition();
        double distanceSquared = worker.squaredDistanceTo(
                towerPos.getX() + 0.5,
                towerPos.getY(),
                towerPos.getZ() + 0.5
        );
        double distance = Math.sqrt(distanceSquared);

        // In Reichweite? Nachladen durchführen!
        if (distanceSquared <= RELOAD_RANGE * RELOAD_RANGE) {
            worker.getNavigation().stop();

            // Zum Turm schauen
            worker.getLookControl().lookAt(
                    towerPos.getX() + 0.5,
                    towerPos.getY() + 2.0,
                    towerPos.getZ() + 0.5
            );

            // Nachladen durchführen
            performReload();
        } else {
            // Weiter zum Turm bewegen
            boolean isIdle = worker.getNavigation().isIdle();
            if (isIdle) {
                LOGGER.info("[ReloadGoal] {} - Navigation idle, starte neuen Path zu {} (Distanz: {:.1f})",
                        getWorkerName(), towerPos, distance);
                boolean pathStarted = worker.getNavigation().startMovingTo(
                        towerPos.getX() + 0.5,
                        towerPos.getY(),
                        towerPos.getZ() + 0.5,
                        0.6
                );
                if (!pathStarted) {
                    LOGGER.warn("[ReloadGoal] {} - KONNTE KEINEN PATH STARTEN zu {}!",
                            getWorkerName(), towerPos);
                }
            }
        }
    }

    private void performReload() {
        ResourceManager resourceManager = ResourceManager.getInstance();

        // Munition konsumieren
        if (!resourceManager.consumeResource(ResourceType.AMMO, ammoPerReload())) {
            LOGGER.warn("[ReloadGoal] Munitions-Verbrauch fehlgeschlagen - Nachladen abgebrochen");
            stop();
            return;
        }

        // Tracking für Resource-Flow Overlay
        ResourceFlowTracker.getInstance().recordConsumption(ResourceType.AMMO, ammoPerReload(), "TOWER_RELOAD");

        // Munition zum Turm hinzufügen
        int ammoAdded = targetTower.reload(ammoPerReload());

        LOGGER.info("[ReloadGoal] Schmied {} hat Turm bei {} nachgeladen (+{} Mun, jetzt {}/{})",
                getWorkerName(), targetTower.getPosition(),
                ammoAdded, targetTower.getCurrentAmmo(), targetTower.getMaxAmmo());

        // XP vergeben
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC npcWorker = npcManager.getWorkerByEntityUUID(worker.getUuid());
        if (npcWorker != null) {
            XPManager.getInstance().awardXP(npcWorker.getUuid(), XP_PER_RELOAD, "tower_reload");
        }

        // Visuelle Effekte
        if (worker.getWorld() instanceof ServerWorld serverWorld) {
            BlockPos towerPos = targetTower.getPosition();

            // Crit-Partikel am Turm
            serverWorld.spawnParticles(
                    ParticleTypes.CRIT,
                    towerPos.getX() + 0.5,
                    towerPos.getY() + 3.0,
                    towerPos.getZ() + 0.5,
                    15, 0.3, 0.3, 0.3, 0.1
            );

            // Amboss-Sound
            serverWorld.playSound(
                    null, towerPos,
                    SoundEvents.BLOCK_ANVIL_USE,
                    SoundCategory.BLOCKS,
                    com.chaosstream.util.SoundMix.v(0.6f), 1.2f
            );
        }

        // Turm-State speichern
        TowerManager towerManager = ChaosMod.getTowerManager();
        if (towerManager != null) {
            towerManager.save();
        }

        // Cooldown setzen
        reloadCooldown = RELOAD_COOLDOWN;
    }

    @Override
    public void stop() {
        LOGGER.debug("[ReloadGoal] {} - Goal gestoppt", getWorkerName());
        targetTower = null;
        worker.getNavigation().stop();
        // KRITISCH: Reset alle States um Freeze zu verhindern
        updateTicks = UPDATE_INTERVAL;  // Sofortige Neu-Prüfung erlauben
        reloadCooldown = 0;             // Cooldown zurücksetzen
    }

    private String getWorkerName() {
        return worker.getCustomName() != null
                ? worker.getCustomName().getString()
                : "Unbekannt";
    }

    /** MP8: Munition pro Reload-Aktion (chaos-balance.json) */
    private static int ammoPerReload() {
        return BalanceConfig.get().getInt("costs.tower_reload_ammo");
    }
}
