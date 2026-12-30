package com.chaosstream.client.render;

import com.chaosstream.npc.NPCClass;
import com.chaosstream.npc.NpcGear;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.ArmorEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.VillagerResemblingModel;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/**
 * MG13: Zeichnet Waffe und Rüstung eines Workers passend zu Level und Spezialisierung.
 * Das Dorfbewohner-Modell ist kein Biped, daher werden die Teile der Vanilla-Rüstungsmodelle
 * an seine Proportionen angepasst (höherer Kopf, tieferer Rumpf).
 */
public class WorkerGearFeatureRenderer
        extends FeatureRenderer<CustomWorkerEntity, VillagerResemblingModel<CustomWorkerEntity>> {

    private static final int WHITE = 0xFFFFFF;
    private static final float HEAD_Y_SCALE = 1.2f;   // Kopf 10 statt 8 Pixel hoch
    private static final float BODY_Z_SCALE = 1.4f;   // Rumpf 6 statt 4 Pixel tief (+ Robe)
    private static final float ITEM_SCALE = 1.3f;     // Stufe soll im Stream erkennbar sein

    private final ArmorEntityModel<CustomWorkerEntity> outer;
    private final ArmorEntityModel<CustomWorkerEntity> inner;
    private final HeldItemRenderer heldItemRenderer;

    public WorkerGearFeatureRenderer(
            FeatureRendererContext<CustomWorkerEntity, VillagerResemblingModel<CustomWorkerEntity>> context,
            EntityRendererFactory.Context factory) {
        super(context);
        this.outer = new ArmorEntityModel<>(factory.getPart(EntityModelLayers.PLAYER_OUTER_ARMOR));
        this.inner = new ArmorEntityModel<>(factory.getPart(EntityModelLayers.PLAYER_INNER_ARMOR));
        this.heldItemRenderer = factory.getHeldItemRenderer();
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
            CustomWorkerEntity entity, float limbAngle, float limbDistance, float tickDelta,
            float animationProgress, float headYaw, float headPitch) {
        NPCClass npcClass = NpcGear.byDisplayName(entity.getSyncedNPCClass());
        if (npcClass == null || entity.isInvisible()) return;

        int level = entity.getSyncedLevel();
        boolean glint = NpcGear.hasGlint(level);
        int overlay = LivingEntityRenderer.getOverlay(entity, 0.0f);
        int classColor = classColor(npcClass);

        if (NpcGear.hasSpecCap(npcClass)) {
            outer.head.yaw = headYaw * MathHelper.RADIANS_PER_DEGREE;
            outer.head.pitch = headPitch * MathHelper.RADIANS_PER_DEGREE;
            outer.head.yScale = HEAD_Y_SCALE;
            armor(matrices, vertexConsumers, light, overlay, NpcGear.Armor.LEATHER, 1, classColor, glint, outer.head);
        }

        outer.body.zScale = BODY_Z_SCALE;
        armor(matrices, vertexConsumers, light, overlay, NpcGear.chest(level), 1, classColor, glint, outer.body);

        legs(inner, limbAngle, limbDistance);
        armor(matrices, vertexConsumers, light, overlay, NpcGear.legs(level), 2, classColor, glint,
            inner.rightLeg, inner.leftLeg);
        legs(outer, limbAngle, limbDistance);
        armor(matrices, vertexConsumers, light, overlay, NpcGear.boots(level), 1, classColor, glint,
            outer.rightLeg, outer.leftLeg);

        renderHandItem(matrices, vertexConsumers, light, entity, npcClass, level, glint);
    }

    /** Gleiche Laufanimation wie {@link VillagerResemblingModel}. */
    private static void legs(ArmorEntityModel<CustomWorkerEntity> model, float limbAngle, float limbDistance) {
        model.rightLeg.pitch = MathHelper.cos(limbAngle * 0.6662f) * 0.7f * limbDistance;
        model.leftLeg.pitch = MathHelper.cos(limbAngle * 0.6662f + MathHelper.PI) * 0.7f * limbDistance;
    }

    private static void armor(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay,
            NpcGear.Armor armor, int layer, int classColor, boolean glint, ModelPart... parts) {
        if (armor == NpcGear.Armor.NONE) return;
        String base = "textures/models/armor/" + armor.textureName() + "_layer_" + layer;
        boolean leather = armor == NpcGear.Armor.LEATHER;
        draw(matrices, vertexConsumers, light, overlay, base + ".png", leather ? classColor : WHITE, glint, parts);
        if (leather) {
            // Ungefärbte Nähte/Schnallen der Lederrüstung
            draw(matrices, vertexConsumers, light, overlay, base + "_overlay.png", WHITE, false, parts);
        }
    }

    private static void draw(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay,
            String texture, int color, boolean glint, ModelPart... parts) {
        VertexConsumer consumer = ItemRenderer.getArmorGlintConsumer(vertexConsumers,
            RenderLayer.getArmorCutoutNoCull(new Identifier(texture)), false, glint);
        float r = (color >> 16 & 0xFF) / 255.0f;
        float g = (color >> 8 & 0xFF) / 255.0f;
        float b = (color & 0xFF) / 255.0f;
        for (ModelPart part : parts) {
            part.render(matrices, consumer, light, overlay, r, g, b, 1.0f);
        }
    }

    /** Item vor den verschränkten Armen (wie beim Vanilla-Dorfbewohner). */
    private void renderHandItem(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light,
            CustomWorkerEntity entity, NPCClass npcClass, int level, boolean glint) {
        ItemStack stack = new ItemStack(NpcGear.handItem(npcClass, level));
        if (glint) stack.addEnchantment(Enchantments.UNBREAKING, 1); // nur für den Glanz
        matrices.push();
        matrices.translate(0.0f, 0.4f, -0.4f);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(180.0f));
        float scale = itemScale(npcClass);
        matrices.scale(scale, scale, scale);
        heldItemRenderer.renderItem(entity, stack, ModelTransformationMode.GROUND, false, matrices,
            vertexConsumers, light);
        matrices.pop();
    }

    /** Schild und Blöcke sind in der Boden-Ansicht nur halb so groß wie flache Items. */
    private static float itemScale(NPCClass npcClass) {
        return switch (npcClass) {
            case GUARDIAN -> 2.2f;
            case SMITH, BUILDER -> 2.0f;
            default -> ITEM_SCALE;
        };
    }

    private static int classColor(NPCClass npcClass) {
        Formatting formatting = Formatting.byCode(npcClass.getColorCode().charAt(1));
        Integer value = formatting == null ? null : formatting.getColorValue();
        return value == null ? WHITE : value;
    }
}
