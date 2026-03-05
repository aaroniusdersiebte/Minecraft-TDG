package com.chaosstream;

import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Random;

public class SpawnUtils {
    private static final Random RANDOM = new Random();

    public static void spawnMob(ServerWorld world, EntityType<?> type, BlockPos pos) {
        if (type.create(world) instanceof MobEntity mob) {
            mob.refreshPositionAndAngles(pos, 0, 0);
            mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

            // Add Tower Defense AI if village core is set
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (villageManager != null && villageManager.hasVillageCore()) {
                BlockPos corePos = villageManager.getVillageCorePos();
                if (mob instanceof CreeperEntity creeper) {
                    mob.goalSelector.add(0, new SapperBreachGoal(creeper, corePos));
                }
                mob.goalSelector.add(1, new AttackVillageCoreGoal(mob, corePos));
                ChaosMod.LOGGER.debug("Added TD goal to {} targeting core at {}", type.getName().getString(), corePos);
            }

            world.spawnEntity(mob);
        }
    }

    public static void spawnEnhancedMob(ServerWorld world, EntityType<?> type, BlockPos pos, int tier) {
        if (type.create(world) instanceof MobEntity mob) {
            mob.refreshPositionAndAngles(pos, 0, 0);
            mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

            // Add Tower Defense AI if village core is set (CRITICAL: Same as spawnMob!)
            VillageManager villageManager = ChaosMod.getVillageManager();
            if (villageManager != null && villageManager.hasVillageCore()) {
                BlockPos corePos = villageManager.getVillageCorePos();
                if (mob instanceof CreeperEntity creeper) {
                    mob.goalSelector.add(0, new SapperBreachGoal(creeper, corePos));
                }
                mob.goalSelector.add(1, new AttackVillageCoreGoal(mob, corePos));
                ChaosMod.LOGGER.debug("Added TD goal to enhanced {} (Tier {}) targeting core at {}",
                    type.getName().getString(), tier, corePos);
            }

            // Apply enhancements based on tier
            switch (tier) {
                case 2:
                    applyTier2Enhancements(mob);
                    break;
                case 3:
                    applyTier3Enhancements(mob);
                    break;
                case 4:
                    applyTier4Enhancements(mob);
                    break;
                case 5:
                    applyTier5Enhancements(mob);
                    break;
                case 6:
                    applyTier6Enhancements(mob);
                    break;
                case 7:
                    applyTier7Enhancements(mob);
                    break;
                case 8:
                    applyTier8Enhancements(mob);
                    break;
                case 9:
                    applyTier9Enhancements(mob);
                    break;
                case 10:
                    applyTier10Enhancements(mob);
                    break;
            }

            world.spawnEntity(mob);
        }
    }

    private static void applyTier2Enhancements(MobEntity mob) {
        // Basic armor
        if (RANDOM.nextFloat() < 0.2f) { // Reduced from 0.3
            mob.equipStack(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            mob.equipStack(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
        }

        // Slight speed boost
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).getBaseValue() * 1.1);
        }
    }

    private static void applyTier3Enhancements(MobEntity mob) {
        // Better armor
        if (RANDOM.nextFloat() < 0.4f) { // Reduced from 0.5
            mob.equipStack(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            mob.equipStack(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            mob.equipStack(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
        }

        // More HP (Gentler scaling: 1.2x instead of 1.5x)
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 1.2);
            mob.setHealth(mob.getMaxHealth());
        }
    }

    private static void applyTier4Enhancements(MobEntity mob) {
        // Diamond armor 40% chance with Prot 1 (was 70% with Prot 2)
        if (RANDOM.nextFloat() < 0.4f) {
            ItemStack helmet = new ItemStack(Items.DIAMOND_HELMET);
            ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
            ItemStack legs = new ItemStack(Items.DIAMOND_LEGGINGS);
            ItemStack boots = new ItemStack(Items.DIAMOND_BOOTS);

            helmet.addEnchantment(Enchantments.PROTECTION, 1);
            chest.addEnchantment(Enchantments.PROTECTION, 1);

            mob.equipStack(EquipmentSlot.HEAD, helmet);
            mob.equipStack(EquipmentSlot.CHEST, chest);
            mob.equipStack(EquipmentSlot.LEGS, legs);
            mob.equipStack(EquipmentSlot.FEET, boots);
        }

        // Weapon: Sharp 1, 40% chance (was Sharp 2, 50%)
        if (RANDOM.nextFloat() < 0.4f) {
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.addEnchantment(Enchantments.SHARPNESS, 1);
            mob.equipStack(EquipmentSlot.MAINHAND, sword);
        }

        // Effects: Speed I, Strength I (was Speed II, Strength I)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 0, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 0, false, false));

        // 1.5x HP (was 2x)
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 1.5);
            mob.setHealth(mob.getMaxHealth());
        }
    }

    private static void applyTier5Enhancements(MobEntity mob) {
        // Netherite armor with Prot 2 (was Prot 4/3)
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
        ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);

        helmet.addEnchantment(Enchantments.PROTECTION, 2);
        chest.addEnchantment(Enchantments.PROTECTION, 2);
        legs.addEnchantment(Enchantments.PROTECTION, 2);
        boots.addEnchantment(Enchantments.PROTECTION, 2);

        mob.equipStack(EquipmentSlot.HEAD, helmet);
        mob.equipStack(EquipmentSlot.CHEST, chest);
        mob.equipStack(EquipmentSlot.LEGS, legs);
        mob.equipStack(EquipmentSlot.FEET, boots);

        // Netherite sword: Sharp 2, no Fire (was Sharp 4 + Fire 2)
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.addEnchantment(Enchantments.SHARPNESS, 2);
        mob.equipStack(EquipmentSlot.MAINHAND, sword);

        // Effects: Speed I, Strength I (was Speed III, Strength II, Resistance II, Fire Res)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 0, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 0, false, false));

        // 2x HP (was 3x)
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 2);
            mob.setHealth(mob.getMaxHealth());
        }

        // Set as glowing for dramatic effect
        mob.setGlowing(true);
    }

    private static void applyTier6Enhancements(MobEntity mob) {
        // Netherite armor with Prot 2 (was Prot 3/2)
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
        ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);

        helmet.addEnchantment(Enchantments.PROTECTION, 2);
        chest.addEnchantment(Enchantments.PROTECTION, 2);
        legs.addEnchantment(Enchantments.PROTECTION, 2);
        boots.addEnchantment(Enchantments.PROTECTION, 2);

        mob.equipStack(EquipmentSlot.HEAD, helmet);
        mob.equipStack(EquipmentSlot.CHEST, chest);
        mob.equipStack(EquipmentSlot.LEGS, legs);
        mob.equipStack(EquipmentSlot.FEET, boots);

        // Netherite sword: Sharp 2 (was Sharp 3)
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.addEnchantment(Enchantments.SHARPNESS, 2);
        mob.equipStack(EquipmentSlot.MAINHAND, sword);

        // Effects: Speed I, Strength I (was Speed III, Strength II, Resistance I)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 0, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 0, false, false));

        // 2x HP (was 3x)
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 2);
            mob.setHealth(mob.getMaxHealth());
        }
    }

    private static void applyTier7Enhancements(MobEntity mob) {
        // Netherite with Prot 3 (was Prot 4/3)
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
        ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);

        helmet.addEnchantment(Enchantments.PROTECTION, 3);
        chest.addEnchantment(Enchantments.PROTECTION, 3);
        legs.addEnchantment(Enchantments.PROTECTION, 3);
        boots.addEnchantment(Enchantments.PROTECTION, 3);

        mob.equipStack(EquipmentSlot.HEAD, helmet);
        mob.equipStack(EquipmentSlot.CHEST, chest);
        mob.equipStack(EquipmentSlot.LEGS, legs);
        mob.equipStack(EquipmentSlot.FEET, boots);

        // Netherite sword: Sharp 3, no Fire (was Sharp 4 + Fire 1)
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.addEnchantment(Enchantments.SHARPNESS, 3);
        mob.equipStack(EquipmentSlot.MAINHAND, sword);

        // Effects: Speed II, Strength I, Fire Res (was Speed III, Str II, Res II, Regen, Fire Res)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 0, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, Integer.MAX_VALUE, 0, false, false));

        // 2.5x HP (was 3.5x)
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 2.5);
            mob.setHealth(mob.getMaxHealth());
        }
    }

    private static void applyTier8Enhancements(MobEntity mob) {
        // Full netherite maxed
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
        ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);

        helmet.addEnchantment(Enchantments.PROTECTION, 4);
        chest.addEnchantment(Enchantments.PROTECTION, 4);
        legs.addEnchantment(Enchantments.PROTECTION, 4);
        boots.addEnchantment(Enchantments.PROTECTION, 4);

        mob.equipStack(EquipmentSlot.HEAD, helmet);
        mob.equipStack(EquipmentSlot.CHEST, chest);
        mob.equipStack(EquipmentSlot.LEGS, legs);
        mob.equipStack(EquipmentSlot.FEET, boots);

        // Netherite sword max sharpness
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.addEnchantment(Enchantments.SHARPNESS, 5);
        sword.addEnchantment(Enchantments.FIRE_ASPECT, 2);
        mob.equipStack(EquipmentSlot.MAINHAND, sword);

        // Effects: Speed II, Strength II, Resistance I (was Speed III, Str III, Res II, Regen, Fire Res)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, Integer.MAX_VALUE, 0, false, false));

        // 3x HP (was 4x)
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 3);
            mob.setHealth(mob.getMaxHealth());
        }
    }

    private static void applyTier9Enhancements(MobEntity mob) {
        // Full netherite maxed
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
        ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);

        helmet.addEnchantment(Enchantments.PROTECTION, 4);
        chest.addEnchantment(Enchantments.PROTECTION, 4);
        legs.addEnchantment(Enchantments.PROTECTION, 4);
        boots.addEnchantment(Enchantments.PROTECTION, 4);

        mob.equipStack(EquipmentSlot.HEAD, helmet);
        mob.equipStack(EquipmentSlot.CHEST, chest);
        mob.equipStack(EquipmentSlot.LEGS, legs);
        mob.equipStack(EquipmentSlot.FEET, boots);

        // Max sword
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.addEnchantment(Enchantments.SHARPNESS, 5);
        sword.addEnchantment(Enchantments.FIRE_ASPECT, 2);
        sword.addEnchantment(Enchantments.KNOCKBACK, 2);
        mob.equipStack(EquipmentSlot.MAINHAND, sword);

        // Effects: Speed II, Strength II, Resistance I, Regen I (was Speed III, Str III, Res III, Regen II, Fire Res, Absorption IV)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, Integer.MAX_VALUE, 0, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, Integer.MAX_VALUE, 0, false, false));

        // 3.5x HP (was 4.5x) + Glowing
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 3.5);
            mob.setHealth(mob.getMaxHealth());
        }
        mob.setGlowing(true);
    }

    private static void applyTier10Enhancements(MobEntity mob) {
        // BOSS TIER - Everything maxed
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
        ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);

        helmet.addEnchantment(Enchantments.PROTECTION, 4);
        helmet.addEnchantment(Enchantments.THORNS, 3);
        chest.addEnchantment(Enchantments.PROTECTION, 4);
        chest.addEnchantment(Enchantments.THORNS, 3);
        legs.addEnchantment(Enchantments.PROTECTION, 4);
        boots.addEnchantment(Enchantments.PROTECTION, 4);
        boots.addEnchantment(Enchantments.FEATHER_FALLING, 4);

        mob.equipStack(EquipmentSlot.HEAD, helmet);
        mob.equipStack(EquipmentSlot.CHEST, chest);
        mob.equipStack(EquipmentSlot.LEGS, legs);
        mob.equipStack(EquipmentSlot.FEET, boots);

        // Ultimate sword
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        sword.addEnchantment(Enchantments.SHARPNESS, 5);
        sword.addEnchantment(Enchantments.FIRE_ASPECT, 2);
        sword.addEnchantment(Enchantments.KNOCKBACK, 2);
        sword.addEnchantment(Enchantments.SWEEPING, 3);
        mob.equipStack(EquipmentSlot.MAINHAND, sword);

        // Effects: Speed II, Strength II, Resistance II, Regen I, Fire Res (was Speed IV, Str III, Res III, Regen III, Fire Res, Absorption V)
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, Integer.MAX_VALUE, 1, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, Integer.MAX_VALUE, 0, false, false));
        mob.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, Integer.MAX_VALUE, 0, false, false));

        // 4x HP (was 5x) + Always Glowing
        if (mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH) != null) {
            mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                .setBaseValue(mob.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).getBaseValue() * 4);
            mob.setHealth(mob.getMaxHealth());
        }
        mob.setGlowing(true);
    }

    /**
     * Spawnt einen Boss-Mob (Wither Skeleton) mit Tier 10 Enhancements und Custom Name.
     * Gibt die gespawnte Entity zurück für BossBar-Tracking.
     */
    public static MobEntity spawnBossMob(ServerWorld world, BlockPos pos) {
        MobEntity mob = (MobEntity) EntityType.WITHER_SKELETON.create(world);
        if (mob == null) return null;

        mob.refreshPositionAndAngles(pos, 0, 0);
        mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

        // Custom Name
        mob.setCustomName(Text.literal("§4§l⚡ CHAOS WARDEN ⚡"));
        mob.setCustomNameVisible(true);

        // Tower Defense AI
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (villageManager != null && villageManager.hasVillageCore()) {
            BlockPos corePos = villageManager.getVillageCorePos();
            mob.goalSelector.add(1, new AttackVillageCoreGoal(mob, corePos));
        }

        // Apply Tier 10 enhancements (already nerfed)
        applyTier10Enhancements(mob);

        world.spawnEntity(mob);
        return mob;
    }
}
