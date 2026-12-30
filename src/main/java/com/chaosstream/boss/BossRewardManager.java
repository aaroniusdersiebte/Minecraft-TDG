package com.chaosstream.boss;

import com.chaosstream.GameContext;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Belohnung nach Boss-Sieg: pro Boss-Typ eigener, thematischer Inhalt (Buff + Loot +
 * Ressourcen-Bonus). Delivery-Mechanik (Truhe platzieren/befüllen, Ressourcen-Bonus)
 * wiederverwendet SurpriseEventManager.executeLootbox/executeResources als Vorbild.
 */
public class BossRewardManager {
    private static final Random RANDOM = new Random();

    private BossRewardManager() {}

    public static BossRewardManager getInstance() {
        return GameContext.get(BossRewardManager.class, BossRewardManager::new);
    }

    public void grantReward(BossType type, ServerWorld world, List<ServerPlayerEntity> players, BlockPos deathPos) {
        for (ServerPlayerEntity player : players) {
            applyBuff(type, player);
        }

        BlockPos chestPos = findChestPos(world, deathPos);
        world.setBlockState(chestPos, Blocks.CHEST.getDefaultState());
        if (world.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            List<ItemStack> loot = generateLoot(type);
            for (ItemStack stack : loot) {
                chest.setStack(RANDOM.nextInt(27), stack);
            }
        }

        ResourceManager.getInstance().addResource(bonusResourceFor(type), 40);

        world.spawnParticles(ParticleTypes.END_ROD,
            chestPos.getX() + 0.5, chestPos.getY() + 1.0, chestPos.getZ() + 0.5, 40, 0.6, 1.0, 0.6, 0.1);
        world.playSound(null, chestPos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(1.0f), 1.0f);

        for (ServerPlayerEntity player : players) {
            player.sendMessage(Text.literal("§6§l[BOSS-BELOHNUNG] §rEine Truhe ist bei " + chestPos.toShortString() + " erschienen!"), false);
        }
    }

    private void applyBuff(BossType type, ServerPlayerEntity player) {
        switch (type) {
            case FIRE -> player.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 6000, 0, false, true, true));
            case ICE -> player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 3600, 1, false, true, true));
            case POISON -> player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 1200, 1, false, true, true));
            case LIGHTNING -> player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 2400, 2, false, true, true));
        }
    }

    private List<ItemStack> generateLoot(BossType type) {
        List<ItemStack> loot = new ArrayList<>();
        loot.add(new ItemStack(Items.DIAMOND, 2 + RANDOM.nextInt(3)));
        loot.add(new ItemStack(Items.NETHERITE_SCRAP, 1 + RANDOM.nextInt(2)));

        switch (type) {
            case FIRE -> {
                loot.add(new ItemStack(Items.BLAZE_ROD, 2 + RANDOM.nextInt(3)));
                loot.add(new ItemStack(Items.MAGMA_CREAM, 3));
                loot.add(new ItemStack(Items.FIRE_CHARGE, 4));
            }
            case ICE -> {
                loot.add(new ItemStack(Items.BLUE_ICE, 8));
                loot.add(new ItemStack(Items.PACKED_ICE, 8));
            }
            case POISON -> {
                loot.add(new ItemStack(Items.SPIDER_EYE, 5));
                loot.add(new ItemStack(Items.FERMENTED_SPIDER_EYE, 2));
            }
            case LIGHTNING -> {
                loot.add(new ItemStack(Items.TRIDENT, 1));
                loot.add(new ItemStack(Items.LIGHTNING_ROD, 1));
            }
        }
        return loot;
    }

    private ResourceType bonusResourceFor(BossType type) {
        return switch (type) {
            case FIRE -> ResourceType.GOLD;
            case ICE -> ResourceType.IRON;
            case POISON -> ResourceType.RAW_FOOD;
            case LIGHTNING -> ResourceType.STONE;
        };
    }

    private BlockPos findChestPos(ServerWorld world, BlockPos center) {
        for (Direction dir : Direction.Type.HORIZONTAL) {
            BlockPos candidate = center.offset(dir, 2);
            if (world.getBlockState(candidate).isReplaceable()
                && world.getBlockState(candidate.down()).isSolidBlock(world, candidate.down())) {
                return candidate;
            }
        }
        return center;
    }
}
