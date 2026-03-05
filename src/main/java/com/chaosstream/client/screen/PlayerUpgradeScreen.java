package com.chaosstream.client.screen;

import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.network.PlayerStatsPacket;
import com.chaosstream.network.PlayerUpgradeChoicePacket;
import com.chaosstream.player.PlayerStat;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Map;

/**
 * Spieler-Upgrade-Screen im Terminal-Stil.
 *
 * Zeigt aktuelle Stats (links) und bei Level-Up 3 Optionen (rechts).
 * Tastendruck 1/2/3 wählt Option aus; ESC schließt.
 */
@Environment(EnvType.CLIENT)
public class PlayerUpgradeScreen extends Screen {

    private final PlayerStatsPacket data;

    // Terminal-Style Colors (identisch NPCDetailScreen)
    private static final int BG_COLOR       = 0xE8101010;
    private static final int HEADER_COLOR   = 0xFF1A0A2E;
    private static final int BOX_BG         = 0xFF0A0A15;
    private static final int BOX_BORDER     = 0xFF3A2A5A;
    private static final int BORDER_COLOR   = 0xFF4A1A7A;
    private static final int TEXT_COLOR     = 0xFF00FF00;
    private static final int TEXT_DIM       = 0xFF008800;
    private static final int TEXT_CYAN      = 0xFF00DDDD;
    private static final int TEXT_WHITE     = 0xFFFFFFFF;
    private static final int WARNING_COLOR  = 0xFFFFAA00;
    private static final int XP_BAR_BG     = 0xFF1A1A1A;
    private static final int XP_BAR_FG     = 0xFF44FF44;

    private static final int PANEL_WIDTH  = 500;
    private static final int PANEL_HEIGHT = 360;
    private static final int PADDING      = 14;
    private static final int HEADER_H     = 28;

    // Option-Hover
    private int hoveredOption = -1;

    public PlayerUpgradeScreen(PlayerStatsPacket data) {
        super(Text.literal("Player Stats"));
        this.data = data;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 1/2/3 Tasten für Upgrade-Wahl
        if (data.hasPendingLevelUp) {
            int choice = -1;
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_1) choice = 1;
            else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_2) choice = 2;
            else if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_3) choice = 3;

            if (choice != -1) {
                sendChoice(choice);
                this.close();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (data.hasPendingLevelUp && button == 0) {
            int choice = getOptionAt(mouseX, mouseY);
            if (choice != -1) {
                sendChoice(choice);
                this.close();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        hoveredOption = data.hasPendingLevelUp ? getOptionAt(mouseX, mouseY) : -1;
    }

    private int getOptionAt(double mouseX, double mouseY) {
        if (data.options == null || data.options.isEmpty()) return -1;
        int pLeft = this.width / 2 - PANEL_WIDTH / 2;
        int pTop  = this.height / 2 - PANEL_HEIGHT / 2;
        int rightX = pLeft + PANEL_WIDTH / 2 + PADDING;
        int optY = pTop + HEADER_H + PADDING + 30;
        int optW = PANEL_WIDTH / 2 - PADDING * 2;
        int optH = 28;

        for (int i = 0; i < data.options.size(); i++) {
            int y = optY + i * (optH + 6);
            if (mouseX >= rightX && mouseX <= rightX + optW &&
                mouseY >= y && mouseY <= y + optH) {
                return i + 1;
            }
        }
        return -1;
    }

    private void sendChoice(int choice) {
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        new PlayerUpgradeChoicePacket(choice).write(buf);
        ClientPlayNetworking.send(PlayerUpgradeChoicePacket.ID, buf);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Hintergrund abdunkeln
        this.renderBackground(context);

        int pLeft = this.width / 2 - PANEL_WIDTH / 2;
        int pTop  = this.height / 2 - PANEL_HEIGHT / 2;

        // Panel-Hintergrund
        context.fill(pLeft, pTop, pLeft + PANEL_WIDTH, pTop + PANEL_HEIGHT, BG_COLOR);

        // Rand
        context.fill(pLeft, pTop, pLeft + PANEL_WIDTH, pTop + 1, BORDER_COLOR);
        context.fill(pLeft, pTop + PANEL_HEIGHT - 1, pLeft + PANEL_WIDTH, pTop + PANEL_HEIGHT, BORDER_COLOR);
        context.fill(pLeft, pTop, pLeft + 1, pTop + PANEL_HEIGHT, BORDER_COLOR);
        context.fill(pLeft + PANEL_WIDTH - 1, pTop, pLeft + PANEL_WIDTH, pTop + PANEL_HEIGHT, BORDER_COLOR);

        // Header
        context.fill(pLeft, pTop, pLeft + PANEL_WIDTH, pTop + HEADER_H, HEADER_COLOR);
        String header = "PLAYER STATS ─ Level " + data.level;
        int headerW = this.textRenderer.getWidth(header);
        context.drawText(this.textRenderer, header, pLeft + (PANEL_WIDTH - headerW) / 2, pTop + 10, TEXT_CYAN, true);

        // Trennlinie Mitte
        int midX = pLeft + PANEL_WIDTH / 2;
        context.fill(midX, pTop + HEADER_H, midX + 1, pTop + PANEL_HEIGHT, BOX_BORDER);

        // Linke Seite: Stats
        renderLeftPanel(context, pLeft, pTop);

        // Rechte Seite: Upgrade oder Info
        renderRightPanel(context, pLeft, pTop);

        super.render(context, mouseX, mouseY, delta);
    }

    private void renderLeftPanel(DrawContext ctx, int pLeft, int pTop) {
        int x = pLeft + PADDING;
        int y = pTop + HEADER_H + PADDING;
        int panelW = PANEL_WIDTH / 2 - PADDING * 2;

        ctx.drawText(this.textRenderer, "AKTUELLE STATS", x, y, TEXT_COLOR, true);
        y += 14;

        // Stats anzeigen
        for (PlayerStat stat : PlayerStat.values()) {
            if (stat == PlayerStat.REGEN) continue; // kein Attribut anzeigen nötig

            int value = data.stats.getOrDefault(stat, 0);
            String label = stat.getShortCode();
            String valueStr = value > 0 ? "+" + value : "0";
            String effectStr = getEffectString(stat, value);

            // Highlight wenn > 0
            int color = value > 0 ? TEXT_COLOR : TEXT_DIM;
            ctx.drawText(this.textRenderer, label + "  " + valueStr + "  " + effectStr, x, y, color, false);
            y += 11;
        }

        // REGEN
        int regenVal = data.stats.getOrDefault(PlayerStat.REGEN, 0);
        String regenColor = regenVal > 0 ? "" : "§8";
        ctx.drawText(this.textRenderer,
            "REGEN  " + (regenVal > 0 ? "+" + regenVal : "0") + "  +" + String.format("%.1f", regenVal * 0.1f) + "HP/5s",
            x, y, regenVal > 0 ? TEXT_COLOR : TEXT_DIM, false);
        y += 16;

        // XP-Leiste
        ctx.drawText(this.textRenderer, "XP: " + data.xp + " / " + data.xpForNextLevel, x, y, TEXT_DIM, false);
        y += 11;

        int barW = panelW - 5;
        float progress = data.xpForNextLevel > 0 ? (float) data.xp / data.xpForNextLevel : 0;
        int fillW = (int)(barW * Math.min(progress, 1.0f));
        ctx.fill(x, y, x + barW, y + 5, XP_BAR_BG);
        if (fillW > 0) ctx.fill(x, y, x + fillW, y + 5, XP_BAR_FG);
    }

    private void renderRightPanel(DrawContext ctx, int pLeft, int pTop) {
        int x = pLeft + PANEL_WIDTH / 2 + PADDING;
        int y = pTop + HEADER_H + PADDING;

        if (data.hasPendingLevelUp && data.options != null && !data.options.isEmpty()) {
            ctx.drawText(this.textRenderer, "LEVEL UP! Wähle ein Upgrade:", x, y, TEXT_CYAN, true);
            y += 20;
            ctx.drawText(this.textRenderer, "(Taste 1/2/3 oder Klick)", x, y, TEXT_DIM, false);
            y += 16;

            int optW = PANEL_WIDTH / 2 - PADDING * 2;
            int optH = 28;

            for (int i = 0; i < data.options.size(); i++) {
                PlayerStatsPacket.PlayerLevelUpOptionData opt = data.options.get(i);
                int oy = y + i * (optH + 6);

                // Box
                boolean hovered = (hoveredOption == i + 1);
                int boxBg = hovered ? 0xFF1A2A1A : BOX_BG;
                int boxBorder = hovered ? 0xFF00FF00 : BOX_BORDER;
                ctx.fill(x, oy, x + optW, oy + optH, boxBg);
                ctx.fill(x, oy, x + optW, oy + 1, boxBorder);
                ctx.fill(x, oy + optH - 1, x + optW, oy + optH, boxBorder);
                ctx.fill(x, oy, x + 1, oy + optH, boxBorder);
                ctx.fill(x + optW - 1, oy, x + optW, oy + optH, boxBorder);

                // Option-Nummer
                int numColor = hovered ? TEXT_WHITE : TEXT_DIM;
                ctx.drawText(this.textRenderer, "[" + opt.optionId() + "]", x + 4, oy + 4, numColor, false);

                // Rarity-Label
                int rarityColor = getRarityColor(opt.rarityName());
                ctx.drawText(this.textRenderer, opt.rarityName(), x + 22, oy + 4, rarityColor, false);

                // Stat + Wert
                ctx.drawText(this.textRenderer,
                    opt.statName() + "  +" + opt.value(),
                    x + 22, oy + 15, TEXT_WHITE, false);
            }
        } else {
            ctx.drawText(this.textRenderer, "KEIN LEVEL-UP AUSSTEHT", x, y, TEXT_DIM, false);
            y += 14;
            ctx.drawText(this.textRenderer, "Kämpfe gegen Monster", x, y, TEXT_DIM, false);
            y += 11;
            ctx.drawText(this.textRenderer, "um XP zu sammeln.", x, y, TEXT_DIM, false);
        }
    }

    private String getEffectString(PlayerStat stat, int value) {
        return switch (stat) {
            case STRENGTH -> "+" + String.format("%.1f", value * 0.5f) + " DMG";
            case DEFENSE  -> "+" + value + " Rüstung";
            case VITALITY -> "+" + (value * 2) + " MaxHP";
            case SPEED    -> "+" + (value * 3) + "% Tempo";
            case HASTE    -> "+" + (value * 5) + "% Angr.";
            case LUCK     -> "+" + String.format("%.1f", value * 0.5f) + " Glück";
            case TOUGHNESS-> "+" + (value * 5) + "% KBRes";
            default       -> "";
        };
    }

    private int getRarityColor(String rarityName) {
        return switch (rarityName) {
            case "EPIC"   -> 0xFFAA00FF;
            case "RARE"   -> 0xFF5599FF;
            default       -> 0xFFCCCCCC;
        };
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
