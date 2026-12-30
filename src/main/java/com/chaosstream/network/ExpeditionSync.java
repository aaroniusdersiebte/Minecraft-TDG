package com.chaosstream.network;

import com.chaosstream.*;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.chaosstream.npc.stats.NPCStat;
import java.util.*;

/** EXPEDITION-Tab: Daten senden und Expedition starten. */
final class ExpeditionSync {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-network");

    /**
     * Sendet Freiwilligen-Pool + aktive Expeditionen an Client (EXPEDITION-Tab)
     * Ungültige/veraltete Freiwillige (kein aktiver NPC, bereits unterwegs) werden hier gefiltert.
     */
    public static void sendExpeditionDataToClient(ServerPlayerEntity player) {
        try {
            com.chaosstream.npc.expedition.ExpeditionManager expeditionManager =
                com.chaosstream.npc.expedition.ExpeditionManager.getInstance();
            NPCManager npcManager = NPCManager.getInstance();

            List<ExpeditionDataPacket.VolunteerEntry> volunteers = new ArrayList<>();
            for (com.chaosstream.npc.expedition.ExpeditionVolunteer volunteer : expeditionManager.getVolunteers()) {
                WorkerNPC worker = npcManager.getWorkerByUUID(volunteer.workerUuid());
                if (worker == null || worker.getState() != WorkerNPC.WorkerState.ACTIVE || worker.isOnExpedition()) {
                    continue;
                }
                volunteers.add(new ExpeditionDataPacket.VolunteerEntry(
                    worker.getUuid(),
                    worker.getViewerName(),
                    worker.getNpcClass().getDisplayName(),
                    worker.getLevel(),
                    worker.getStats().getStat(NPCStat.STRENGTH),
                    worker.getStats().getStat(NPCStat.DEFENSE),
                    worker.getStats().getStat(NPCStat.VITALITY)
                ));
            }

            long now = System.currentTimeMillis();
            List<ExpeditionDataPacket.ActiveEntry> active = new ArrayList<>();
            for (com.chaosstream.npc.expedition.ActiveExpedition expedition : expeditionManager.getActiveExpeditions()) {
                List<String> memberNames = new ArrayList<>();
                for (UUID memberUuid : expedition.getMemberUuids()) {
                    WorkerNPC member = npcManager.getWorkerByUUID(memberUuid);
                    memberNames.add(member != null ? member.getViewerName() : "?");
                }
                int remainingSeconds = (int) Math.max(0, (expedition.getEndsAt() - now) / 1000);
                active.add(new ExpeditionDataPacket.ActiveEntry(
                    expedition.getId(), expedition.getQuest().name(), memberNames, remainingSeconds));
            }

            ExpeditionDataPacket packet = new ExpeditionDataPacket(volunteers, active);
            PacketByteBuf packetBuf = new PacketByteBuf(Unpooled.buffer());
            packet.write(packetBuf);
            ServerPlayNetworking.send(player, ExpeditionDataPacket.ID, packetBuf);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Senden der Expeditions-Daten an {}", player.getName().getString(), e);
        }
    }

    /**
     * Verarbeitet Expeditions-Start aus dem EXPEDITION-Tab. Server validiert erneut (spec.md
     * Abschnitt 3) über {@link com.chaosstream.npc.expedition.ExpeditionManager#startExpedition}.
     */
    static void handleSendExpedition(ServerPlayerEntity player, SendExpeditionPacket packet) {
        try {
            NPCManager npcManager = NPCManager.getInstance();
            List<WorkerNPC> members = new ArrayList<>();
            for (UUID uuid : packet.workerUuids) {
                WorkerNPC worker = npcManager.getWorkerByUUID(uuid);
                if (worker != null) {
                    members.add(worker);
                }
            }

            com.chaosstream.npc.expedition.ExpeditionQuest quest;
            try {
                quest = com.chaosstream.npc.expedition.ExpeditionQuest.valueOf(packet.questName);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("Unbekannte Expeditions-Quest von {}: {}", player.getName().getString(), packet.questName);
                return;
            }

            Optional<com.chaosstream.npc.expedition.ActiveExpedition> started =
                com.chaosstream.npc.expedition.ExpeditionManager.getInstance()
                    .startExpedition(members, quest, System.currentTimeMillis());

            if (started.isPresent()) {
                player.sendMessage(net.minecraft.text.Text.literal(
                    "§a✓ Expedition gestartet: " + quest.getDisplayName() + " (" + started.get().getPartySize() + " Mitglieder)"), false);
            } else {
                player.sendMessage(net.minecraft.text.Text.literal(
                    "§cExpedition konnte nicht gestartet werden (NPCs nicht verfügbar)"), false);
            }

            sendExpeditionDataToClient(player);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Verarbeiten des Expeditions-Starts von {}", player.getName().getString(), e);
        }
    }
}
