package com.chaosstream.npc.expedition;

import java.util.List;
import java.util.UUID;

/**
 * Eine laufende Expedition. Timestamps sind Unix-Millisekunden (nicht Ticks),
 * damit sie einen Server-Neustart unverändert überstehen (spec.md Abschnitt 8).
 */
public class ActiveExpedition {
    private final UUID id;
    private final List<UUID> memberUuids;
    private final ExpeditionQuest quest;
    private final long startedAt;
    private final long endsAt;
    private long nextUpdateAt;
    private int updatesSent;

    public ActiveExpedition(UUID id, List<UUID> memberUuids, ExpeditionQuest quest,
                             long startedAt, long endsAt, long nextUpdateAt, int updatesSent) {
        this.id = id;
        this.memberUuids = memberUuids;
        this.quest = quest;
        this.startedAt = startedAt;
        this.endsAt = endsAt;
        this.nextUpdateAt = nextUpdateAt;
        this.updatesSent = updatesSent;
    }

    public UUID getId() {
        return id;
    }

    public List<UUID> getMemberUuids() {
        return memberUuids;
    }

    public int getPartySize() {
        return memberUuids.size();
    }

    public ExpeditionQuest getQuest() {
        return quest;
    }

    public long getStartedAt() {
        return startedAt;
    }

    public long getEndsAt() {
        return endsAt;
    }

    public boolean isDue(long now) {
        return now >= endsAt;
    }

    public long getNextUpdateAt() {
        return nextUpdateAt;
    }

    public void setNextUpdateAt(long nextUpdateAt) {
        this.nextUpdateAt = nextUpdateAt;
    }

    public int getUpdatesSent() {
        return updatesSent;
    }

    public void incrementUpdatesSent() {
        this.updatesSent++;
    }
}
