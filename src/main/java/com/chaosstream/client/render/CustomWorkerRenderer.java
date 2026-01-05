package com.chaosstream.client.render;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.VillagerResemblingModel;
import net.minecraft.util.Identifier;

/**
 * Renderer für CustomWorkerEntity
 * Nutzt Vanilla Villager Model und Texture
 *
 * Später erweiterbar:
 * - Klassen-spezifische Textures via NBT
 * - Custom Models via Resource Pack
 */
public class CustomWorkerRenderer extends MobEntityRenderer<CustomWorkerEntity, VillagerResemblingModel<CustomWorkerEntity>> {

    private static final Identifier TEXTURE = new Identifier("minecraft", "textures/entity/villager/villager.png");

    public CustomWorkerRenderer(EntityRendererFactory.Context context) {
        super(
            context,
            new VillagerResemblingModel<>(context.getPart(EntityModelLayers.VILLAGER)),
            0.5f // Shadow-Radius
        );
    }

    @Override
    public Identifier getTexture(CustomWorkerEntity entity) {
        // Nutze Vanilla Villager Texture
        // TODO: Später klassen-spezifische Textures via NBT-Tag
        return TEXTURE;
    }
}
