package com.chaosstream.trap;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** MG11: eine Stimme je Zuschauer (die letzte zählt). */
public final class TrapVotes {
    private final Map<String, TrapSector> votes = new HashMap<>();

    public void vote(String viewer, TrapSector sector) {
        votes.put(viewer.toLowerCase(Locale.ROOT), sector);
    }

    public int count(TrapSector sector) {
        return (int) votes.values().stream().filter(v -> v == sector).count();
    }

    /** @return Sektor mit den meisten Stimmen; bei Gleichstand bleibt {@code current}. Ohne Stimmen {@code current}. */
    public TrapSector leader(TrapSector current) {
        TrapSector best = current;
        int bestCount = current == null ? 0 : count(current);
        for (TrapSector sector : TrapSector.values()) {
            int count = count(sector);
            if (count > bestCount) {
                best = sector;
                bestCount = count;
            }
        }
        return best;
    }

    public void clear() {
        votes.clear();
    }
}
