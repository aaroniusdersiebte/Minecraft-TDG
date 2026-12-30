package com.chaosstream.cards;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** MG9: gespeicherter Stand - gewonnene Stapel und die laufende Abstimmung. */
public final class CardState {
    static final int OFFER_SIZE = 3;

    /** Karten-ID → Anzahl gewonnener Stapel */
    Map<String, Integer> stacks = new LinkedHashMap<>();
    long roundId;
    boolean open;
    long remainingMs;
    List<String> offer = new ArrayList<>();
    /** Zuschauer-Schlüssel (klein) → Wahl 1..3 */
    Map<String, Integer> votes = new LinkedHashMap<>();
    String lastWinner;

    /** @return false, wenn keine Karte mehr stapelbar ist */
    boolean startRound(long id, long durationMs, int maxStacks, Random random) {
        List<String> eligible = new ArrayList<>();
        for (UpgradeCard card : UpgradeCard.values()) {
            if (stacks.getOrDefault(card.id(), 0) < maxStacks) eligible.add(card.id());
        }
        if (eligible.isEmpty()) return false;
        Collections.shuffle(eligible, random);
        offer = new ArrayList<>(eligible.subList(0, Math.min(OFFER_SIZE, eligible.size())));
        votes = new LinkedHashMap<>();
        roundId = id;
        remainingMs = durationMs;
        lastWinner = null;
        open = true;
        return true;
    }

    /** Eine Stimme je Zuschauer, die letzte zählt. @param choice 1..Anzahl Karten */
    boolean vote(String voter, int choice) {
        if (!open || voter == null || voter.isBlank() || choice < 1 || choice > offer.size()) return false;
        votes.put(voter.toLowerCase(Locale.ROOT), choice);
        return true;
    }

    int[] tally() {
        int[] result = new int[offer.size()];
        for (int choice : votes.values()) {
            if (choice >= 1 && choice <= result.length) result[choice - 1]++;
        }
        return result;
    }

    /** Beendet die Runde: meiste Stimmen, bei Gleichstand (auch 0:0:0) Zufall. */
    UpgradeCard resolve(Random random) {
        if (!open) return null;
        open = false;
        remainingMs = 0;
        int[] tally = tally();
        int best = 0;
        List<Integer> leaders = new ArrayList<>();
        for (int i = 0; i < tally.length; i++) {
            if (tally[i] > best) {
                best = tally[i];
                leaders.clear();
            }
            if (tally[i] == best) leaders.add(i);
        }
        if (leaders.isEmpty()) return null;
        UpgradeCard winner = UpgradeCard.byId(offer.get(leaders.get(random.nextInt(leaders.size()))));
        if (winner != null) {
            stacks.merge(winner.id(), 1, Integer::sum);
            lastWinner = winner.id();
        }
        return winner;
    }

    void clear() {
        stacks.clear();
        offer.clear();
        votes.clear();
        open = false;
        remainingMs = 0;
        lastWinner = null;
    }
}
