package com.chaosstream.client.hud;

import com.chaosstream.network.FollowerModePacket;
import com.chaosstream.network.PlayerStatsPacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

/**
 * Bottom-Left-Panel:
 *
 *   ┌─────────────────────────────┐  ← wächst nach oben mit Followern
 *   │ Player1  ████████░░░        │  ← Zeile pro Follower
 *   │ LongNam  ██████░░░░░        │
 *   ├─────────────────────────────┤
 *   │ ATK                         │  ← Header (nur wenn Follower)
 *   ├─────────────────────────────┤
 *   │ LVL 5  █████████░░          │  ← XP immer sichtbar
 *   └─────────────────────────────┘  ← feste Untergrenze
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
    // XP-Sektion: PAD + Text + 3px gap + Bar + PAD
    private static final int LVL_H      = PAD + LINE_H + 3 + BAR_H + PAD;
    // Header-Zeile (ATK/DEF): PAD + Text + PAD
    private static final int HEADER_H   = PAD + LINE_H + PAD;
    // Follower-Zeile: PAD + Text + PAD
    private static final int ROW_H      = PAD + LINE_H + PAD;

    // Farben
    private static final int BG         = 0xCC101010;
    private static final int BORDER     = 0xFF333333;
    private static final int ATK_BG     = 0x882A0000;
    private static final int DEF_BG     = 0x8800002A;
    private static final int ATK_TEXT   = 0xFFFF6666;
    private static final int DEF_TEXT   = 0xFF6699FF;
    private static final int TEXT_GREEN = 0xFF00FF00;
    private static final int XP_BG      = 0xFF1A1A1A;
    private static final int XP_FG      = 0xFF33CC33;
    private static final int CYAN       = 0xFF00DDDD;

    // HP-Bar Farben
    private static final int HP_BG      = 0xFF1A1A1A;
    private static final int HP_GREEN   = 0xFF33CC33;
    private static final int HP_YELLOW  = 0xFFCCCC33;
    private static final int HP_RED     = 0xFFCC3333;

    // Follower-Namenbreite (max 7 Zeichen + Abstand)
    private static final int NAME_MAX   = 7;
    private static final int NAME_W     = 44;
    private static final int HP_BAR_W   = WIDTH - PAD - NAME_W - PAD - PAD;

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
        List<FollowerModePacket.FollowerInfo> followers = fmi.getFollowers();
        boolean hasFollowers = !followers.isEmpty();
        boolean atk = fmi.isAggressive();

        // Panel-Höhe: XP-Sektion immer + ggf. Header + Follower-Zeilen
        int totalH = LVL_H;
        if (hasFollowers) {
            totalH += 1 + HEADER_H + 1 + followers.size() * ROW_H;
        }

        int boxX = MARGIN_X;
        int boxY = screenH - MARGIN_BOT - totalH;

        // Hintergrund + Rand
        context.fill(boxX, boxY, boxX + WIDTH, boxY + totalH, BG);
        border(context, boxX, boxY, WIDTH, totalH);

        int curY = boxY;

        // ─── Follower-Zeilen (oben) ───
        if (hasFollowers) {
            for (FollowerModePacket.FollowerInfo fi : followers) {
                int textY = curY + PAD;

                String name = fi.name.length() > NAME_MAX
                    ? fi.name.substring(0, NAME_MAX)
                    : fi.name;
                context.drawText(tr, name, boxX + PAD, textY, 0xFFCCCCCC, false);

                int barX = boxX + PAD + NAME_W;
                int barY = textY + (LINE_H - BAR_H) / 2;
                float pct = fi.maxHp > 0 ? (float) fi.currentHp / fi.maxHp : 0f;
                pct = Math.max(0f, Math.min(1f, pct));
                int fillW = (int)(HP_BAR_W * pct);
                int hpColor = pct > 0.5f ? HP_GREEN : pct > 0.25f ? HP_YELLOW : HP_RED;

                context.fill(barX, barY, barX + HP_BAR_W, barY + BAR_H, HP_BG);
                if (fillW > 0) context.fill(barX, barY, barX + fillW, barY + BAR_H, hpColor);

                curY += ROW_H;
            }

            // Trennlinie
            context.fill(boxX + 1, curY, boxX + WIDTH - 1, curY + 1, BORDER);
            curY++;

            // ─── ATK/DEF Header ───
            int fBg   = atk ? ATK_BG  : DEF_BG;
            int fText = atk ? ATK_TEXT : DEF_TEXT;
            context.fill(boxX + 1, curY + 1, boxX + WIDTH - 1, curY + HEADER_H - 1, fBg);
            context.drawText(tr, atk ? "ATK" : "DEF", boxX + PAD, curY + PAD, fText, true);
            curY += HEADER_H;

            // Trennlinie
            context.fill(boxX + 1, curY, boxX + WIDTH - 1, curY + 1, BORDER);
            curY++;
        }

        // ─── XP / LVL-Sektion (immer sichtbar) ───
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
