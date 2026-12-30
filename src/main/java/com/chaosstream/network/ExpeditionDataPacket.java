package com.chaosstream.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server→Client Packet: Daten für den EXPEDITION-Tab im Village Terminal
 * Enthält: gültigen Freiwilligen-Pool (bereits serverseitig gefiltert) + aktive Expeditionen
 */
public class ExpeditionDataPacket {
    public static final Identifier ID = new Identifier("chaosstream", "expedition_data");

    public final List<VolunteerEntry> volunteers;
    public final List<ActiveEntry> active;

    public static class VolunteerEntry {
        public final UUID workerUuid;
        public final String viewerName;
        public final String jobClass;
        public final int level;
        public final int strStat;
        public final int defStat;
        public final int hpStat;

        public VolunteerEntry(UUID workerUuid, String viewerName, String jobClass, int level,
                               int strStat, int defStat, int hpStat) {
            this.workerUuid = workerUuid;
            this.viewerName = viewerName;
            this.jobClass = jobClass;
            this.level = level;
            this.strStat = strStat;
            this.defStat = defStat;
            this.hpStat = hpStat;
        }
    }

    public static class ActiveEntry {
        public final UUID id;
        public final String questName;
        public final List<String> memberNames;
        public final int remainingSeconds;

        public ActiveEntry(UUID id, String questName, List<String> memberNames, int remainingSeconds) {
            this.id = id;
            this.questName = questName;
            this.memberNames = memberNames;
            this.remainingSeconds = remainingSeconds;
        }
    }

    public ExpeditionDataPacket(List<VolunteerEntry> volunteers, List<ActiveEntry> active) {
        this.volunteers = volunteers;
        this.active = active;
    }

    public static ExpeditionDataPacket read(PacketByteBuf buf) {
        int volunteerCount = buf.readVarInt();
        List<VolunteerEntry> volunteers = new ArrayList<>();
        for (int i = 0; i < volunteerCount; i++) {
            UUID workerUuid = buf.readUuid();
            String viewerName = buf.readString();
            String jobClass = buf.readString();
            int level = buf.readVarInt();
            int strStat = buf.readVarInt();
            int defStat = buf.readVarInt();
            int hpStat = buf.readVarInt();
            volunteers.add(new VolunteerEntry(workerUuid, viewerName, jobClass, level, strStat, defStat, hpStat));
        }

        int activeCount = buf.readVarInt();
        List<ActiveEntry> active = new ArrayList<>();
        for (int i = 0; i < activeCount; i++) {
            UUID id = buf.readUuid();
            String questName = buf.readString();
            int memberCount = buf.readVarInt();
            List<String> memberNames = new ArrayList<>();
            for (int j = 0; j < memberCount; j++) {
                memberNames.add(buf.readString());
            }
            int remainingSeconds = buf.readVarInt();
            active.add(new ActiveEntry(id, questName, memberNames, remainingSeconds));
        }

        return new ExpeditionDataPacket(volunteers, active);
    }

    public void write(PacketByteBuf buf) {
        buf.writeVarInt(volunteers.size());
        for (VolunteerEntry v : volunteers) {
            buf.writeUuid(v.workerUuid);
            buf.writeString(v.viewerName);
            buf.writeString(v.jobClass);
            buf.writeVarInt(v.level);
            buf.writeVarInt(v.strStat);
            buf.writeVarInt(v.defStat);
            buf.writeVarInt(v.hpStat);
        }

        buf.writeVarInt(active.size());
        for (ActiveEntry a : active) {
            buf.writeUuid(a.id);
            buf.writeString(a.questName);
            buf.writeVarInt(a.memberNames.size());
            for (String name : a.memberNames) {
                buf.writeString(name);
            }
            buf.writeVarInt(a.remainingSeconds);
        }
    }
}
