package com.chaosstream.npc;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.entity.passive.VillagerEntity; // Behalten für Cleanup alter Entities
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;

/** Entfernt Worker-Entities bei Server-Stop, Disconnect und Server-Start. */
final class NpcCleanup {
    private static final Logger LOGGER = LoggerFactory.getLogger("NPCManager");

    private final NPCManager manager;

    NpcCleanup(NPCManager manager) {
        this.manager = manager;
    }

    /**
     * Entfernt ALLE CustomWorkerEntity-Entities aus der Welt
     * Worker-Daten (Level, XP, Stats) bleiben in den Maps erhalten!
     * Wird beim Server-Stop und Player-Disconnect aufgerufen
     */
    void despawnAllWorkers(MinecraftServer server) {
        LOGGER.info("Führe 'despawnAllWorkers' aus - Entferne alle NPC-Entities...");

        if (server == null) return;

        int removedCount = 0;

        // Iteriere über alle Welten (Overworld, Nether, End)
        for (ServerWorld world : server.getWorlds()) {
            List<CustomWorkerEntity> toRemove = new ArrayList<>();

            // Sammle Entities (um ConcurrentModificationException zu vermeiden)
            for (net.minecraft.entity.Entity entity : world.iterateEntities()) {
                if (entity instanceof CustomWorkerEntity) {
                    toRemove.add((CustomWorkerEntity) entity);
                }
            }

            // Entferne sie
            for (CustomWorkerEntity worker : toRemove) {
                worker.discard();
                removedCount++;
            }
        }

        // Setze alle Worker auf INACTIVE (Entities sind weg, aber Daten bleiben!)
        for (WorkerNPC worker : manager.workers.values()) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE) {
                worker.setState(WorkerNPC.WorkerState.INACTIVE);
            }
            worker.setEntityUUID(null);  // Entity-Referenz entfernen
        }

        // Nur entities Map leeren (die Entities existieren nicht mehr)
        manager.entities.clear();
        manager.entityToWorkerUUID.clear();

        // Permadeath-Tracking resetten (nächster Stream = frischer Start)
        manager.joinedViewersThisStream.clear();
        WorkerSpawnQueue.getInstance().clear();

        // WICHTIG: workers und viewerToUUID NICHT leeren!
        // So bleiben Level, XP, Stats erhalten und Worker können reaktiviert werden.

        LOGGER.info("despawnAllWorkers abgeschlossen: {} Entities entfernt, {} Worker auf INACTIVE gesetzt",
            removedCount, manager.workers.size());
    }

    /**
     * Entfernt alle verwaisten Villager-Entities beim Server-Start
     * (Villager die nicht zu einem ACTIVE Worker gehören)
     */
    void cleanupOrphanedWorkers(ServerWorld world) {
        LOGGER.info("Cleanup: Entferne verwaiste Worker-Entities...");

        int removed = 0;
        java.util.List<CustomWorkerEntity> toRemove = new java.util.ArrayList<>();

        // Durchsuche alle CustomWorkerEntity-Entities in der Welt
        for (net.minecraft.entity.Entity entity : world.iterateEntities()) {
            if (entity instanceof CustomWorkerEntity worker) {
                // Check: Hat der Worker einen Custom-Namen?
                if (worker.getCustomName() == null) {
                    continue; // Sollte nicht vorkommen, aber Safety-Check
                }

                String customName = worker.getCustomName().getString();

                // Check 1: Gehört dieser Worker zu einem ACTIVE Worker via Entity-UUID?
                WorkerNPC npc = manager.getWorkerByEntityUUID(worker.getUuid());

                // Check 2: Extrahiere Viewer-Namen aus Custom-Namen (kann Farb-Codes enthalten)
                // Format: "§x[Klasse] §fViewerName"
                String viewerName = extractViewerNameFromCustomName(customName);
                WorkerNPC npcByName = viewerName != null ? manager.getWorkerByViewerName(viewerName) : null;

                // Entferne wenn:
                // - Kein Worker via UUID gefunden ODER Worker ist nicht ACTIVE
                // - UND (kein Worker via Name gefunden ODER Worker ist nicht ACTIVE)
                boolean shouldRemove = false;

                if (npc != null && npc.getState() == WorkerNPC.WorkerState.ACTIVE) {
                    // Worker ist via UUID aktiv - behalten!
                    shouldRemove = false;
                } else if (npcByName != null && npcByName.getState() == WorkerNPC.WorkerState.ACTIVE) {
                    // Worker ist via Name aktiv, aber UUID stimmt nicht - trotzdem entfernen (verwaist)
                    LOGGER.warn("CustomWorkerEntity {} hat falschen UUID-Link (erwartet: {}, ist: {})",
                        customName, npcByName.getEntityUUID(), worker.getUuid());
                    shouldRemove = true;
                } else {
                    // Kein aktiver Worker gefunden - entfernen
                    shouldRemove = true;
                }

                if (shouldRemove) {
                    toRemove.add(worker);
                }
            }
            // CLEAN START: Entferne alte VillagerEntity-Workers (Migration)
            else if (entity instanceof VillagerEntity villager && villager.getCustomName() != null) {
                LOGGER.warn("Entferne alte VillagerEntity (Migration): {}", villager.getCustomName().getString());
                villager.discard();
                removed++;
            }
        }

        // Entferne alle verwaisten Worker
        for (CustomWorkerEntity worker : toRemove) {
            String name = worker.getCustomName() != null
                ? worker.getCustomName().getString()
                : "Unnamed";
            LOGGER.info("Entferne verwaisten Worker: {} (UUID: {})", name, worker.getUuid());
            worker.discard(); // Entfernt die Entity aus der Welt
            removed++;
        }

        LOGGER.info("Cleanup abgeschlossen: {} verwaiste Worker entfernt", removed);
    }

    /**
     * Extrahiert Viewer-Namen aus Custom-Namen
     * Format: "§x[ViewerName] (Klasse)" oder "[ViewerName] (Klasse)"
     */
    private String extractViewerNameFromCustomName(String customName) {
        if (customName == null) return null;

        // Entferne Farb-Codes (§x)
        String cleanName = customName.replaceAll("§.", "");

        // Extrahiere Namen vor " (" oder vor Klammer
        int bracketIndex = cleanName.indexOf(" (");
        if (bracketIndex > 0) {
            return cleanName.substring(0, bracketIndex).trim();
        }

        // Fallback: Gesamter Name
        return cleanName.trim();
    }
}
