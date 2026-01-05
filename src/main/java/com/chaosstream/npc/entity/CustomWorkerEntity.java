package com.chaosstream.npc.entity;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.network.NetworkHandler;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;

/**
 * Custom Worker Entity für Worker-NPCs im Chaos Stream Mod
 * Ersetzt VillagerEntity um Brain-System-Konflikte zu vermeiden
 *
 * Vorteile:
 * - Volle Kontrolle über AI (kein Brain-System)
 * - Goals funktionieren wie erwartet (tick() wird aufgerufen)
 * - Zukunftssicher für Custom Models/Textures
 */
public class CustomWorkerEntity extends PathAwareEntity {

    public CustomWorkerEntity(EntityType<? extends PathAwareEntity> entityType, World world) {
        super(entityType, world);
        this.setPersistent(); // Verhindert Despawn

        // KRITISCH: Konfiguriere Navigation für Türen-Pathfinding
        // Ohne diese Einstellungen können NPCs nicht durch Türen pathen!
        if (this.getNavigation() instanceof MobNavigation mobNav) {
            mobNav.setCanPathThroughDoors(true);  // Plane Pfade DURCH Türen (behandle Türen als passierbar)
            mobNav.setCanEnterOpenDoors(true);    // Betrete offene Türen
            // AutoOpenIronDoorGoal öffnet die Türen physisch
        }
    }

    /**
     * Registriert Standard-Attribute für Worker-NPCs
     * Wird beim Entity-Type-Registration aufgerufen
     */
    public static DefaultAttributeContainer.Builder createWorkerAttributes() {
        return PathAwareEntity.createMobAttributes()
            .add(EntityAttributes.GENERIC_MAX_HEALTH, 30.0)      // Basis HP (wird via Stats erhöht)
            .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.3)    // Basis Movement Speed
            .add(EntityAttributes.GENERIC_ARMOR, 0.0)             // Basis Armor (wird via DEF-Stat gesetzt)
            .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2.0)     // Basis Attack Damage
            .add(EntityAttributes.GENERIC_ATTACK_SPEED, 4.0);     // Basis Attack Speed
    }

    @Override
    protected void initGoals() {
        // Leer! Goals werden dynamisch von NPCManager gesetzt
        // (applyAI, applyWorkModeAI, applyCombatModeAI, applyFollowerAI)
    }

    /**
     * Überschreibt damage() um lastDamageTick zu tracken
     * Wird für Combat-Delay-System (Regen nach X Sekunden ohne Schaden) benötigt
     */
    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean result = super.damage(source, amount);

        // Tracke Schadens-Tick für Combat-Delay
        if (result && this.getWorld() instanceof ServerWorld serverWorld) {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByEntityUUID(this.getUuid());
            if (worker != null) {
                worker.setLastDamageTick(serverWorld.getServer().getTicks());
            }
        }

        return result;
    }

    /**
     * Rechtsklick-Interaktion öffnet NPC-Detail-Screen
     */
    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        // Nur auf Server-Seite und nur mit Haupthand
        if (!this.getWorld().isClient && hand == Hand.MAIN_HAND) {
            WorkerNPC worker = NPCManager.getInstance().getWorkerByEntityUUID(this.getUuid());
            if (worker != null && player instanceof ServerPlayerEntity serverPlayer) {
                // Sende OpenNPCScreenPacket an Client
                NetworkHandler.sendOpenNPCScreenPacket(serverPlayer, worker);
                return ActionResult.SUCCESS;
            }
        }
        return ActionResult.PASS;
    }

    // KEINE Brain-Methoden überschreiben!
    // PathAwareEntity nutzt GoalSelector nativ, kein Brain-System
}
