package com.chaosstream.client.render;

import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.VillagerResemblingModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

/**
 * Erweiterter Renderer für CustomWorkerEntity
 *
 * Features:
 * - HP-Balken (Grün → Gelb → Rot)
 * - Level-Badge mit Farbe
 * - Name in Klassenfarbe, Krone für Top-3
 * - Waffe/Rüstung nach Level und Spezialisierung (MG13)
 * - Veteranen-Sterne und überlebte Tage
 * - Aktivitäts-Anzeige
 */
public class CustomWorkerRenderer extends MobEntityRenderer<CustomWorkerEntity, VillagerResemblingModel<CustomWorkerEntity>> {

    private static final Identifier TEXTURE = new Identifier("minecraft", "textures/entity/villager/villager.png");

    // Farben (ARGB)
    private static final int COLOR_WHITE = 0xFFFFFFFF;
    private static final int COLOR_DARK_GRAY_READABLE = 0xFF888888; // Ersatz für §8 (kaum lesbar)
    // Kronen: Gold, Silber, Bronze
    private static final int[] CROWN_COLORS = {0xFFFFD700, 0xFFD8D8D8, 0xFFCD7F32};
    private static final String CROWN = "♛ ";
    // Veteranen-Abzeichen: 1/2/3 Sterne in Bronze, Silber, Gold
    private static final int[] VETERAN_COLORS = {0xFFCD7F32, 0xFFD8D8D8, 0xFFFFD700};
    private static final int COLOR_DAYS = 0xFFFFE9A0;
    private static final int COLOR_HEALTH_HIGH = 0xFF55FF55;  // Grün (>50%)
    private static final int COLOR_HEALTH_MED = 0xFFFFFF55;   // Gelb (25-50%)
    private static final int COLOR_HEALTH_LOW = 0xFFFF5555;   // Rot (<25%)

    // Level-Farben
    private static final int COLOR_LEVEL_COMMON = 0xFFAAAAAA;  // Grau (1-5)
    private static final int COLOR_LEVEL_UNCOMMON = 0xFF55FF55; // Grün (6-10)
    private static final int COLOR_LEVEL_RARE = 0xFF5555FF;    // Blau (11-15)
    private static final int COLOR_LEVEL_EPIC = 0xFFAA00AA;    // Lila (16-20)
    private static final int COLOR_LEVEL_LEGENDARY = 0xFFFFAA00; // Gold (21+)


    // Sprechblase: dunkle Schrift auf fast weißem Grund
    private static final int SPEECH_WIDTH = 130;
    private static final int SPEECH_BACKGROUND = 0xE6F0F0F0;

    public CustomWorkerRenderer(EntityRendererFactory.Context context) {
        super(
            context,
            new VillagerResemblingModel<>(context.getPart(EntityModelLayers.VILLAGER)),
            0.5f // Shadow-Radius
        );
        this.addFeature(new WorkerGearFeatureRenderer(this, context));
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
        int crownRank = entity.getSyncedCrownRank();
        String crownText = crownRank > 0 ? CROWN : "";
        String levelText = "[Lv " + level + "] ";
        int stars = entity.getSyncedVeteranStars();
        String starText = stars > 0 ? "★".repeat(stars) + " " : "";
        int seasonWins = entity.getSyncedSeasonWins();
        if (seasonWins > 0) starText = "✪" + (seasonWins > 1 ? seasonWins : "") + " " + starText;
        int days = entity.getSyncedDaysSurvived();
        String daysText = days > 0 ? " ☀" + days : "";
        int topLineWidth = textRenderer.getWidth(crownText + starText + levelText + viewerName + daysText);
        int background = (int) (MinecraftClient.getInstance().options.getTextBackgroundOpacity(0.25f) * 255.0f) << 24;

        // ===== ZEILE 1: Krone + Sterne + Level + Name + Tage =====
        float lineY = 0;
        float startX = -topLineWidth / 2.0f;

        if (crownRank > 0) {
            textRenderer.draw(crownText, startX, lineY, CROWN_COLORS[crownRank - 1], false, matrix,
                vertexConsumers, TextRenderer.TextLayerType.NORMAL, background, light);
        }

        float starX = startX + textRenderer.getWidth(crownText);
        if (!starText.isEmpty()) {
            textRenderer.draw(starText, starX, lineY, VETERAN_COLORS[Math.max(stars, 1) - 1], false, matrix,
                vertexConsumers, TextRenderer.TextLayerType.NORMAL, background, light);
        }

        // Level-Badge mit Farbe
        float levelX = starX + textRenderer.getWidth(starText);
        textRenderer.draw(levelText, levelX, lineY, getLevelColor(level), false, matrix,
            vertexConsumers, TextRenderer.TextLayerType.NORMAL, background, light);

        // Name in Klassenfarbe
        float nameX = levelX + textRenderer.getWidth(levelText);
        textRenderer.draw(viewerName, nameX, lineY, getClassColor(entity.getSyncedClassColor()), false, matrix,
            vertexConsumers, TextRenderer.TextLayerType.NORMAL, background, light);

        if (days > 0) {
            textRenderer.draw(daysText, nameX + textRenderer.getWidth(viewerName), lineY, COLOR_DAYS, false, matrix,
                vertexConsumers, TextRenderer.TextLayerType.NORMAL, background, light);
        }

        // ===== Sprechblase (MZ14): über der Namenszeile, umbrochen, wächst nach oben =====
        String speech = entity.getSyncedSpeech();
        if (!speech.isEmpty()) {
            var lines = textRenderer.wrapLines(net.minecraft.text.StringVisitable.plain(speech), SPEECH_WIDTH);
            float speechY = -4 - lines.size() * 10;
            for (var line : lines) {
                textRenderer.draw(line,
                    -textRenderer.getWidth(line) / 2.0f, speechY, 0xFF202020, false, matrix,
                    vertexConsumers, TextRenderer.TextLayerType.NORMAL, SPEECH_BACKGROUND, light);
                speechY += 10;
            }
        }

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
     * Wandelt den Farbcode der NPC-Klasse (z.B. "§a") in ARGB um
     */
    private int getClassColor(String colorCode) {
        if (colorCode == null || colorCode.length() < 2) return COLOR_WHITE;
        Formatting formatting = Formatting.byCode(colorCode.charAt(1));
        if (formatting == null || formatting.getColorValue() == null) return COLOR_WHITE;
        if (formatting == Formatting.DARK_GRAY) return COLOR_DARK_GRAY_READABLE;
        return 0xFF000000 | formatting.getColorValue();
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
