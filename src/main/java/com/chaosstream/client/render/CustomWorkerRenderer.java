package com.chaosstream.client.render;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.VillagerResemblingModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

/**
 * Erweiterter Renderer für CustomWorkerEntity
 *
 * Features:
 * - HP-Balken (Grün → Gelb → Rot)
 * - Level-Badge mit Farbe
 * - Aktivitäts-Anzeige
 */
public class CustomWorkerRenderer extends MobEntityRenderer<CustomWorkerEntity, VillagerResemblingModel<CustomWorkerEntity>> {

    private static final Identifier TEXTURE = new Identifier("minecraft", "textures/entity/villager/villager.png");

    // Farben (ARGB)
    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final int COLOR_HEALTH_HIGH = 0xFF55FF55;  // Grün (>50%)
    private static final int COLOR_HEALTH_MED = 0xFFFFFF55;   // Gelb (25-50%)
    private static final int COLOR_HEALTH_LOW = 0xFFFF5555;   // Rot (<25%)

    // Level-Farben
    private static final int COLOR_LEVEL_COMMON = 0xFFAAAAAA;  // Grau (1-5)
    private static final int COLOR_LEVEL_UNCOMMON = 0xFF55FF55; // Grün (6-10)
    private static final int COLOR_LEVEL_RARE = 0xFF5555FF;    // Blau (11-15)
    private static final int COLOR_LEVEL_EPIC = 0xFFAA00AA;    // Lila (16-20)
    private static final int COLOR_LEVEL_LEGENDARY = 0xFFFFAA00; // Gold (21+)


    public CustomWorkerRenderer(EntityRendererFactory.Context context) {
        super(
            context,
            new VillagerResemblingModel<>(context.getPart(EntityModelLayers.VILLAGER)),
            0.5f // Shadow-Radius
        );
    }

    @Override
    public Identifier getTexture(CustomWorkerEntity entity) {
        return TEXTURE;
    }

    @Override
    protected void renderLabelIfPresent(CustomWorkerEntity entity, net.minecraft.text.Text text,
            MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light) {

        // Nur rendern wenn Entity nah genug ist
        double distance = this.dispatcher.getSquaredDistanceToCamera(entity);
        if (distance > 4096.0) return; // 64 Blöcke max

        // Daten aus DataTracker holen
        String viewerName = entity.getSyncedViewerName();
        int level = entity.getSyncedLevel();
        float health = entity.getHealth();
        float maxHealth = entity.getMaxHealth();

        // Fallback wenn keine Daten (noch nicht gesynct)
        if (viewerName == null || viewerName.isEmpty()) {
            if (entity.getCustomName() != null) {
                viewerName = entity.getCustomName().getString();
                // Entferne Farbcodes und Klassen-Prefix aus altem Format
                viewerName = viewerName.replaceAll("§.", "");
                if (viewerName.contains("] ")) {
                    viewerName = viewerName.substring(viewerName.lastIndexOf("] ") + 2);
                }
            } else {
                viewerName = "Worker";
            }
        }

        // Setup Matrix
        matrices.push();

        // Position über dem Kopf (höher für HP-Balken)
        float yOffset = entity.getHeight() + 0.85f;
        matrices.translate(0.0, yOffset, 0.0);

        // Immer zum Spieler drehen (Billboard)
        matrices.multiply(this.dispatcher.getRotation());

        // Skalierung
        float scale = 0.025f;
        matrices.scale(-scale, -scale, scale);

        Matrix4f matrix = matrices.peek().getPositionMatrix();
        TextRenderer textRenderer = this.getTextRenderer();

        // Berechne Breiten für zentrierte Darstellung
        String levelText = "[" + level + "]";
        String fullTopLine = levelText + " " + viewerName;
        int topLineWidth = textRenderer.getWidth(fullTopLine);

        // ===== ZEILE 1: Level + Name =====
        float lineY = 0;
        float startX = -topLineWidth / 2.0f;

        // Level-Badge mit Farbe
        int levelColor = getLevelColor(level);
        textRenderer.draw(levelText, startX, lineY, levelColor, false, matrix,
            vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);

        // Name in Weiß
        float nameX = startX + textRenderer.getWidth(levelText) + 3;
        textRenderer.draw(viewerName, nameX, lineY, COLOR_WHITE, false, matrix,
            vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);

        // ===== ZEILE 2: HP-Balken (Text-basiert) =====
        lineY += 11;
        float healthPercent = maxHealth > 0 ? health / maxHealth : 0;
        int healthColor = getHealthColor(healthPercent);

        // HP-Balken mit Unicode-Zeichen (10 Segmente)
        int totalSegments = 10;
        int filledSegments = Math.round(healthPercent * totalSegments);

        // Baue HP-Bar String
        StringBuilder hpBar = new StringBuilder();
        for (int i = 0; i < filledSegments; i++) {
            hpBar.append("█");
        }
        String filledPart = hpBar.toString();

        hpBar.setLength(0);
        for (int i = filledSegments; i < totalSegments; i++) {
            hpBar.append("░");
        }
        String emptyPart = hpBar.toString();

        // Berechne Gesamtbreite für Zentrierung
        int barTextWidth = textRenderer.getWidth(filledPart + emptyPart);
        float barStartX = -barTextWidth / 2.0f;

        // Zeichne gefüllten Teil (farbig)
        textRenderer.draw(filledPart, barStartX, lineY, healthColor, false, matrix,
            vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);

        // Zeichne leeren Teil (grau)
        float emptyX = barStartX + textRenderer.getWidth(filledPart);
        textRenderer.draw(emptyPart, emptyX, lineY, 0xFF555555, false, matrix,
            vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);

        matrices.pop();
    }

    /**
     * Gibt Farbe basierend auf Level zurück
     */
    private int getLevelColor(int level) {
        if (level <= 5) return COLOR_LEVEL_COMMON;
        if (level <= 10) return COLOR_LEVEL_UNCOMMON;
        if (level <= 15) return COLOR_LEVEL_RARE;
        if (level <= 20) return COLOR_LEVEL_EPIC;
        return COLOR_LEVEL_LEGENDARY;
    }

    /**
     * Gibt Farbe basierend auf HP-Prozent zurück
     */
    private int getHealthColor(float percent) {
        if (percent > 0.5f) return COLOR_HEALTH_HIGH;
        if (percent > 0.25f) return COLOR_HEALTH_MED;
        return COLOR_HEALTH_LOW;
    }

}
