package com.chaosstream.npc.entity;

import com.chaosstream.ChaosMod;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

/**
 * Entity-Type-Registrierung für Custom Entities im Chaos Stream Mod
 * WICHTIG: Muss VOR allen anderen Manager-Initialisierungen aufgerufen werden!
 */
public class ModEntities {

    /**
     * Custom Worker Entity Type
     * Ersetzt VillagerEntity für alle Worker-NPCs
     */
    public static final EntityType<CustomWorkerEntity> CUSTOM_WORKER = Registry.register(
        Registries.ENTITY_TYPE,
        new Identifier(ChaosMod.MOD_ID, "custom_worker"),
        FabricEntityTypeBuilder.create(SpawnGroup.CREATURE, CustomWorkerEntity::new)
            .dimensions(EntityDimensions.fixed(0.6f, 1.95f)) // Villager-Größe
            .trackRangeChunks(10) // Sichtbarkeits-Range für Clients
            .build()
    );

    /**
     * Initialisiert alle Custom Entities
     * Muss in ChaosMod.onInitialize() aufgerufen werden (VOR Manager-Init!)
     */
    public static void initialize() {
        ChaosMod.LOGGER.info("Registriere Custom Worker Entity...");

        // Registriere Attribute für CustomWorkerEntity
        FabricDefaultAttributeRegistry.register(
            CUSTOM_WORKER,
            CustomWorkerEntity.createWorkerAttributes()
        );

        ChaosMod.LOGGER.info("Custom Worker Entity erfolgreich registriert!");
    }
}
