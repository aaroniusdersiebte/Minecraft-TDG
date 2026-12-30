package com.chaosstream.cards;

import com.chaosstream.config.BalanceConfig;

import java.util.EnumMap;
import java.util.Map;

/**
 * MG9: aktuell wirksame Summe aller Karten-Stapel. Bewusst ohne Abhängigkeiten, damit Tower, Wellen,
 * Wirtschaft und Kern nur lesen; ohne Karten ist alles neutral. Gesetzt vom {@link UpgradeCardManager}.
 */
public final class CardEffects {
    /** Grenzen der Gesamt-Faktoren, damit gestapelte Karten spielbar bleiben. */
    private static final double MIN_FACTOR = 0.5;
    private static final double MAX_FACTOR = 2.0;

    private static volatile Map<CardEffect, Double> sums = Map.of();

    private CardEffects() {
    }

    static void apply(Map<String, Integer> stacks, BalanceConfig config) {
        Map<CardEffect, Double> result = new EnumMap<>(CardEffect.class);
        stacks.forEach((id, count) -> {
            UpgradeCard card = UpgradeCard.byId(id);
            if (card == null) return;
            result.merge(card.bonus(), card.bonusValue(config) * count, Double::sum);
            result.merge(card.malus(), card.malusValue(config) * count, Double::sum);
        });
        sums = result;
    }

    public static void reset() {
        sums = Map.of();
    }

    /** @return Multiplikator (1.0 = ohne Wirkung) */
    public static double factor(CardEffect effect) {
        return Math.max(MIN_FACTOR, Math.min(MAX_FACTOR, 1.0 + sums.getOrDefault(effect, 0.0)));
    }

    /** @return ganzzahliger Zuschlag (0 = ohne Wirkung) */
    public static int flat(CardEffect effect) {
        return (int) Math.round(sums.getOrDefault(effect, 0.0));
    }
}
