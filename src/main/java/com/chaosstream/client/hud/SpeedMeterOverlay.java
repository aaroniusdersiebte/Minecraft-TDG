package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Permanentes Top-Left HUD-Widget das die aktuelle Chat-Speed-Stufe anzeigt.
 *
 * Layout:
 *   ┌────────────────────────────────┐
 *   │ CHAT SPEED             Aktiv  │
 *   │  ☁   ◌   ◑   ●  [▲]  ▲▲   ⚡  │
 *   └────────────────────────────────┘
 *
 * Aktive Stufe: helles Highlight-Hintergrund + volle Farbe + Shadow
 * Vergangene Stufen: 35% der Stufenfarbe
 * Zukünftige Stufen: dimmes Grau
 * Bei Stufenwechsel: 800ms Flash-Highlight
 */
@Environment(EnvType.CLIENT)
public class SpeedMeterOverlay {

    private static SpeedMeterOverlay instance;

    private boolean enabled = false;
    private int level = 4;
    private double chatSpeed = 0.0;
    private double baseline = 5.0;

    // Flash bei Level-Wechsel
    private long levelChangeTime = 0;
    private static final long FLASH_DURATION_MS = 800;

    // Layout
    private static final int PAD      = 4;
    private static final int LINE_H   = 9;
    private static final int SLOT_W   = 18;
    private static final int WIDTH    = 2 * PAD + 7 * SLOT_W; // 8 + 126 = 134
    // Abstand vom unteren Bildschirmrand (Hotbar ~22 + XP-Leiste ~7 + Margin 4 + Panel-Höhe)
    private static final int MARGIN_BOT = 22 + 7 + 4;

    // Panel-Farben
    private static final int BG       = 0xCC101010;
    private static final int BORDER   = 0xFF333333;
    private static final int TITLE    = 0xFF777777;
    private static final int DIM      = 0xFF333333;

    // Farbe pro Stufe (Index 1–7)
    private static final int[] STAGE_COLORS = {
        0,
        0xFF888888, // 1 Totenstille - grau
        0xFFAAAAAA, // 2 Ruhig       - hellgrau
        0xFFFFFF55, // 3 Entspannt   - gelb
        0xFFFFFFFF, // 4 Normal      - weiß
        0xFF55FF55, // 5 Aktiv       - grün
        0xFFFFAA00, // 6 Hype        - gold
        0xFFFF5555, // 7 CHAOS       - rot
    };

    // Symbol pro Stufe
    private static final String[] STAGE_SYMBOLS = {
        "", "☁", "◌", "◑", "●", "▲", "▲▲", "⚡"
    };

    // Kurzlabel pro Stufe (ohne MC-Farbcodes)
    private static final String[] STAGE_LABELS = {
        "", "TOTENSTILLE", "Ruhig", "Entspannt", "Normal", "Aktiv", "Hype", "CHAOS"
    };

    public static SpeedMeterOverlay getInstance() {
        if (instance == null) instance = new SpeedMeterOverlay();
        return instance;
    }

    public void update(boolean enabled, int level, double chatSpeed, double baseline) {
        if (this.level != level) {
            levelChangeTime = System.currentTimeMillis();
        }
        this.enabled = enabled;
        this.level = Math.max(1, Math.min(7, level));
        this.chatSpeed = chatSpeed;
        this.baseline = baseline;
    }

    public void render(DrawContext context, float tickDelta) {
        if (!enabled) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;

        TextRenderer tr = client.textRenderer;
        boolean isFlashing = (System.currentTimeMillis() - levelChangeTime) < FLASH_DURATION_MS;

        int screenW = client.getWindow().getScaledWidth();
        int screenH = client.getWindow().getScaledHeight();

        // Panel-Höhe: PAD + Titelzeile + Gap + Icon-Zeile + PAD
        int totalH = PAD + LINE_H + 3 + LINE_H + PAD;

        // Mittig horizontal, über Hotbar + XP-Leiste
        int panelX = (screenW - WIDTH) / 2;
        int panelY = screenH - MARGIN_BOT - totalH;

        // Hintergrund + Rand
        context.fill(panelX, panelY, panelX + WIDTH, panelY + totalH, BG);
        border(context, panelX, panelY, WIDTH, totalH);

        int titleY = panelY + PAD;

        // ─── Titelzeile ───
        context.drawText(tr, "CHAT SPEED", panelX + PAD, titleY, TITLE, false);

        // Aktuelles Label rechts ausgerichtet
        String label = STAGE_LABELS[level];
        int labelColor = STAGE_COLORS[level];
        int labelX = panelX + WIDTH - PAD - tr.getWidth(label);
        context.drawText(tr, label, labelX, titleY, labelColor, true);

        // ─── Icon-Zeile ───
        int iconsY = titleY + LINE_H + 3;

        for (int i = 1; i <= 7; i++) {
            String sym = STAGE_SYMBOLS[i];
            int slotX = panelX + PAD + (i - 1) * SLOT_W;
            int drawX = slotX + (SLOT_W - tr.getWidth(sym)) / 2;

            if (i == level) {
                // Aktive Stufe: Highlight-Hintergrund + volle Farbe + Shadow
                int highlightBg = isFlashing ? 0x66FFFFFF : 0x33FFFFFF;
                context.fill(slotX, iconsY - 1, slotX + SLOT_W, iconsY + LINE_H + 1, highlightBg);
                context.drawText(tr, sym, drawX, iconsY, STAGE_COLORS[i], true);
            } else if (i < level) {
                // Vergangene Stufen: gedimmte Stufenfarbe
                context.drawText(tr, sym, drawX, iconsY, dimColor(STAGE_COLORS[i], 0.35f), false);
            } else {
                // Zukünftige Stufen: sehr dunkel
                context.drawText(tr, sym, drawX, iconsY, DIM, false);
            }
        }
    }

    /** Mischt eine Farbe mit Schwarz (factor = Helligkeit 0.0–1.0). */
    private int dimColor(int color, float factor) {
        int r = (int)(((color >> 16) & 0xFF) * factor);
        int g = (int)(((color >> 8) & 0xFF) * factor);
        int b = (int)((color & 0xFF) * factor);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void border(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x,         y,         x + w,     y + 1,     BORDER);
        ctx.fill(x,         y + h - 1, x + w,     y + h,     BORDER);
        ctx.fill(x,         y,         x + 1,     y + h,     BORDER);
        ctx.fill(x + w - 1, y,         x + w,     y + h,     BORDER);
    }
}
