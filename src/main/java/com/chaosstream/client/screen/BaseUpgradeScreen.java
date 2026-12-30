package com.chaosstream.client.screen;

import com.chaosstream.baseupgrade.WallTier;
import com.chaosstream.network.BaseUpgradeChoicePacket;
import com.chaosstream.network.BaseUpgradeDataPacket;
import com.chaosstream.network.WallCaptureRequestPacket;
import io.netty.buffer.Unpooled;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

/**
 * Base-Upgrade-Screen im Terminal-Stil (analog PlayerUpgradeScreen).
 *
 * Zeigt aktuellen Base-Level-Fortschritt (links) und bei Level-Up 3 Optionen (rechts).
 * Nur der Host/Streamer kann hier tatsächlich wählen (Server prüft Operator-Rechte).
 */
@Environment(EnvType.CLIENT)
public class BaseUpgradeScreen extends Screen {

    private final BaseUpgradeDataPacket data;

    private static final int BG_COLOR       = 0xE8101010;
    private static final int HEADER_COLOR   = 0xFF1A0A2E;
    private static final int BOX_BG         = 0xFF0A0A15;
    private static final int BOX_BORDER     = 0xFF3A2A5A;
    private static final int BORDER_COLOR   = 0xFF4A1A7A;
    private static final int TEXT_COLOR     = 0xFF00FF00;
    private static final int TEXT_DIM       = 0xFF008800;
    private static final int TEXT_CYAN      = 0xFF00DDDD;
    private static final int TEXT_WHITE     = 0xFFFFFFFF;
    private static final int XP_BAR_BG      = 0xFF1A1A1A;
    private static final int XP_BAR_FG      = 0xFF44FF44;

    private static final int PANEL_WIDTH  = 500;
    private static final int PANEL_HEIGHT = 360;
    private static final int PADDING      = 14;
    private static final int HEADER_H     = 28;

    private int hoveredOption = -1;
    private int hoveredCaptureControl = -1;

    private static int captureRadius = 30;
    private static final int CAPTURE_MIN_RADIUS = 5;
    private static final int CAPTURE_MAX_RADIUS = 128;
    private static final int CAPTURE_LABEL_Y_OFFSET   = 155;
    private static final int CAPTURE_ROW_Y_OFFSET      = 167;
    private static final int CAPTURE_ROW_H             = 20;
    private static final int CAPTURE_STEP_W            = 20;
    private static final int CAPTURE_GAP               = 4;

    public BaseUpgradeScreen(BaseUpgradeDataPacket data) {
        super(Text.literal("Base Upgrade"));
        this.data = data;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (data != null && data.hasPendingUpgrade) {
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
        if (data != null && data.hasPendingUpgrade && button == 0) {
            int choice = getOptionAt(mouseX, mouseY);
            if (choice != -1) {
                sendChoice(choice);
                this.close();
                return true;
            }
        }

        if (button == 0) {
            int control = getCaptureControlAt(mouseX, mouseY);
            if (control == 0) {
                captureRadius = Math.max(CAPTURE_MIN_RADIUS, captureRadius - 5);
                return true;
            } else if (control == 1) {
                sendCaptureRequest();
                return true;
            } else if (control == 2) {
                captureRadius = Math.min(CAPTURE_MAX_RADIUS, captureRadius + 5);
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        hoveredOption = (data != null && data.hasPendingUpgrade) ? getOptionAt(mouseX, mouseY) : -1;
        hoveredCaptureControl = getCaptureControlAt(mouseX, mouseY);
    }

    /**
     * Gibt 0 (Minus), 1 (Erfassen-Button) oder 2 (Plus) zurück, sonst -1.
     */
    private int getCaptureControlAt(double mouseX, double mouseY) {
        int pLeft = this.width / 2 - PANEL_WIDTH / 2;
        int pTop  = this.height / 2 - PANEL_HEIGHT / 2;
        int x = pLeft + PADDING;
        int y = pTop + CAPTURE_ROW_Y_OFFSET;
        int panelW = PANEL_WIDTH / 2 - PADDING * 2;

        int minusX0 = x;
        int minusX1 = x + CAPTURE_STEP_W;
        int plusX1 = x + panelW;
        int plusX0 = plusX1 - CAPTURE_STEP_W;
        int captureX0 = minusX1 + CAPTURE_GAP;
        int captureX1 = plusX0 - CAPTURE_GAP;

        if (mouseY < y || mouseY > y + CAPTURE_ROW_H) return -1;

        if (mouseX >= minusX0 && mouseX <= minusX1) return 0;
        if (mouseX >= captureX0 && mouseX <= captureX1) return 1;
        if (mouseX >= plusX0 && mouseX <= plusX1) return 2;
        return -1;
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
        new BaseUpgradeChoicePacket(choice).write(buf);
        ClientPlayNetworking.send(BaseUpgradeChoicePacket.ID, buf);
    }

    private void sendCaptureRequest() {
        PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
        new WallCaptureRequestPacket(captureRadius).write(buf);
        ClientPlayNetworking.send(WallCaptureRequestPacket.ID, buf);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context);

        int pLeft = this.width / 2 - PANEL_WIDTH / 2;
        int pTop  = this.height / 2 - PANEL_HEIGHT / 2;

        context.fill(pLeft, pTop, pLeft + PANEL_WIDTH, pTop + PANEL_HEIGHT, BG_COLOR);

        context.fill(pLeft, pTop, pLeft + PANEL_WIDTH, pTop + 1, BORDER_COLOR);
        context.fill(pLeft, pTop + PANEL_HEIGHT - 1, pLeft + PANEL_WIDTH, pTop + PANEL_HEIGHT, BORDER_COLOR);
        context.fill(pLeft, pTop, pLeft + 1, pTop + PANEL_HEIGHT, BORDER_COLOR);
        context.fill(pLeft + PANEL_WIDTH - 1, pTop, pLeft + PANEL_WIDTH, pTop + PANEL_HEIGHT, BORDER_COLOR);

        context.fill(pLeft, pTop, pLeft + PANEL_WIDTH, pTop + HEADER_H, HEADER_COLOR);
        String header = "BASE UPGRADE" + (data != null ? " - Level " + data.level : "");
        int headerW = this.textRenderer.getWidth(header);
        context.drawText(this.textRenderer, header, pLeft + (PANEL_WIDTH - headerW) / 2, pTop + 10, TEXT_CYAN, true);

        int midX = pLeft + PANEL_WIDTH / 2;
        context.fill(midX, pTop + HEADER_H, midX + 1, pTop + PANEL_HEIGHT, BOX_BORDER);

        renderLeftPanel(context, pLeft, pTop);
        renderRightPanel(context, pLeft, pTop);

        super.render(context, mouseX, mouseY, delta);
    }

    private void renderLeftPanel(DrawContext ctx, int pLeft, int pTop) {
        int x = pLeft + PADDING;
        int y = pTop + HEADER_H + PADDING;
        int panelW = PANEL_WIDTH / 2 - PADDING * 2;

        if (data == null) {
            ctx.drawText(this.textRenderer, "Keine Base-Daten empfangen.", x, y, TEXT_DIM, false);
            return;
        }

        ctx.drawText(this.textRenderer, "BASE-STATUS", x, y, TEXT_COLOR, true);
        y += 14;

        String wallTierName = WallTier.fromIndex(data.wallTierIndex).getDisplayName();
        ctx.drawText(this.textRenderer, "Mauer-Tier: " + wallTierName, x, y, TEXT_WHITE, false);
        y += 11;
        ctx.drawText(this.textRenderer, "Turm-Slots: " + data.maxTowerSlots, x, y, TEXT_WHITE, false);
        y += 11;
        ctx.drawText(this.textRenderer, "Mauer-HP-Bonus: +" + data.wallHPBonus, x, y, TEXT_WHITE, false);
        y += 11;
        ctx.drawText(this.textRenderer, "Kampfkraft-Buff: +" + data.damageBoostPercent + "%", x, y,
            data.damageBoostPercent > 0 ? TEXT_COLOR : TEXT_DIM, false);
        y += 11;
        ctx.drawText(this.textRenderer, "Ressourcen-Ertrag: +" + data.resourceYieldPercent + "%", x, y,
            data.resourceYieldPercent > 0 ? TEXT_COLOR : TEXT_DIM, false);
        y += 11;
        ctx.drawText(this.textRenderer, "Mauer-Regen: +" + data.wallRegenPerInterval + " HP/10s", x, y,
            data.wallRegenPerInterval > 0 ? TEXT_COLOR : TEXT_DIM, false);
        y += 16;

        ctx.drawText(this.textRenderer, "XP: " + data.xp + " / " + data.xpForNextLevel, x, y, TEXT_DIM, false);
        y += 11;

        int barW = panelW - 5;
        float progress = data.xpForNextLevel > 0 ? (float) data.xp / data.xpForNextLevel : 0;
        int fillW = (int) (barW * Math.min(progress, 1.0f));
        ctx.fill(x, y, x + barW, y + 5, XP_BAR_BG);
        if (fillW > 0) ctx.fill(x, y, x + fillW, y + 5, XP_BAR_FG);

        renderCaptureRow(ctx, pLeft, pTop, panelW);
    }

    private void renderCaptureRow(DrawContext ctx, int pLeft, int pTop, int panelW) {
        int x = pLeft + PADDING;
        int labelY = pTop + CAPTURE_LABEL_Y_OFFSET;
        int rowY = pTop + CAPTURE_ROW_Y_OFFSET;

        ctx.drawText(this.textRenderer, "Mauer erfassen (Radius " + captureRadius + "):", x, labelY, TEXT_COLOR, false);

        int minusX0 = x;
        int minusX1 = x + CAPTURE_STEP_W;
        int plusX1 = x + panelW;
        int plusX0 = plusX1 - CAPTURE_STEP_W;
        int captureX0 = minusX1 + CAPTURE_GAP;
        int captureX1 = plusX0 - CAPTURE_GAP;

        drawCaptureBox(ctx, minusX0, rowY, minusX1, rowY + CAPTURE_ROW_H, "-", hoveredCaptureControl == 0);
        drawCaptureBox(ctx, captureX0, rowY, captureX1, rowY + CAPTURE_ROW_H, "🧱 Erfassen", hoveredCaptureControl == 1);
        drawCaptureBox(ctx, plusX0, rowY, plusX1, rowY + CAPTURE_ROW_H, "+", hoveredCaptureControl == 2);
    }

    private void drawCaptureBox(DrawContext ctx, int x0, int y0, int x1, int y1, String label, boolean hovered) {
        int boxBg = hovered ? 0xFF1A2A1A : BOX_BG;
        int boxBorder = hovered ? 0xFF00FF00 : BOX_BORDER;
        ctx.fill(x0, y0, x1, y1, boxBg);
        ctx.fill(x0, y0, x1, y0 + 1, boxBorder);
        ctx.fill(x0, y1 - 1, x1, y1, boxBorder);
        ctx.fill(x0, y0, x0 + 1, y1, boxBorder);
        ctx.fill(x1 - 1, y0, x1, y1, boxBorder);

        int textW = this.textRenderer.getWidth(label);
        int textX = x0 + (x1 - x0 - textW) / 2;
        int textY = y0 + (y1 - y0 - 8) / 2;
        ctx.drawText(this.textRenderer, label, textX, textY, hovered ? TEXT_WHITE : TEXT_DIM, false);
    }

    private void renderRightPanel(DrawContext ctx, int pLeft, int pTop) {
        int x = pLeft + PANEL_WIDTH / 2 + PADDING;
        int y = pTop + HEADER_H + PADDING;

        if (data != null && data.hasPendingUpgrade && data.options != null && !data.options.isEmpty()) {
            ctx.drawText(this.textRenderer, "LEVEL UP! Wähle ein Upgrade:", x, y, TEXT_CYAN, true);
            y += 20;
            ctx.drawText(this.textRenderer, "(Taste 1/2/3 oder Klick)", x, y, TEXT_DIM, false);
            y += 16;

            int optW = PANEL_WIDTH / 2 - PADDING * 2;
            int optH = 28;

            for (int i = 0; i < data.options.size(); i++) {
                BaseUpgradeDataPacket.BaseUpgradeOptionData opt = data.options.get(i);
                int oy = y + i * (optH + 6);

                boolean hovered = (hoveredOption == i + 1);
                int boxBg = hovered ? 0xFF1A2A1A : BOX_BG;
                int boxBorder = hovered ? 0xFF00FF00 : BOX_BORDER;
                ctx.fill(x, oy, x + optW, oy + optH, boxBg);
                ctx.fill(x, oy, x + optW, oy + 1, boxBorder);
                ctx.fill(x, oy + optH - 1, x + optW, oy + optH, boxBorder);
                ctx.fill(x, oy, x + 1, oy + optH, boxBorder);
                ctx.fill(x + optW - 1, oy, x + optW, oy + optH, boxBorder);

                int numColor = hovered ? TEXT_WHITE : TEXT_DIM;
                ctx.drawText(this.textRenderer, "[" + opt.optionId() + "]", x + 4, oy + 4, numColor, false);

                int rarityColor = getRarityColor(opt.rarityName());
                ctx.drawText(this.textRenderer, opt.rarityName(), x + 22, oy + 4, rarityColor, false);

                ctx.drawText(this.textRenderer, opt.displayString(), x + 22, oy + 15, TEXT_WHITE, false);
            }
        } else {
            ctx.drawText(this.textRenderer, "KEIN LEVEL-UP AUSSTEHT", x, y, TEXT_DIM, false);
            y += 14;
            ctx.drawText(this.textRenderer, "Überstehe Nächte, sammle", x, y, TEXT_DIM, false);
            y += 11;
            ctx.drawText(this.textRenderer, "Ressourcen und repariere die", x, y, TEXT_DIM, false);
            y += 11;
            ctx.drawText(this.textRenderer, "Mauer um Base-XP zu erhalten.", x, y, TEXT_DIM, false);
        }
    }

    private int getRarityColor(String rarityName) {
        return switch (rarityName) {
            case "EPIC" -> 0xFFAA00FF;
            case "RARE" -> 0xFF5599FF;
            default -> 0xFFCCCCCC;
        };
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
