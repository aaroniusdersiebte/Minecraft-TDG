package com.chaosstream;

import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.text.Text;

import java.util.Random;

/**
 * Elite-Affixe für Wave-Mobs: zufällige Modifikatoren die Varianz ins Kampfgeschehen bringen,
 * ohne zusätzliche Tick-Kosten (nur Attribute/Effekte/Events beim Spawn bzw. beim Tod).
 *
 * Affix-Chance skaliert mit Chaos-Level (siehe {@link #rollChance(int)}), max. 1 Affix pro Mob.
 */
public enum MobAffix {
    /**
     * Blitzschnell: deutlich schneller, aber weniger HP (Glaskanone).
     */
    SWIFT("§b[Blitzschnell]") {
        @Override
        public void apply(MobEntity mob) {
            mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 1, false, false));
            scaleMaxHealth(mob, 0.75);
        }
    },
    /**
     * Panzer: mehr Rüstung/Resistenz, dafür langsamer.
     */
    ARMORED("§7[Panzer]") {
        @Override
        public void apply(MobEntity mob) {
            mob.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, Integer.MAX_VALUE, 0, false, false));
            mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, Integer.MAX_VALUE, 0, false, false));
            scaleMaxHealth(mob, 1.3);
        }
    },
    /**
     * Explosiv: explodiert beim Tod (nur Entity-Schaden, kein Terrain-Schaden).
     * Wird über MobAffixManager beim AFTER_DEATH-Event ausgelöst.
     */
    EXPLOSIVE("§6[Explosiv]") {
        @Override
        public void apply(MobEntity mob) {
            // Keine Spawn-Effekte - wirkt erst beim Tod (siehe MobAffixManager)
        }
    },
    /**
     * Vampirisch: regeneriert kontinuierlich HP.
     */
    VAMPIRIC("§4[Vampirisch]") {
        @Override
        public void apply(MobEntity mob) {
            mob.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, Integer.MAX_VALUE, 1, false, false));
        }
    },
    /**
     * Schattenhaft: unsichtbar bis zum ersten Angriff (via Damage-Event in MobAffixManager entfernt).
     */
    SHADOWY("§8[Schattenhaft]") {
        @Override
        public void apply(MobEntity mob) {
            mob.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, Integer.MAX_VALUE, 0, false, false));
        }
    };

    private final String namePrefix;

    MobAffix(String namePrefix) {
        this.namePrefix = namePrefix;
    }

    public abstract void apply(MobEntity mob);

    public String getNamePrefix() {
        return namePrefix;
    }

    private static void scaleMaxHealth(MobEntity mob, double factor) {
        var attr = mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (attr != null) {
            attr.setBaseValue(attr.getBaseValue() * factor);
            mob.setHealth(mob.getMaxHealth());
        }
    }

    /**
     * Affix-Chance basierend auf Chaos-Level: 5% bei Chaos 100 → 25% bei Chaos 300+.
     */
    public static double rollChance(int chaosLevel) {
        if (chaosLevel < 100) return 0.0;
        double t = Math.min(1.0, (chaosLevel - 100) / 200.0); // 0 bei 100, 1 bei 300+
        return 0.05 + t * 0.20;
    }

    /**
     * Würfelt (chaosabhängig) ob und welches Affix ein Mob bekommt. Max. 1 Affix pro Mob.
     *
     * @return das gewürfelte Affix, oder null wenn keins zugewiesen wird
     */
    public static MobAffix rollAffix(int chaosLevel, Random random) {
        if (random.nextDouble() >= rollChance(chaosLevel)) {
            return null;
        }
        MobAffix[] values = values();
        return values[random.nextInt(values.length)];
    }

    /**
     * Wendet ein Affix vollständig auf einen Mob an: Attribute/Effekte, sichtbarer Namensprefix
     * (behält vorhandenen Custom-Namen bei), Glowing für Stream-Sichtbarkeit.
     */
    public static void applyToMob(MobEntity mob, MobAffix affix) {
        if (affix == null) return;

        affix.apply(mob);

        String baseName = mob.hasCustomName() && mob.getCustomName() != null
            ? mob.getCustomName().getString()
            : mob.getType().getName().getString();

        mob.setCustomName(Text.literal(affix.getNamePrefix() + " §f" + baseName));
        mob.setCustomNameVisible(true);
        mob.setGlowing(true);

        // Command-Tag für Threat-Gewichtung / Debugging
        mob.getCommandTags().add("chaos_affix_" + affix.name().toLowerCase());
    }
}
