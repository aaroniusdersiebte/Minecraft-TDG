package com.chaosstream.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 4: Serialisierung der Expeditions-Packets (spec.md Abschnitt 3).
 */
public class ExpeditionPacketTest {

    @Test
    public void testSendExpeditionPacketRoundTrip() {
        List<UUID> uuids = List.of(UUID.randomUUID(), UUID.randomUUID());
        SendExpeditionPacket original = new SendExpeditionPacket(uuids, "MINE");

        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        original.write(buf);
        SendExpeditionPacket decoded = SendExpeditionPacket.read(buf);

        assertEquals(uuids, decoded.workerUuids);
        assertEquals("MINE", decoded.questName);
    }

    @Test
    public void testSendExpeditionPacketRoundTripEmptyMembers() {
        SendExpeditionPacket original = new SendExpeditionPacket(List.of(), "DEPTHS");

        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        original.write(buf);
        SendExpeditionPacket decoded = SendExpeditionPacket.read(buf);

        assertTrue(decoded.workerUuids.isEmpty());
        assertEquals("DEPTHS", decoded.questName);
    }

    @Test
    public void testExpeditionDataPacketRoundTrip() {
        UUID workerUuid = UUID.randomUUID();
        ExpeditionDataPacket.VolunteerEntry volunteer =
            new ExpeditionDataPacket.VolunteerEntry(workerUuid, "Alice", "Stein-Sammler", 3, 5, 2, 10);

        UUID expeditionId = UUID.randomUUID();
        ExpeditionDataPacket.ActiveEntry active =
            new ExpeditionDataPacket.ActiveEntry(expeditionId, "RUINS", List.of("Bob", "Carol"), 120);

        ExpeditionDataPacket original = new ExpeditionDataPacket(List.of(volunteer), List.of(active));

        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        original.write(buf);
        ExpeditionDataPacket decoded = ExpeditionDataPacket.read(buf);

        assertEquals(1, decoded.volunteers.size());
        ExpeditionDataPacket.VolunteerEntry decodedVolunteer = decoded.volunteers.get(0);
        assertEquals(workerUuid, decodedVolunteer.workerUuid);
        assertEquals("Alice", decodedVolunteer.viewerName);
        assertEquals("Stein-Sammler", decodedVolunteer.jobClass);
        assertEquals(3, decodedVolunteer.level);
        assertEquals(5, decodedVolunteer.strStat);
        assertEquals(2, decodedVolunteer.defStat);
        assertEquals(10, decodedVolunteer.hpStat);

        assertEquals(1, decoded.active.size());
        ExpeditionDataPacket.ActiveEntry decodedActive = decoded.active.get(0);
        assertEquals(expeditionId, decodedActive.id);
        assertEquals("RUINS", decodedActive.questName);
        assertEquals(List.of("Bob", "Carol"), decodedActive.memberNames);
        assertEquals(120, decodedActive.remainingSeconds);
    }

    @Test
    public void testExpeditionDataPacketRoundTripEmpty() {
        ExpeditionDataPacket original = new ExpeditionDataPacket(List.of(), List.of());

        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        original.write(buf);
        ExpeditionDataPacket decoded = ExpeditionDataPacket.read(buf);

        assertTrue(decoded.volunteers.isEmpty());
        assertTrue(decoded.active.isEmpty());
    }
}
