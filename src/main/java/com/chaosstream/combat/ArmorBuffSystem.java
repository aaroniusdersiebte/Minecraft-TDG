package com.chaosstream.combat;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.util.GlowingTeamManager;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * System für Rüstungs-Buffs bei Nachtanbruch
 * Schmied verteilt ARMOR-Ressource an NPCs für +20 HP Boost
 * Visuell: Dezenter grauer Glowing-Effekt
 */
public class ArmorBuffSystem {
    private static final Logger LOGGER = LoggerFactory.getLogger("ArmorBuffSystem");
    private static final UUID ARMOR_MODIFIER_UUID = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeee0001");
    private static final double ARMOR_HP_BOOST = 20.0;  // +20 HP pro Rüstung

    /**
     * Aktiviert Armor-Buffs bei Nachtanbruch
     * Jeder NPC mit Rüstung bekommt +20 HP + grauer Glowing-Effekt
     */
    public static void activateArmorBuffs(MinecraftServer server) {
        ResourceManager rm = ResourceManager.getInstance();
        int cost = BalanceConfig.get().getInt("costs.armor_buff");
        // VS2: Reserve für Turm-Upgrades bleibt unangetastet
        int spareMetal = Math.max(0, rm.getResourceCount(ResourceType.METAL)
            - BalanceConfig.get().getInt("costs.buff_metal_reserve"));
        int availableArmor = spareMetal / Math.max(1, cost);

        if (availableArmor <= 0) {
            LOGGER.info("Keine Rüstung verfügbar - keine Armor-Buffs");
            return;
        }

        int buffedCount = 0;
        NPCManager npcManager = NPCManager.getInstance();
        GlowingTeamManager glowManager = GlowingTeamManager.getInstance();

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;
            if (availableArmor <= 0) break;

            // Überspringe NPCs die bereits einen Buff haben
            if (worker.hasArmorBuff()) continue;

            // Überspringe Follower (die haben eigenen goldenen Glow)
            if (worker.isFollowing()) continue;

            // entityUUID can be null if worker was never spawned
            if (worker.getEntityUUID() == null) continue;

            CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity == null || !entity.isAlive()) continue;

            // Wende +20 HP Modifier an
            var maxHealthAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            if (maxHealthAttr != null) {
                // Entferne alten Modifier falls vorhanden
                maxHealthAttr.removeModifier(ARMOR_MODIFIER_UUID);

                // Füge neuen Modifier hinzu
                maxHealthAttr.addPersistentModifier(new EntityAttributeModifier(
                    ARMOR_MODIFIER_UUID,
                    "Armor HP Boost",
                    ARMOR_HP_BOOST,
                    EntityAttributeModifier.Operation.ADDITION
                ));

                // Heile um den Boost-Betrag
                entity.heal((float) ARMOR_HP_BOOST);
            }

            // Aktiviere grauer Glowing-Effekt (dezent)
            glowManager.enableArmorBuffGlow(server, entity);
            worker.setArmorBuff(true);

            availableArmor--;
            buffedCount++;
        }

        // Verbrauche Rüstung
        if (buffedCount > 0) {
            rm.consumeResource(ResourceType.METAL, buffedCount * cost);
            ResourceFlowTracker.getInstance().recordConsumption(ResourceType.METAL, buffedCount * cost, "ARMOR_BUFF");
        }

        LOGGER.info("Armor-Buffs aktiviert: {} NPCs mit +{} HP + Glowing", buffedCount, (int) ARMOR_HP_BOOST);
    }

    /**
     * Deaktiviert Armor-Buffs bei Tagesanbruch
     */
    public static void deactivateArmorBuffs(MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();
        GlowingTeamManager glowManager = GlowingTeamManager.getInstance();
        int deactivatedCount = 0;

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            // Nur NPCs mit aktivem Buff bearbeiten
            if (!worker.hasArmorBuff()) continue;

            // entityUUID can be null if worker died or was removed
            if (worker.getEntityUUID() == null) {
                worker.setArmorBuff(false);
                continue;
            }

            CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity == null) {
                worker.setArmorBuff(false);
                continue;
            }

            var maxHealthAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            if (maxHealthAttr != null) {
                var modifier = maxHealthAttr.getModifier(ARMOR_MODIFIER_UUID);
                if (modifier != null) {
                    maxHealthAttr.removeModifier(ARMOR_MODIFIER_UUID);
                    deactivatedCount++;

                    // Reduziere HP wenn über neuer Max-HP
                    float newMaxHealth = entity.getMaxHealth();
                    if (entity.getHealth() > newMaxHealth) {
                        entity.setHealth(newMaxHealth);
                    }

                    // Deaktiviere Glowing-Effekt
                    glowManager.disableArmorBuffGlow(server, entity);
                }
            }
            worker.setArmorBuff(false);
        }

        if (deactivatedCount > 0) {
            LOGGER.info("Armor-Buffs deaktiviert für {} NPCs", deactivatedCount);
        }
    }
}
