package com.chaosstream.client.terminal;

import net.minecraft.client.gui.DrawContext;

/** Farben, Maße und Zeichen-Helfer des Village Terminals. */
public class TerminalDraw {
    public static final int PANEL_WIDTH = 460;
    public static final int PANEL_HEIGHT = 400;
    public static final int PADDING = 10;
    public static final int HEADER_HEIGHT = 24;
    public static final int TAB_HEIGHT = 22;
    public static final int BOX_HEIGHT = 38;
    public static final int BOX_SPACING = 4;
    public static final int TAB_GAP = 4;
    public static final int BG_COLOR = 0xE8101010;
    public static final int HEADER_COLOR = 0xFF1A0A2E;
    public static final int BOX_BG_COLOR = 0xFF0A0A15;
    public static final int BOX_BORDER_COLOR = 0xFF3A2A5A;
    public static final int BORDER_COLOR = 0xFF4A1A7A;
    public static final int SCANLINE_COLOR = 0x08FFFFFF;
    public static final int TEXT_COLOR = 0xFF00FF00;
    public static final int TEXT_DIM = 0xFF008800;
    public static final int TEXT_CYAN = 0xFF00DDDD;
    public static final int TEXT_WHITE = 0xFFFFFFFF;
    public static final int POSITIVE_COLOR = 0xFF00FF00;
    public static final int NEGATIVE_COLOR = 0xFFFF5555;
    public static final int WARNING_COLOR = 0xFFFFAA00;
    public static final int ARROW_COLOR = 0xFF888888;
    public static final int LABEL_COLOR = 0xFFAAAAAA;
    public static final int TAB_ACTIVE_COLOR = 0xFF3A2A6A;
    public static final int TAB_INACTIVE_COLOR = 0xFF1A1A2A;
    public static final int REVIVAL_COLOR = 0xFF44AAFF;
    public static final int REVIVAL_PROGRESS_BG = 0xFF1A1A2A;
    public static final int REVIVAL_PROGRESS_FG = 0xFF3388FF;
    public static final int HP_BAR_BG = 0xFF1A1A1A;
    public static final int HP_BAR_FG = 0xFFFF4444;

    public static final long DECRYPT_DURATION_MS = 800;
    public static final String GLITCH_CHARS = "!@#$%^&*0123456789";

    public static int getHPColor(int percent) {
        if (percent > 60) return POSITIVE_COLOR;
        if (percent > 30) return WARNING_COLOR;
        return NEGATIVE_COLOR;
    }

    public static void drawBox(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + height, BOX_BG_COLOR);
        drawBoxBorder(context, x, y, width, height);
    }

    public static void drawBoxBorder(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + 1, BOX_BORDER_COLOR);
        context.fill(x, y + height - 1, x + width, y + height, BOX_BORDER_COLOR);
        context.fill(x, y, x + 1, y + height, BOX_BORDER_COLOR);
        context.fill(x + width - 1, y, x + width, y + height, BOX_BORDER_COLOR);
    }

    public static void drawBorder(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 2, color);
        context.fill(x, y + height - 2, x + width, y + height, color);
        context.fill(x, y, x + 2, y + height, color);
        context.fill(x + width - 2, y, x + width, y + height, color);
    }

    public static void drawScanlines(DrawContext context, int x, int y, int width, int height) {
        for (int line = 0; line < height; line += 3) {
            context.fill(x, y + line, x + width, y + line + 1, SCANLINE_COLOR);
        }
    }

    public static void drawProgressBar(DrawContext context, int x, int y, int width, int height, int current, int max, int color) {
        context.fill(x, y, x + width, y + height, HP_BAR_BG);
        int fillWidth = max > 0 ? (width * current) / max : 0;
        context.fill(x, y, x + fillWidth, y + height, color);
    }

    public static String decrypt(String text, long openTime, int delayMs) {
        long elapsed = System.currentTimeMillis() - openTime;
        float adjustedProgress = Math.max(0, Math.min(1.0f, (float) (elapsed - delayMs) / 400));

        if (adjustedProgress >= 1.0f) return text;

        if (adjustedProgress <= 0) {
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                if (Character.isWhitespace(text.charAt(i))) {
                    result.append(' ');
                } else {
                    int charIndex = (int) ((System.currentTimeMillis() / 50 + i) % GLITCH_CHARS.length());
                    result.append(GLITCH_CHARS.charAt(charIndex));
                }
            }
            return result.toString();
        }

        int revealedChars = (int) (text.length() * adjustedProgress);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (i < revealedChars) {
                result.append(text.charAt(i));
            } else if (Character.isWhitespace(text.charAt(i))) {
                result.append(' ');
            } else {
                int charIndex = (int) ((System.currentTimeMillis() / 50 + i) % GLITCH_CHARS.length());
                result.append(GLITCH_CHARS.charAt(charIndex));
            }
        }
        return result.toString();
    }
}
