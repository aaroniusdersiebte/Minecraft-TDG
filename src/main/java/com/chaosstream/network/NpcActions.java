package com.chaosstream.network;

import com.chaosstream.*;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.chaosstream.npc.FollowerManager;
import com.chaosstream.npc.stats.NPCStat;
import net.minecraft.entity.LivingEntity;
import java.util.*;

/** NPC-bezogene Pakete: Detail-Screen, Follower, Patrouille. */
final class NpcActions {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");

    /**
     * Verarbeitet Patrol-Command aus dem MAP-Tab (Klick auf Zielpunkt)
     */
    static void handlePatrolCommand(ServerPlayerEntity player, PatrolCommandPacket packet) {
        try {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByUUID(packet.workerUUID);
            if (worker == null || worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                return;
            }
            worker.setPatrolTarget(packet.target);
            LOGGER.debug("Patrol-Ziel gesetzt für {}: {}", worker.getViewerName(), packet.target);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Verarbeiten des Patrol-Commands von {}", player.getName().getString(), e);
        }
    }

    /**
     * Verarbeitet Follow/Unfollow-Request aus GUI
     */
    static void handleFollowNPCPacket(ServerPlayerEntity player, FollowNPCPacket packet) {
        try {
            NPCManager npcManager = NPCManager.getInstance();
            FollowerManager followerManager = FollowerManager.getInstance();

            // Worker finden
            WorkerNPC worker = npcManager.getWorkerByUUID(packet.workerUUID);
            if (worker == null) {
                LOGGER.warn("Follow-Request für unbekannten Worker: {}", packet.workerUUID);
                return;
            }

            if (packet.follow) {
                // Follow-Request
                boolean success = followerManager.assignFollower(player, worker.getUuid());
                if (success) {
                    LOGGER.info("Follower zugewiesen via GUI: {} → {}",
                        worker.getViewerName(), player.getName().getString());
                }
            } else {
                // Unfollow-Request
                followerManager.unassignFollower(worker.getUuid(), true);
                LOGGER.info("Follower entfernt via GUI: {} → {}",
                    worker.getViewerName(), player.getName().getString());
            }

            // Economy-Daten aktualisieren (UI refresh)
            EconomySync.sendEconomyDataToClient(player);

        } catch (Exception e) {
            LOGGER.error("Fehler bei Follow-Request für Worker {}", packet.workerUUID, e);
        }
    }

    /**
     * Sendet Follower-Modus + Follower-Liste an einen Spieler (für HUD)
     */
    public static void sendFollowerModeToClient(ServerPlayerEntity player, boolean isAggressive, List<FollowerModePacket.FollowerInfo> followers) {
        FollowerModePacket packet = new FollowerModePacket(isAggressive, followers);
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        packet.write(buf);

        ServerPlayNetworking.send(player, FollowerModePacket.ID, buf);
        LOGGER.debug("Follower-Modus gesendet an {}: {} ({} Follower)",
            player.getName().getString(), isAggressive ? "AGGRESSIVE" : "DEFENSIVE", followers.size());
    }

    /**
     * Sendet NPC-Detail-Screen-Daten an Client
     * Wird aufgerufen wenn Spieler auf NPC rechtsklickt
     */
    public static void sendOpenNPCScreenPacket(ServerPlayerEntity player, WorkerNPC worker) {
        try {
            NPCManager npcManager = NPCManager.getInstance();

            // HP aus Entity holen
            int currentHP = 20;
            int maxHP = 20;
            LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity != null) {
                currentHP = (int) entity.getHealth();
                maxHP = (int) entity.getMaxHealth();
            }

            // Stats sammeln
            Map<NPCStat, Integer> stats = new EnumMap<>(NPCStat.class);
            if (worker.getStats() != null) {
                for (NPCStat stat : NPCStat.values()) {
                    stats.put(stat, worker.getStats().getStat(stat));
                }
            }

            // Inventar (nur bei Follower befüllt)
            Map<ResourceType, Integer> inventory = new EnumMap<>(ResourceType.class);
            if (worker.isFollowing() && worker.getFollowerInventory() != null) {
                inventory.putAll(worker.getFollowerInventory());
            }

            // Cooldown-Ende berechnen
            long cooldownEndMs = 0;
            ClassChangeManager ccm = ClassChangeManager.getInstance();
            if (!ccm.canChangeClass(worker.getViewerName())) {
                // Holen wir das Cooldown-Ende direkt aus der Map (leider nicht public, daher Workaround)
                // Für jetzt: 0 = kein Cooldown sichtbar (kann später verbessert werden)
                cooldownEndMs = System.currentTimeMillis() + 10 * 60 * 1000; // 10 Minuten Cooldown
            }

            // Packet erstellen
            OpenNPCScreenPacket packet = new OpenNPCScreenPacket(
                    worker.getUuid(),
                    worker.getViewerName(),
                    worker.getNpcClass().name(),
                    worker.getLevel(),
                    worker.getXP(),
                    worker.getXPForNextLevel(),
                    currentHP,
                    maxHP,
                    worker.getKills(),
                    worker.getDamageDealt(),
                    worker.isFollowing(),
                    worker.getFollowerOf(),
                    stats,
                    inventory,
                    cooldownEndMs
            );

            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
            packet.write(buf);
            ServerPlayNetworking.send(player, OpenNPCScreenPacket.ID, buf);

            LOGGER.debug("NPC-Detail-Screen gesendet an {} für Worker {}",
                    player.getName().getString(), worker.getViewerName());

        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden des NPC-Detail-Screens", e);
        }
    }

    /**
     * Verarbeitet NPC-Aktionen aus dem Detail-Screen
     */
    static void handleNPCActionPacket(ServerPlayerEntity player, NPCActionPacket packet) {
        try {
            NPCManager npcManager = NPCManager.getInstance();
            FollowerManager followerManager = FollowerManager.getInstance();

            WorkerNPC worker = npcManager.getWorkerByUUID(packet.workerUUID);
            if (worker == null) {
                LOGGER.warn("NPC-Action für unbekannten Worker: {}", packet.workerUUID);
                return;
            }

            switch (packet.action) {
                case FOLLOW -> {
                    boolean success = followerManager.assignFollower(player, worker.getUuid());
                    if (success) {
                        LOGGER.info("Follower zugewiesen via NPC-Screen: {} → {}",
                                worker.getViewerName(), player.getName().getString());
                    }
                }

                case UNFOLLOW -> {
                    followerManager.unassignFollower(worker.getUuid(), true);
                    LOGGER.info("Follower entfernt via NPC-Screen: {}",
                            worker.getViewerName());
                }

                case RESET_AI -> {
                    com.chaosstream.npc.entity.CustomWorkerEntity entity =
                            npcManager.getEntityByWorkerUUID(worker.getUuid());
                    if (entity != null) {
                        npcManager.safeResetAI(entity, worker.getNpcClass());
                        player.sendMessage(net.minecraft.text.Text.literal(
                                "§aAI zurückgesetzt für " + worker.getViewerName()), false);
                        LOGGER.info("AI Reset via NPC-Screen: {}", worker.getViewerName());
                    }
                }

                case CHANGE_CLASS -> {
                    if (packet.targetClass == null) {
                        LOGGER.warn("CHANGE_CLASS ohne targetClass!");
                        return;
                    }

                    // KEIN Cooldown für Admin-Aktionen via GUI
                    boolean success = npcManager.setNPCClass(worker.getViewerName(), packet.targetClass);
                    if (success) {
                        player.sendMessage(net.minecraft.text.Text.literal(
                                "§aKlasse gewechselt zu " + worker.getNpcClass().getDisplayName()), false);
                    } else {
                        player.sendMessage(net.minecraft.text.Text.literal(
                                "§cKlassenwechsel fehlgeschlagen!"), false);
                    }
                }

                case HEAL_NPC -> {
                    // Hole Entity
                    var entity = npcManager.getEntityByWorkerUUID(worker.getUuid());
                    if (entity == null || !entity.isAlive()) {
                        player.sendMessage(net.minecraft.text.Text.literal("§cNPC nicht gefunden!"), false);
                        return;
                    }

                    // Prüfe ob NPC Heilung braucht
                    if (entity.getHealth() >= entity.getMaxHealth()) {
                        player.sendMessage(net.minecraft.text.Text.literal("§eNPC hat volle HP!"), false);
                        return;
                    }

                    // Suche gebratenes Fleisch im Spieler-Inventar
                    net.minecraft.item.ItemStack cookedMeat = EconomySync.findCookedMeat(player);
                    if (cookedMeat == null || cookedMeat.isEmpty()) {
                        player.sendMessage(net.minecraft.text.Text.literal("§cKein gebratenes Fleisch im Inventar!"), false);
                        return;
                    }

                    // Heile NPC um 4 HP
                    float newHealth = Math.min(entity.getHealth() + 4.0f, entity.getMaxHealth());
                    entity.setHealth(newHealth);

                    // Entferne 1 Fleisch
                    cookedMeat.decrement(1);

                    // Feedback
                    player.sendMessage(net.minecraft.text.Text.literal(
                            "§a" + worker.getViewerName() + " wurde geheilt! (+4 HP)"), false);
                    LOGGER.info("NPC {} geheilt via GUI (HP: {}/{})",
                            worker.getViewerName(), (int) newHealth, (int) entity.getMaxHealth());
                }
            }

            // Aktualisiertes Packet senden (UI refresh)
            worker = npcManager.getWorkerByUUID(packet.workerUUID);  // Neu laden
            if (worker != null) {
                sendOpenNPCScreenPacket(player, worker);
            }

        } catch (Exception e) {
            LOGGER.error("Fehler bei NPC-Action für Worker {}", packet.workerUUID, e);
        }
    }
}
