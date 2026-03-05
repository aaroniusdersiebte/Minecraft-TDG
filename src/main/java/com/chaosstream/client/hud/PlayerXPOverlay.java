package com.chaosstream.client.hud;

import com.chaosstream.network.PlayerStatsPacket;
import com.chaosstream.player.PlayerStat;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Kombiniertes Bottom-Left-Panel:
 *
 *   ┌──────────────────────┐
 *   │ ATK  x2              │  ← Follower-Zeile (nur wenn Follower aktiv)
 *   ├──────────────────────┤
 *   │ LVL 5  ████████████░ │  ← immer sichtbar
 *   └──────────────────────┘
 *
 * Bei Level-Up blinkt die LVL-Zeile als "LEVEL UP! [L]".
 */
@Environment(EnvType.CLIENT)
public class PlayerXPOverlay {
    private static PlayerXPOverlay instance;

    // XP-Daten
    private int xp = 0;
    private int xpForNextLevel = 100;
    private int level = 1;
    private boolean hasPendingLevelUp = false;
    private PlayerStatsPacket cachedPacket = null;

    // Blink-Animation
    private long lastBlinkTime = 0;
    private boolean blinkVisible = true;
    private static final long BLINK_INTERVAL_MS = 500;

    // Layout
    private static final int MARGIN_X   = 5;
    private static final int MARGIN_BOT = 5;
    private static final int WIDTH      = 120;
    private static final int PAD        = 4;
    private static final int LINE_H     = 10;
    private static final int BAR_H      = 4;
    // Höhe der LVL-Sektion: Padding + Text + Bar + Padding
    private static final int LVL_H      = PAD + LINE_H + 3 + BAR_H + PAD;
    // Höhe der Follower-Zeile: Padding + Text + Padding
    private static final int FOL_H      = PAD + LINE_H + PAD;

    // Panel-Farben
    private static final int BG         = 0xCC101010;
    private static final int BORDER     = 0xFF333333;
    private static final int DIVIDER    = 0xFF2A2A2A;

    // XP-Farben
    private static final int TEXT_GREEN = 0xFF00FF00;
    private static final int TEXT_DIM   = 0xFF556655;
    private static final int XP_BG      = 0xFF1A1A1A;
    private static final int XP_FG      = 0xFF33CC33;
    private static final int CYAN       = 0xFF00DDDD;

    // Follower-Farben
    private static final int ATK_BG     = 0x882A0000;   // dunkelrot, halbtransparent
    private static final int DEF_BG     = 0x8800002A;   // dunkelblau, halbtransparent
    private static final int ATK_TEXT   = 0xFFFF6666;
    private static final int DEF_TEXT   = 0xFF6699FF;
    private static final int COUNT_COL  = 0xFFCCCCCC;

    public static PlayerXPOverlay getInstance() {
        if (instance == null) instance = new PlayerXPOverlay();
        return instance;
    }

    public void update(PlayerStatsPacket packet) {
        this.cachedPacket = packet;
        this.xp = packet.xp;
        this.xpForNextLevel = packet.xpForNextLevel;
        this.level = packet.level;
        this.hasPendingLevelUp = packet.hasPendingLevelUp;
    }

    public PlayerStatsPacket getCachedPacket() {
        return cachedPacket;
    }

    public void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;

        TextRenderer tr = client.textRenderer;
        int screenH = client.getWindow().getScaledHeight();

        FollowerModeIndicator fmi = FollowerModeIndicator.getInstance();
        boolean hasFollowers = fmi.getFollowerCount() > 0;

        int totalH = LVL_H + (hasFollowers ? FOL_H + 1 : 0); // +1 für Divider
        int boxX = MARGIN_X;
        int boxY = screenH - MARGIN_BOT - totalH;

        // ─── Hintergrund + Außenrand ───
        context.fill(boxX, boxY, boxX + WIDTH, boxY + totalH, BG);
        border(context, boxX, boxY, WIDTH, totalH);

        int curY = boxY;

        // ─── Follower-Zeile ───
        if (hasFollowers) {
            boolean atk = fmi.isAggressive();
            int fBg   = atk ? ATK_BG : DEF_BG;
            int fText = atk ? ATK_TEXT : DEF_TEXT;

            // gefärbter Hintergrund für Follower-Row (innen, kein Rand überschreiben)
            context.fill(boxX + 1, curY + 1, boxX + WIDTH - 1, curY + FOL_H - 1, fBg);

            String modeLabel = atk ? "ATK" : "DEF";
            String countLabel = " x" + fmi.getFollowerCount();
            int textY = curY + PAD;

            context.drawText(tr, modeLabel, boxX + PAD, textY, fText, true);
            context.drawText(tr, countLabel, boxX + PAD + tr.getWidth(modeLabel), textY, COUNT_COL, false);

            curY += FOL_H;
            // Trennlinie
            context.fill(boxX + 1, curY, boxX + WIDTH - 1, curY + 1, BORDER);
            curY += 1;
        }

        // ─── LVL + XP-Leiste ───
        int lvlTextY = curY + PAD;

        if (hasPendingLevelUp) {
            long now = System.currentTimeMillis();
            if (now - lastBlinkTime >= BLINK_INTERVAL_MS) {
                blinkVisible = !blinkVisible;
                lastBlinkTime = now;
            }
            if (blinkVisible) {
                context.drawText(tr, "LVL " + level + "  LEVEL UP! [L]", boxX + PAD, lvlTextY, CYAN, true);
            } else {
                context.drawText(tr, "LVL " + level, boxX + PAD, lvlTextY, TEXT_GREEN, false);
            }
        } else {
            context.drawText(tr, "LVL " + level, boxX + PAD, lvlTextY, TEXT_GREEN, false);
        }

        // XP-Leiste
        int barY = lvlTextY + LINE_H + 2;
        int barX = boxX + PAD;
        int barW = WIDTH - PAD * 2;
        float pct = xpForNextLevel > 0 ? (float) xp / xpForNextLevel : 0f;
        int fillW = (int)(barW * Math.min(pct, 1f));

        context.fill(barX, barY, barX + barW, barY + BAR_H, XP_BG);
        if (fillW > 0) context.fill(barX, barY, barX + fillW, barY + BAR_H, XP_FG);
    }

    private void border(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x,         y,         x + w,     y + 1,     BORDER);
        ctx.fill(x,         y + h - 1, x + w,     y + h,     BORDER);
        ctx.fill(x,         y,         x + 1,     y + h,     BORDER);
        ctx.fill(x + w - 1, y,         x + w,     y + h,     BORDER);
    }
}
