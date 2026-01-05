package com.chaosstream.client.widget;

import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.npc.stats.NPCStat;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.Map;

/**
 * Rendert Stat-Tooltips für NPC-Einträge beim Hover
 */
@Environment(EnvType.CLIENT)
public class StatTooltipRenderer {

    // Tooltip-Farben
    private static final int BG_COLOR = 0xF0181818;
    private static final int BORDER_COLOR = 0xFF4A90D9;
    private static final int HEADER_COLOR = 0xFFFFD700;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int STAT_NAME_COLOR = 0xFFAAAAAA;
    private static final int STAT_VALUE_COLOR = 0xFF00CC00;

    // Tooltip-Größen
    private static final int PADDING = 8;
    private static final int LINE_HEIGHT = 12;
    private static final int TOOLTIP_WIDTH = 180;

    /**
     * Rendert einen Stat-Tooltip für den gegebenen Worker
     * @param context DrawContext
     * @param textRenderer TextRenderer
     * @param worker WorkerData
     * @param mouseX Maus X
     * @param mouseY Maus Y
     * @param screenWidth Bildschirmbreite (für Edge-Detection)
     * @param screenHeight Bildschirmhöhe (für Edge-Detection)
     */
    public static void render(DrawContext context, TextRenderer textRenderer,
                              EconomyDataPacket.WorkerData worker,
                              int mouseX, int mouseY,
                              int screenWidth, int screenHeight) {
        if (worker == null || worker.stats == null || worker.stats.isEmpty()) {
            return;
        }

        // Berechne Tooltip-Höhe
        int statCount = worker.stats.size();
        int tooltipHeight = PADDING * 2 + LINE_HEIGHT * 2 + // Header + Separator
                            (statCount > 0 ? ((statCount + 1) / 2) * LINE_HEIGHT + LINE_HEIGHT : 0); // Stats in 2 Spalten

        // Position berechnen (mit Edge-Detection)
        int tooltipX = mouseX + 12;
        int tooltipY = mouseY - 8;

        // Rechte Kante prüfen
        if (tooltipX + TOOLTIP_WIDTH > screenWidth - 10) {
            tooltipX = mouseX - TOOLTIP_WIDTH - 12;
        }

        // Untere Kante prüfen
        if (tooltipY + tooltipHeight > screenHeight - 10) {
            tooltipY = screenHeight - tooltipHeight - 10;
        }

        // Obere Kante prüfen
        if (tooltipY < 10) {
            tooltipY = 10;
        }

        // Hintergrund
        context.fill(tooltipX, tooltipY, tooltipX + TOOLTIP_WIDTH, tooltipY + tooltipHeight, BG_COLOR);

        // Border
        context.fill(tooltipX, tooltipY, tooltipX + TOOLTIP_WIDTH, tooltipY + 1, BORDER_COLOR); // Top
        context.fill(tooltipX, tooltipY + tooltipHeight - 1, tooltipX + TOOLTIP_WIDTH, tooltipY + tooltipHeight, BORDER_COLOR); // Bottom
        context.fill(tooltipX, tooltipY, tooltipX + 1, tooltipY + tooltipHeight, BORDER_COLOR); // Left
        context.fill(tooltipX + TOOLTIP_WIDTH - 1, tooltipY, tooltipX + TOOLTIP_WIDTH, tooltipY + tooltipHeight, BORDER_COLOR); // Right

        int contentX = tooltipX + PADDING;
        int contentY = tooltipY + PADDING;

        // Header: Name + Level
        String header = worker.name + " - Lv." + worker.level;
        context.drawText(textRenderer, header, contentX, contentY, HEADER_COLOR, true);
        contentY += LINE_HEIGHT;

        // Separator
        context.fill(contentX, contentY, tooltipX + TOOLTIP_WIDTH - PADDING, contentY + 1, BORDER_COLOR);
        contentY += 6;

        // Stats in 2 Spalten rendern
        int col1X = contentX;
        int col2X = contentX + TOOLTIP_WIDTH / 2 - PADDING;
        int currentY = contentY;
        int col = 0;

        for (Map.Entry<NPCStat, Integer> entry : worker.stats.entrySet()) {
            NPCStat stat = entry.getKey();
            int value = entry.getValue();

            if (value <= 0) continue;

            String statName = getStatDisplayName(stat);
            String statText = statName + ": " + value;

            int x = (col % 2 == 0) ? col1X : col2X;
            int y = currentY + (col / 2) * LINE_HEIGHT;

            // Stat-Name in grau, Wert in grün
            context.drawText(textRenderer, statName + ": ", x, y, STAT_NAME_COLOR, false);
            int nameWidth = textRenderer.getWidth(statName + ": ");
            context.drawText(textRenderer, String.valueOf(value), x + nameWidth, y, STAT_VALUE_COLOR, false);

            col++;
        }

        // Wenn keine Stats vorhanden
        if (worker.stats.isEmpty()) {
            context.drawText(textRenderer, "Keine Upgrades", contentX, contentY, STAT_NAME_COLOR, false);
        }
    }

    /**
     * Gibt den Short-Code für einen Stat zurück
     */
    private static String getStatDisplayName(NPCStat stat) {
        return stat.getShortCode();
    }

    /**
     * Gibt eine Beschreibung für einen Stat zurück (für erweiterte Tooltips)
     */
    public static String getStatDescription(NPCStat stat) {
        switch (stat) {
            case STRENGTH: return "Nahkampfschaden +10%/Punkt";
            case DEFENSE: return "Armor +1/Punkt (max 75%)";
            case DEXTERITY: return "Angriffsgeschwindigkeit +5%/Punkt";
            case CRITICAL: return "Kritische Trefferchance (max 50%)";
            case VITALITY: return "Maximale HP +1/Punkt";
            case WORK_SPEED: return "Ressourcen-Output +1%/Punkt";
            case EXPERTISE: return "Double-Drop Chance (max 50%)";
            case MOVEMENT_SPEED: return "Laufgeschwindigkeit +1%/Punkt";
            case HP_REGEN: return "HP-Regeneration +0.1/5s/Punkt";
            default: return "";
        }
    }
}
