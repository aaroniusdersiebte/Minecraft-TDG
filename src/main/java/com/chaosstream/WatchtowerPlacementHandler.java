package com.chaosstream;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * Platzierungs-Handler für Wachtürme, analog TowerPlacementHandler (eigener, unabhängiger
 * UseBlockCallback-Listener - TowerPlacementHandler.onUseBlock gibt bei fremden Items bereits
 * ActionResult.PASS zurück, daher keine Kollision zwischen beiden Listenern).
 */
public class WatchtowerPlacementHandler {
    private static final int MIN_DISTANCE_FROM_CORE = 6;
    private static final int MAX_DISTANCE_FROM_CORE = 80;
    private static final int MIN_DISTANCE_BETWEEN_STRUCTURES = 5;

    private final WatchtowerManager watchtowerManager;
    private final TowerManager towerManager;
    private final VillageManager villageManager;

    public WatchtowerPlacementHandler(WatchtowerManager watchtowerManager, TowerManager towerManager,
                                       VillageManager villageManager) {
        this.watchtowerManager = watchtowerManager;
        this.towerManager = towerManager;
        this.villageManager = villageManager;
    }

    public void register() {
        UseBlockCallback.EVENT.register(this::onUseBlock);
    }

    private ActionResult onUseBlock(PlayerEntity player, World world, Hand hand, BlockHitResult hitResult) {
        if (world.isClient()) {
            return ActionResult.PASS;
        }

        ItemStack itemInHand = player.getStackInHand(hand);
        if (!WatchtowerItemHelper.isWatchtowerItem(itemInHand)) {
            return ActionResult.PASS;
        }

        BlockPos clickedPos = hitResult.getBlockPos();
        BlockPos placementPos = clickedPos.up();

        String error = validatePlacement(world, placementPos);
        if (error != null) {
            player.sendMessage(Text.literal("[TD] " + error).formatted(Formatting.RED), false);
            return ActionResult.FAIL;
        }

        if (!hasRequiredResources(player)) {
            player.sendMessage(Text.literal("[TD] Not enough resources! Need: "
                    + WatchtowerItemHelper.getCostDescription()).formatted(Formatting.RED), false);
            return ActionResult.FAIL;
        }

        deductResources(player);
        buildWatchtowerStructure(world, placementPos);

        Watchtower watchtower = new Watchtower(placementPos, player.getUuid());
        watchtowerManager.addWatchtower(watchtower);

        spawnPlacementEffects((ServerWorld) world, placementPos);

        if (!player.isCreative()) {
            itemInHand.decrement(1);
        }

        player.sendMessage(Text.literal("[TD] Wachturm placed!").formatted(Formatting.GREEN), false);

        return ActionResult.SUCCESS;
    }

    private String validatePlacement(World world, BlockPos pos) {
        if (!villageManager.hasVillageCore()) {
            return "Village core not set! Use /chaos setvillage first.";
        }

        int maxTowers = com.chaosstream.baseupgrade.BaseUpgradeManager.getInstance().getMaxTowerSlots();
        int placedTotal = towerManager.getTowerCount() + watchtowerManager.getCount();
        if (placedTotal >= maxTowers) {
            return "Tower-Limit erreicht! (" + placedTotal + "/" + maxTowers + ") Base-Level erhöhen für mehr Slots.";
        }

        BlockPos corePos = villageManager.getVillageCorePos();

        double distanceFromCore = Math.sqrt(pos.getSquaredDistance(corePos));
        if (distanceFromCore < MIN_DISTANCE_FROM_CORE) {
            return "Too close to village core! Min distance: " + MIN_DISTANCE_FROM_CORE + " blocks.";
        }
        if (distanceFromCore > MAX_DISTANCE_FROM_CORE) {
            return "Too far from village core! Max distance: " + MAX_DISTANCE_FROM_CORE + " blocks.";
        }

        if (!world.getBlockState(pos).isAir() || !world.getBlockState(pos.up()).isAir()) {
            return "Position occupied! Clear space needed.";
        }

        for (Tower existingTower : towerManager.getAllTowers()) {
            double distance = Math.sqrt(pos.getSquaredDistance(existingTower.getPosition()));
            if (distance < MIN_DISTANCE_BETWEEN_STRUCTURES) {
                return "Too close to another tower! Min distance: " + MIN_DISTANCE_BETWEEN_STRUCTURES + " blocks.";
            }
        }
        for (Watchtower existingWatchtower : watchtowerManager.getAll()) {
            double distance = Math.sqrt(pos.getSquaredDistance(existingWatchtower.getPosition()));
            if (distance < MIN_DISTANCE_BETWEEN_STRUCTURES) {
                return "Too close to another watchtower! Min distance: " + MIN_DISTANCE_BETWEEN_STRUCTURES + " blocks.";
            }
        }

        return null;
    }

    private boolean hasRequiredResources(PlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        for (ItemStack cost : WatchtowerItemHelper.getCosts()) {
            if (inventory.count(cost.getItem()) < cost.getCount()) {
                return false;
            }
        }
        return true;
    }

    private void deductResources(PlayerEntity player) {
        if (player.isCreative()) {
            return;
        }

        PlayerInventory inventory = player.getInventory();
        for (ItemStack cost : WatchtowerItemHelper.getCosts()) {
            deductItem(inventory, cost.getItem(), cost.getCount());
        }
    }

    private void deductItem(PlayerInventory inventory, net.minecraft.item.Item item, int amount) {
        int remaining = amount;
        for (int i = 0; i < inventory.size() && remaining > 0; i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.getItem() == item) {
                int toRemove = Math.min(remaining, stack.getCount());
                stack.decrement(toRemove);
                remaining -= toRemove;
            }
        }
    }

    /**
     * Rustikaler Aussichtsposten - 4 Blöcke hoch, materiell abgegrenzt von allen 4 TowerType-Modellen.
     */
    private void buildWatchtowerStructure(World world, BlockPos pos) {
        world.setBlockState(pos, Blocks.COBBLESTONE.getDefaultState());
        world.setBlockState(pos.up(), Blocks.COBBLESTONE_WALL.getDefaultState());
        world.setBlockState(pos.up(2), Blocks.OAK_FENCE.getDefaultState());
        world.setBlockState(pos.up(3), Blocks.LANTERN.getDefaultState());
    }

    private void spawnPlacementEffects(ServerWorld world, BlockPos pos) {
        for (int i = 0; i < 20; i++) {
            double offsetX = (world.getRandom().nextDouble() - 0.5) * 2;
            double offsetY = world.getRandom().nextDouble() * 3;
            double offsetZ = (world.getRandom().nextDouble() - 0.5) * 2;

            world.spawnParticles(
                    ParticleTypes.ENCHANT,
                    pos.getX() + 0.5 + offsetX,
                    pos.getY() + offsetY,
                    pos.getZ() + 0.5 + offsetZ,
                    1, 0, 0, 0, 0
            );
        }

        double range = WatchtowerManager.RANGE_BUFF_RADIUS;
        int particleCount = (int) (range * 4);
        for (int i = 0; i < particleCount; i++) {
            double angle = (2 * Math.PI * i) / particleCount;
            double x = pos.getX() + 0.5 + Math.cos(angle) * range;
            double z = pos.getZ() + 0.5 + Math.sin(angle) * range;

            world.spawnParticles(
                    ParticleTypes.END_ROD,
                    x,
                    pos.getY() + 0.5,
                    z,
                    1, 0, 0.2, 0, 0
            );
        }

        world.playSound(null, pos, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(1.0f), 1.2f);
        world.playSound(null, pos, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, com.chaosstream.util.SoundMix.v(0.5f), 1.5f);
    }
}
