package com.chaosstream.client.widget;

import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.npc.stats.NPCStat;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.AlwaysSelectedEntryListWidget;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.UUID;

/**
 * Einzelner NPC-Eintrag in der scrollbaren Liste
 * Zeigt: Name, Klasse, Status, Level, HP-Bar, XP-Bar, Follow-Button
 */
@Environment(EnvType.CLIENT)
public class NPCListEntry extends AlwaysSelectedEntryListWidget.Entry<NPCListEntry> {
    private final NPCListWidget parentList;
    private final EconomyDataPacket.WorkerData workerData;
    private final MinecraftClient client;
    private final TextRenderer textRenderer;

    // UI Konstanten
    private static final int ENTRY_HEIGHT = 40;
    private static final int PADDING = 4;
    private static final int BAR_HEIGHT = 6;
    private static final int BUTTON_WIDTH = 60;
    private static final int BUTTON_HEIGHT = 16;

    // Terminal-Style Colors (angepasst an VillageTerminalScreen)
    private static final int BG_COLOR = 0xFF0A0A15;
    private static final int BG_HOVER_COLOR = 0xFF151525;
    private static final int BORDER_COLOR = 0xFF3A2A5A;
    private static final int TEXT_COLOR = 0xFF00FF00;       // Terminal-Grün
    private static final int TEXT_SECONDARY = 0xFF008800;   // Gedimmtes Grün
    private static final int TEXT_CYAN = 0xFF00DDDD;        // Cyan
    private static final int LABEL_COLOR = 0xFFAAAAAA;      // Grau

    // HP-Farben
    private static final int HP_HIGH = 0xFF00FF00;
    private static final int HP_MED = 0xFFFFAA00;
    private static final int HP_LOW = 0xFFFF5555;

    // XP-Farbe (Cyan)
    private static final int XP_COLOR = 0xFF00DDDD;

    // Bar-Hintergrund
    private static final int BAR_BG_COLOR = 0xFF1A1A2A;

    // Button
    private ButtonWidget followButton;
    private boolean isHovered = false;

    public NPCListEntry(NPCListWidget parentList, EconomyDataPacket.WorkerData workerData) {
        this.parentList = parentList;
        this.workerData = workerData;
        this.client = MinecraftClient.getInstance();
        this.textRenderer = client.textRenderer;
    }

    public EconomyDataPacket.WorkerData getWorkerData() {
        return workerData;
    }

    @Override
    public void render(DrawContext context, int index, int y, int x, int entryWidth, int entryHeight,
                       int mouseX, int mouseY, boolean hovered, float tickDelta) {
        this.isHovered = hovered;

        // Terminal-Style Hintergrund
        int bgColor = hovered ? BG_HOVER_COLOR : BG_COLOR;
        context.fill(x, y, x + entryWidth, y + entryHeight - 2, bgColor);

        // Terminal-Style Border (alle Seiten)
        drawTerminalBorder(context, x, y, entryWidth, entryHeight - 2);

        // Following-Indikator (grüner linker Rand)
        if (workerData.isFollowing && isFollowingMe()) {
            context.fill(x + 1, y + 1, x + 4, y + entryHeight - 3, HP_HIGH);
        }

        int contentX = x + PADDING + 6;
        int contentY = y + PADDING;

        // Zeile 1: "> Name (Lv.X) | Klasse | Status" - Terminal-Prefix
        String prefix = "> ";
        context.drawText(textRenderer, prefix, contentX, contentY, TEXT_SECONDARY, false);
        int prefixWidth = textRenderer.getWidth(prefix);

        // Name mit Level
        String nameText = workerData.name + " (Lv." + workerData.level + ")";
        context.drawText(textRenderer, nameText, contentX + prefixWidth, contentY, TEXT_COLOR, false);

        // Klasse (nach Name)
        int classX = contentX + prefixWidth + textRenderer.getWidth(nameText) + 10;
        String classPrefix = "| ";
        context.drawText(textRenderer, classPrefix, classX, contentY, TEXT_SECONDARY, false);
        classX += textRenderer.getWidth(classPrefix);
        context.drawText(textRenderer, workerData.jobClass, classX, contentY, getClassColor(workerData.jobClass), false);

        // Status (rechts von Klasse)
        int statusX = classX + textRenderer.getWidth(workerData.jobClass) + 10;
        context.drawText(textRenderer, "| ", statusX, contentY, TEXT_SECONDARY, false);
        statusX += textRenderer.getWidth("| ");
        context.drawText(textRenderer, workerData.status, statusX, contentY, getStatusColor(workerData.status), false);

        // Zeile 2: HP-Bar | XP-Bar | Kills
        contentY += 14;

        // HP Label + Bar
        context.drawText(textRenderer, "HP:", contentX, contentY, LABEL_COLOR, false);
        int barWidth = 55;
        int barStartX = contentX + textRenderer.getWidth("HP: ");
        drawProgressBar(context, barStartX, contentY + 1, barWidth, BAR_HEIGHT,
            workerData.currentHP, workerData.maxHP, getHPColor(workerData.currentHP, workerData.maxHP));
        String hpText = workerData.currentHP + "/" + workerData.maxHP;
        context.drawText(textRenderer, hpText, barStartX + barWidth + 4, contentY, TEXT_SECONDARY, false);

        // XP Label + Bar
        int xpLabelX = barStartX + barWidth + textRenderer.getWidth(hpText) + 15;
        context.drawText(textRenderer, "XP:", xpLabelX, contentY, LABEL_COLOR, false);
        int xpBarX = xpLabelX + textRenderer.getWidth("XP: ");
        float xpPercent = workerData.xpForNextLevel > 0 ? (float) workerData.xp / workerData.xpForNextLevel : 0;
        drawProgressBar(context, xpBarX, contentY + 1, barWidth, BAR_HEIGHT,
            workerData.xp, workerData.xpForNextLevel, XP_COLOR);
        String xpText = String.format("%.0f%%", xpPercent * 100);
        context.drawText(textRenderer, xpText, xpBarX + barWidth + 4, contentY, TEXT_CYAN, false);

        // Kills
        int killsX = xpBarX + barWidth + textRenderer.getWidth(xpText) + 15;
        context.drawText(textRenderer, "K:", killsX, contentY, LABEL_COLOR, false);
        context.drawText(textRenderer, String.valueOf(workerData.kills), killsX + textRenderer.getWidth("K: "), contentY, TEXT_CYAN, false);

        // Follow/Unfollow Button (rechts)
        int buttonX = x + entryWidth - BUTTON_WIDTH - PADDING - 6;
        int buttonY = y + (entryHeight - 2 - BUTTON_HEIGHT) / 2;
        renderFollowButton(context, buttonX, buttonY, mouseX, mouseY);
    }

    private void drawTerminalBorder(DrawContext context, int x, int y, int width, int height) {
        // Obere Linie
        context.fill(x, y, x + width, y + 1, BORDER_COLOR);
        // Untere Linie
        context.fill(x, y + height - 1, x + width, y + height, BORDER_COLOR);
        // Linke Linie
        context.fill(x, y, x + 1, y + height, BORDER_COLOR);
        // Rechte Linie
        context.fill(x + width - 1, y, x + width, y + height, BORDER_COLOR);
    }

    private void renderFollowButton(DrawContext context, int x, int y, int mouseX, int mouseY) {
        boolean buttonHovered = mouseX >= x && mouseX <= x + BUTTON_WIDTH && mouseY >= y && mouseY <= y + BUTTON_HEIGHT;

        String buttonText;
        int buttonBgColor;
        int buttonBorderColor;
        int textColor;
        boolean enabled = true;

        if (workerData.workerUUID == null) {
            // Kein UUID - Button deaktiviert
            buttonText = "[-]";
            buttonBgColor = 0xFF1A1A2A;
            buttonBorderColor = 0xFF2A2A3A;
            textColor = 0xFF555555;
            enabled = false;
        } else if (workerData.isFollowing && isFollowingMe()) {
            // Folgt mir - Unfollow
            buttonText = "[STOP]";
            buttonBgColor = buttonHovered ? 0xFF1A2A1A : 0xFF0A1A0A;
            buttonBorderColor = buttonHovered ? HP_HIGH : 0xFF006600;
            textColor = HP_HIGH;
        } else if (workerData.isFollowing) {
            // Folgt anderem Spieler
            buttonText = "[BUSY]";
            buttonBgColor = 0xFF2A1A1A;
            buttonBorderColor = 0xFF553333;
            textColor = HP_LOW;
            enabled = false;
        } else if (parentList.getFollowerCount() >= 3) {
            // Max Follower erreicht
            buttonText = "[MAX]";
            buttonBgColor = 0xFF1A1A2A;
            buttonBorderColor = 0xFF3A3A4A;
            textColor = 0xFF666666;
            enabled = false;
        } else {
            // Verfügbar - Follow
            buttonText = "[CALL]";
            buttonBgColor = buttonHovered ? 0xFF1A2A3A : 0xFF0A1A2A;
            buttonBorderColor = buttonHovered ? TEXT_CYAN : 0xFF006688;
            textColor = TEXT_CYAN;
        }

        // Terminal-Style Button Hintergrund
        context.fill(x, y, x + BUTTON_WIDTH, y + BUTTON_HEIGHT, buttonBgColor);

        // Terminal-Style Border
        context.fill(x, y, x + BUTTON_WIDTH, y + 1, buttonBorderColor);
        context.fill(x, y + BUTTON_HEIGHT - 1, x + BUTTON_WIDTH, y + BUTTON_HEIGHT, buttonBorderColor);
        context.fill(x, y, x + 1, y + BUTTON_HEIGHT, buttonBorderColor);
        context.fill(x + BUTTON_WIDTH - 1, y, x + BUTTON_WIDTH, y + BUTTON_HEIGHT, buttonBorderColor);

        // Button Text (zentriert)
        int textWidth = textRenderer.getWidth(buttonText);
        int textX = x + (BUTTON_WIDTH - textWidth) / 2;
        int textY = y + (BUTTON_HEIGHT - 8) / 2;
        context.drawText(textRenderer, buttonText, textX, textY, textColor, false);
    }

    private void drawProgressBar(DrawContext context, int x, int y, int width, int height, int current, int max, int color) {
        // Terminal-Style Hintergrund
        context.fill(x, y, x + width, y + height, BAR_BG_COLOR);

        // Fortschritt
        float progress = max > 0 ? Math.min(1.0f, (float) current / max) : 0;
        int progressWidth = (int) (width * progress);
        if (progressWidth > 0) {
            context.fill(x, y, x + progressWidth, y + height, color);
        }

        // Subtile Border
        context.fill(x, y, x + width, y + 1, 0xFF252535);
        context.fill(x, y + height - 1, x + width, y + height, 0xFF252535);
    }

    private int getHPColor(int current, int max) {
        float percent = max > 0 ? (float) current / max : 0;
        if (percent > 0.6f) return HP_HIGH;
        if (percent > 0.3f) return HP_MED;
        return HP_LOW;
    }

    private int getClassColor(String jobClass) {
        // Klassenbasierte Farben
        if (jobClass.contains("Heiler") || jobClass.contains("Healer")) return 0xFF00FF00;
        if (jobClass.contains("Schmied") || jobClass.contains("Blacksmith")) return 0xFFFF8C00;
        if (jobClass.contains("Sammler") || jobClass.contains("Gatherer")) return 0xFF00CED1;
        if (jobClass.contains("Wächter") || jobClass.contains("Guard")) return 0xFFFF4444;
        if (jobClass.contains("Koch") || jobClass.contains("Cook")) return 0xFFFFD700;
        return 0xFF4169E1; // Default: Royal Blue
    }

    private int getStatusColor(String status) {
        if ("Following".equals(status)) return HP_HIGH;
        if ("Combat".equals(status)) return HP_LOW;
        if ("Active".equals(status)) return TEXT_CYAN;
        return TEXT_SECONDARY;
    }

    private boolean isFollowingMe() {
        if (workerData.followingPlayerUUID == null) return false;
        UUID myUUID = client.player != null ? client.player.getUuid() : null;
        return myUUID != null && myUUID.equals(workerData.followingPlayerUUID);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return false;

        // Prüfe ob Button geklickt wurde
        int entryX = parentList.getRowLeft();
        int entryWidth = parentList.getRowWidth();
        int buttonX = entryX + entryWidth - BUTTON_WIDTH - PADDING - 5;

        // Button-Klick: Follow/Unfollow
        if (mouseX >= buttonX && mouseX <= buttonX + BUTTON_WIDTH) {
            onButtonClick();
            return true;
        }

        // Klick auf Zeile (nicht auf Button): Öffne NPC-Detail-Screen
        if (workerData.workerUUID != null) {
            ClientNetworkHandler.requestNPCDetail(workerData.workerUUID);
            return true;
        }

        return false;
    }

    private void onButtonClick() {
        if (workerData.workerUUID == null) return;

        if (workerData.isFollowing && isFollowingMe()) {
            // Unfollow
            ClientNetworkHandler.sendFollowNPCRequest(workerData.workerUUID, false);
        } else if (!workerData.isFollowing && parentList.getFollowerCount() < 3) {
            // Follow
            ClientNetworkHandler.sendFollowNPCRequest(workerData.workerUUID, true);
        }
    }

    @Override
    public Text getNarration() {
        return Text.literal(workerData.name + " - " + workerData.jobClass + " Level " + workerData.level);
    }

    public boolean isHovered() {
        return isHovered;
    }

    public static int getEntryHeight() {
        return ENTRY_HEIGHT;
    }
}
