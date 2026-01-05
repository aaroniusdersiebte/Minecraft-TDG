package com.chaosstream.mixin;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.pathing.LandPathNodeMaker;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Kombinierter Mixin für Tür-Pathfinding:
 * - CustomWorkerEntity (NPCs): Können durch Eisentüren gehen (DOOR_OPEN)
 * - HostileEntity (Monster): Werden an Türen komplett blockiert (BLOCKED) - Magische Barriere
 */
@Mixin(LandPathNodeMaker.class)
public abstract class DoorPathfindingMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger("DoorPathfindingMixin");
    private static boolean loggedOnce = false;

    @Inject(method = "getNodeType(Lnet/minecraft/world/BlockView;IIILnet/minecraft/entity/mob/MobEntity;)Lnet/minecraft/entity/ai/pathing/PathNodeType;",
            at = @At("RETURN"),
            cancellable = true)
    public void modifyDoorPathfinding(BlockView world, int x, int y, int z, MobEntity mob,
            CallbackInfoReturnable<PathNodeType> cir) {

        PathNodeType type = cir.getReturnValue();

        // DEBUG: Log einmalig um zu sehen ob Mixin aufgerufen wird
        if (!loggedOnce && mob instanceof CustomWorkerEntity) {
            LOGGER.info("[DoorMixin] Mixin aktiv! Entity: {}, NodeType: {}", mob.getClass().getSimpleName(), type);
            loggedOnce = true;
        }

        // Prüfe ob es eine Tür ist (Eisentür oder offene Tür)
        boolean isDoorType = type == PathNodeType.DOOR_IRON_CLOSED ||
                            type == PathNodeType.DOOR_OPEN ||
                            type == PathNodeType.DOOR_WOOD_CLOSED;

        if (!isDoorType) {
            return; // Keine Tür - nichts ändern
        }

        // Zusätzlicher Check: Ist es wirklich eine Eisentür? (für offene Türen)
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = world.getBlockState(pos);
        boolean isIronDoor = state.isOf(Blocks.IRON_DOOR);

        // ========== NPC-LOGIK ==========
        // CustomWorkerEntity können durch Eisentüren gehen
        if (mob instanceof CustomWorkerEntity) {
            if (type == PathNodeType.DOOR_IRON_CLOSED) {
                LOGGER.info("[DoorMixin] NPC {} - Eisentür erkannt, ändere DOOR_IRON_CLOSED -> DOOR_OPEN",
                    mob.getCustomName() != null ? mob.getCustomName().getString() : "Unknown");
                // Behandle geschlossene Eisentür als offen (NPC kann sie öffnen)
                cir.setReturnValue(PathNodeType.DOOR_OPEN);
            }
            // Offene Türen sind bereits DOOR_OPEN - kein Penalty
            return;
        }

        // ========== MONSTER-LOGIK (Magische Barriere) ==========
        // HostileEntity werden an Eisentüren komplett blockiert
        if (mob instanceof HostileEntity) {
            if (isIronDoor) {
                LOGGER.debug("[DoorMixin] Monster {} - Magische Barriere an Eisentür!",
                    mob.getType().getName().getString());
                // Magische Barriere: Monster können NICHT durch Eisentüren
                // Auch offene Eisentüren blockieren Monster!
                cir.setReturnValue(PathNodeType.BLOCKED);
            }
            // Holztüren: Monster können durch (Standard-Verhalten)
        }
    }
}
