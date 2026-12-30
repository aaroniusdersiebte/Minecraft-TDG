package com.chaosstream.cards;

import com.chaosstream.config.BalanceConfig;

import java.util.Locale;

/**
 * MG9: Upgrade-Karten - jede hat einen Vorteil und einen Nachteil. Die Beträge stehen in
 * chaos-balance.json unter {@code cards.<id>.bonus / .malus} (immer positiv, die Richtung steht hier).
 */
public enum UpgradeCard {
    FLAME_TOWERS("Brandtürme", CardEffect.TOWER_FIRE, 1, CardEffect.CREEPER_SPEED, 1),
    SHARPSHOOTERS("Scharfschützen", CardEffect.TOWER_RANGE, 1, CardEffect.TOWER_COOLDOWN, 1),
    RAPID_FIRE("Schnellfeuer", CardEffect.TOWER_COOLDOWN, -1, CardEffect.TOWER_DAMAGE, -1),
    HEAVY_AMMO("Schwere Geschosse", CardEffect.TOWER_DAMAGE, 1, CardEffect.TOWER_COOLDOWN, 1),
    GOLD_RUSH("Goldrausch", CardEffect.RESOURCE_YIELD, 1, CardEffect.WAVE_MOBS, 1),
    FORTRESS("Festungskern", CardEffect.CORE_MAX_HP, 1, CardEffect.RESOURCE_YIELD, -1),
    STEEL_CORE("Stahlkern", CardEffect.CORE_DAMAGE_TAKEN, -1, CardEffect.MOB_HEALTH, 1),
    LEAD_BOOTS("Bleistiefel", CardEffect.MOB_SPEED, -1, CardEffect.MOB_HEALTH, 1),
    THIN_SKIN("Dünne Haut", CardEffect.MOB_HEALTH, -1, CardEffect.WAVE_MOBS, 1),
    POWDER_BAN("Pulververbot", CardEffect.CREEPER_QUOTA, -1, CardEffect.MOB_SPEED, 1),
    MORNING_BLESSING("Morgensegen", CardEffect.CORE_DAWN_HEAL, 1, CardEffect.CORE_DAMAGE_TAKEN, 1);

    private final String title;
    private final CardEffect bonus;
    private final int bonusSign;
    private final CardEffect malus;
    private final int malusSign;

    UpgradeCard(String title, CardEffect bonus, int bonusSign, CardEffect malus, int malusSign) {
        this.title = title;
        this.bonus = bonus;
        this.bonusSign = bonusSign;
        this.malus = malus;
        this.malusSign = malusSign;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String title() {
        return title;
    }

    public CardEffect bonus() {
        return bonus;
    }

    public CardEffect malus() {
        return malus;
    }

    /** @return Betrag des Vorteils mit Vorzeichen (ein Stapel) */
    public double bonusValue(BalanceConfig config) {
        return bonusSign * config.getDouble("cards." + id() + ".bonus");
    }

    public double malusValue(BalanceConfig config) {
        return malusSign * config.getDouble("cards." + id() + ".malus");
    }

    public String bonusText(BalanceConfig config) {
        return bonus.describe(bonusValue(config));
    }

    public String malusText(BalanceConfig config) {
        return malus.describe(malusValue(config));
    }

    /** @return Karte zur ID oder null */
    public static UpgradeCard byId(String id) {
        for (UpgradeCard card : values()) {
            if (card.id().equals(id)) return card;
        }
        return null;
    }
}
