package com.chaosstream;

import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HoglinEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.RavagerEntity;
import net.minecraft.entity.mob.VindicatorEntity;
import net.minecraft.entity.mob.WitchEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Random;

public class SpawnUtils {
    private static final Random RANDOM = new Random();

    // Neue Gegner-Rollen (Phase D2): Chancen für Rollen-Zuweisung beim Spawn
    private static final double WITCH_SUPPORT_CHANCE = 0.4; // 40% der Hexen werden Supporter

    public static MobEntity spawnMob(ServerWorld world, EntityType<?> type, BlockPos pos) {
        if (type.create(world) instanceof MobEntity mob) {
            mob.refreshPositionAndAngles(pos, 0, 0);
            mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

            addTowerDefenseGoals(mob);
            maybeApplyWitchSupportRole(mob);

            world.spawnEntity(mob);
            NightLogSummary.countSpawn();
            return mob;
        }
        return null;
    }

    /**
     * Verwandelt einen Teil der gespawnten Hexen in "Hexen-Supporter" (siehe WitchSupportGoal):
     * statt Tränke zu werfen, buffen sie nahe Mobs und halten selbst Abstand.
     * Priorität 0 gewinnt gegen AttackVillageCoreGoal (Priorität 1) für MOVE/LOOK.
     */
    private static void maybeApplyWitchSupportRole(MobEntity mob) {
        if (!(mob instanceof WitchEntity)) return;
        if (RANDOM.nextDouble() >= WITCH_SUPPORT_CHANCE) return;

        mob.goalSelector.add(0, new WitchSupportGoal(mob));
        mob.getCommandTags().add("chaos_support");
        mob.setCustomName(Text.literal("§d[Hexen-Supporter]"));
        mob.setCustomNameVisible(true);
    }

    /**
     * Spawnt einen "Kommandanten" (Vindicator mit Strength-Aura, siehe CommanderAuraGoal).
     * Buffed nahe Mobs passiv, kämpft daneben normal weiter (TD-Goal + Aura sind kompatibel,
     * da CommanderAuraGoal keine Controls beansprucht).
     */
    public static MobEntity spawnCommander(ServerWorld world, BlockPos pos, int tier) {
        VindicatorEntity mob = EntityType.VINDICATOR.create(world);
        if (mob == null) return null;

        mob.refreshPositionAndAngles(pos, 0, 0);
        mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

        addTowerDefenseGoals(mob);
        mob.goalSelector.add(2, new CommanderAuraGoal(mob));

        mob.equipStack(EquipmentSlot.OFFHAND, new ItemStack(Items.WHITE_BANNER));
        mob.setCustomName(Text.literal("§4§l⚔ Kommandant ⚔"));
        mob.setCustomNameVisible(true);
        mob.getCommandTags().add("chaos_support");
        mob.getCommandTags().add("chaos_commander");

        applyTierEnhancements(mob, tier);

        world.spawnEntity(mob);
        NightLogSummary.countSpawn();
        ChaosMod.LOGGER.debug("Kommandant gespawnt an {} (Tier {})", pos, tier);
        return mob;
    }

    /**
     * Spawnt eine "Belagerungs-Brute" (Ravager): bricht Wände schneller (siehe
     * AttackVillageCoreGoal - "chaos_brute"-Tag reduziert WALL_BREAK_HITS) und
     * verursacht hohen Core-Schaden (RAVAGER = 8, siehe WaveManager.getMobCoreDamage).
     */
    public static MobEntity spawnBrute(ServerWorld world, BlockPos pos, int tier) {
        RavagerEntity mob = EntityType.RAVAGER.create(world);
        if (mob == null) return null;

        mob.refreshPositionAndAngles(pos, 0, 0);
        mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

        addTowerDefenseGoals(mob);

        mob.setCustomName(Text.literal("§c§lBelagerungs-Brute"));
        mob.setCustomNameVisible(true);
        mob.getCommandTags().add("chaos_brute");
        mob.setGlowing(true);

        applyTierEnhancements(mob, tier);

        world.spawnEntity(mob);
        NightLogSummary.countSpawn();
        ChaosMod.LOGGER.debug("Belagerungs-Brute gespawnt an {} (Tier {})", pos, tier);
        return mob;
    }

    /**
     * Spawnt einen "Rammbock" (Hoglin): bricht Stone/Iron-Wände per Melee auf (siehe
     * RammbockBreachGoal), prallt aber an Obsidian-Wänden gestaggert ab statt sie zu
     * durchbrechen - macht das Obsidian-Wall-Upgrade taktisch wertvoll.
     */
    public static MobEntity spawnRammbock(ServerWorld world, BlockPos pos, int tier) {
        HoglinEntity mob = EntityType.HOGLIN.create(world);
        if (mob == null) return null;

        mob.refreshPositionAndAngles(pos, 0, 0);
        mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);
        mob.setImmuneToZombification(true);

        addTowerDefenseGoals(mob);

        VillageManager villageManager = ChaosMod.getVillageManager();
        BlockPos corePos = (villageManager != null && villageManager.hasVillageCore())
            ? villageManager.getVillageCorePos()
            : null;
        if (corePos != null) {
            mob.goalSelector.add(0, new RammbockBreachGoal(mob, corePos));
        }

        mob.setCustomName(Text.literal("§6§lRammbock"));
        mob.setCustomNameVisible(true);
        mob.getCommandTags().add("chaos_rammbock");

        applyTierEnhancements(mob, tier);

        world.spawnEntity(mob);
        NightLogSummary.countSpawn();
        ChaosMod.LOGGER.debug("Rammbock gespawnt an {} (Tier {})", pos, tier);
        return mob;
    }

    /**
     * Wendet die Tier-2..10-Verstärkungen an (extrahiert für Wiederverwendung durch
     * Commander/Brute-Spawns, die außerhalb des normalen Tier-Switch in spawnEnhancedMob liegen,
     * sowie durch com.chaosstream.boss für Boss-/Minion-Skalierung).
     */
    public static void applyTierEnhancements(MobEntity mob, int tier) {
        switch (tier) {
            case 2 -> applyTier2Enhancements(mob);
            case 3 -> applyTier3Enhancements(mob);
            case 4 -> applyTier4Enhancements(mob);
            case 5 -> applyTier5Enhancements(mob);
            case 6 -> applyTier6Enhancements(mob);
            case 7 -> applyTier7Enhancements(mob);
            case 8 -> applyTier8Enhancements(mob);
            case 9 -> applyTier9Enhancements(mob);
            case 10 -> applyTier10Enhancements(mob);
            default -> { /* Tier 1: keine Verstärkung */ }
        }
    }

    /**
     * Fügt die Tower-Defense-Goals hinzu.
     * Mit Core: Mob läuft zum Core (AttackVillageCoreGoal), Creeper sprengen Wände (SapperBreachGoal).
     * Ohne Core: AttackVillageCoreGoal läuft im Fallback-Modus (greift Worker/Spieler an).
     */
    public static void addTowerDefenseGoals(MobEntity mob) {
        VillageManager villageManager = ChaosMod.getVillageManager();
        BlockPos corePos = (villageManager != null && villageManager.hasVillageCore())
            ? villageManager.getVillageCorePos()
            : null;

        if (corePos != null && mob instanceof CreeperEntity creeper) {
            mob.goalSelector.add(0, new SapperBreachGoal(creeper, corePos));
        }
        mob.goalSelector.add(1, new AttackVillageCoreGoal(mob, corePos));
    }

    public static MobEntity spawnEnhancedMob(ServerWorld world, EntityType<?> type, BlockPos pos, int tier) {
        if (type.create(world) instanceof MobEntity mob) {
            mob.refreshPositionAndAngles(pos, 0, 0);
            mob.initialize(world, world.getLocalDifficulty(pos), SpawnReason.NATURAL, null, null);

            addTowerDefenseGoals(mob);
            maybeApplyWitchSupportRole(mob);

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

            // Elite-Affix: chaosabhängige Chance auf einen zufälligen Modifikator (max. 1/Mob)
            int chaosLevel = ChaosMod.getChaosManager() != null ? ChaosMod.getChaosManager().getChaosLevel() : 0;
            MobAffix affix = MobAffix.rollAffix(chaosLevel, RANDOM);
            MobAffix.applyToMob(mob, affix);

            world.spawnEntity(mob);
            NightLogSummary.countSpawn();
            return mob;
        }
        return null;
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
}
