package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * HUD-Indikator für den Follower-Modus (Aggressiv/Defensiv)
 * Zeigt ein kleines Icon oben links wenn Follower aktiv sind
 */
@Environment(EnvType.CLIENT)
public class FollowerModeIndicator {
    private static FollowerModeIndicator instance;

    // State
    private boolean isAggressive = true;
    private int followerCount = 0;

    // Layout Constants
    private static final int ICON_SIZE = 20;
    private static final int PADDING = 4;
    private static final int MARGIN_LEFT = 5;
    private static final int MARGIN_TOP = 5;

    // Colors
    private static final int BG_AGGRESSIVE = 0xCC8B0000;   // Dunkelrot transparent
    private static final int BG_DEFENSIVE = 0xCC00008B;    // Dunkelblau transparent
    private static final int BORDER_COLOR = 0xFF333333;
    private static final int TEXT_AGGRESSIVE = 0xFFFF6666; // Hellrot
    private static final int TEXT_DEFENSIVE = 0xFF6666FF;  // Hellblau
    private static final int COUNT_COLOR = 0xFFFFFFFF;     // Weiß

    // Symbols (Unicode)
    private static final String SWORD_SYMBOL = "\u2694";  // Crossed Swords
    private static final String SHIELD_SYMBOL = "\u26E8"; // Shield

    /**
     * Singleton-Instanz
     */
    public static FollowerModeIndicator getInstance() {
        if (instance == null) {
            instance = new FollowerModeIndicator();
        }
        return instance;
    }

    /**
     * Aktualisiert den Modus
     */
    public void setMode(boolean aggressive, int count) {
        this.isAggressive = aggressive;
        this.followerCount = count;
    }

    /**
     * Hauptrender-Methode
     */
    public void render(DrawContext context, float tickDelta) {
        // Nicht anzeigen wenn keine Follower
        if (followerCount <= 0) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;

        // Text vorbereiten
        String modeText = isAggressive ? "ATK" : "DEF";
        String countText = "x" + followerCount;

        int modeWidth = textRenderer.getWidth(modeText);
        int countWidth = textRenderer.getWidth(countText);
        int totalWidth = ICON_SIZE + modeWidth + countWidth + PADDING * 3;
        int height = ICON_SIZE;

        int x = MARGIN_LEFT;
        int y = MARGIN_TOP;

        // Hintergrund
        int bgColor = isAggressive ? BG_AGGRESSIVE : BG_DEFENSIVE;
        context.fill(x, y, x + totalWidth, y + height, bgColor);

        // Rand
        context.fill(x, y, x + totalWidth, y + 1, BORDER_COLOR);
        context.fill(x, y + height - 1, x + totalWidth, y + height, BORDER_COLOR);
        context.fill(x, y, x + 1, y + height, BORDER_COLOR);
        context.fill(x + totalWidth - 1, y, x + totalWidth, y + height, BORDER_COLOR);

        // Icon (Schwert oder Schild) - als Text gerendert
        String symbol = isAggressive ? SWORD_SYMBOL : SHIELD_SYMBOL;
        int symbolColor = isAggressive ? TEXT_AGGRESSIVE : TEXT_DEFENSIVE;
        int symbolX = x + PADDING;
        int symbolY = y + (height - 8) / 2;

        // Fallback: Wenn Unicode nicht gut rendert, einfache Buchstaben
        // Minecraft rendert manche Unicode-Zeichen nicht, daher Fallback
        String displaySymbol = isAggressive ? "X" : "O";
        context.drawText(textRenderer, displaySymbol, symbolX, symbolY, symbolColor, true);

        // Modus-Text (ATK/DEF)
        int textColor = isAggressive ? TEXT_AGGRESSIVE : TEXT_DEFENSIVE;
        int modeX = symbolX + 12;
        context.drawText(textRenderer, modeText, modeX, symbolY, textColor, true);

        // Follower-Count
        int countX = modeX + modeWidth + PADDING;
        context.drawText(textRenderer, countText, countX, symbolY, COUNT_COLOR, true);
    }
}
