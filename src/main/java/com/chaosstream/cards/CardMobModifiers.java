package com.chaosstream.cards;

import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;

import java.util.UUID;

/** MG9: Karten-Effekte auf frisch gespawnte Wellen-Mobs (Leben, Tempo). */
public final class CardMobModifiers {
    private static final UUID HEALTH_ID = UUID.fromString("6f0c2a52-9d0e-4d2b-8a53-0c5a1f4f9e01");
    private static final UUID SPEED_ID = UUID.fromString("6f0c2a52-9d0e-4d2b-8a53-0c5a1f4f9e02");

    private CardMobModifiers() {
    }

    public static void apply(MobEntity mob) {
        if (mob == null) return;
        double health = CardEffects.factor(CardEffect.MOB_HEALTH);
        if (health != 1.0) {
            multiply(mob, EntityAttributes.GENERIC_MAX_HEALTH, HEALTH_ID, health);
            mob.setHealth(mob.getMaxHealth());
        }
        double speed = CardEffects.factor(CardEffect.MOB_SPEED);
        if (mob instanceof CreeperEntity) speed *= CardEffects.factor(CardEffect.CREEPER_SPEED);
        if (speed != 1.0) multiply(mob, EntityAttributes.GENERIC_MOVEMENT_SPEED, SPEED_ID, speed);
    }

    private static void multiply(MobEntity mob, EntityAttribute attribute, UUID id, double factor) {
        EntityAttributeInstance instance = mob.getAttributeInstance(attribute);
        if (instance == null || instance.getModifier(id) != null) return;
        instance.addPersistentModifier(new EntityAttributeModifier(
            id, "chaos_card", factor - 1.0, EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
    }
}
