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

        // Hintergrund
        int bgColor = hovered ? BG_HOVER_COLOR : BG_COLOR;
        context.fill(x, y, x + entryWidth, y + entryHeight, bgColor);

        // Border unten
        context.fill(x, y + entryHeight - 1, x + entryWidth, y + entryHeight, BORDER_COLOR);

        // Following-Indikator (grüner linker Rand)
        if (workerData.isFollowing && isFollowingMe()) {
            context.fill(x, y, x + 3, y + entryHeight, HP_HIGH);
        }

        int contentX = x + PADDING + 5;
        int contentY = y + PADDING;

        // Zeile 1: Name (Level) | Klasse | Status
        // Name mit Level
        String nameText = workerData.name + " (Lv." + workerData.level + ")";
        context.drawText(textRenderer, nameText, contentX, contentY, TEXT_COLOR, true);

        // Klasse (nach Name)
        int classX = contentX + textRenderer.getWidth(nameText) + 15;
        context.drawText(textRenderer, workerData.jobClass, classX, contentY, getClassColor(workerData.jobClass), false);

        // Status (rechts von Klasse)
        int statusX = classX + textRenderer.getWidth(workerData.jobClass) + 15;
        context.drawText(textRenderer, workerData.status, statusX, contentY, getStatusColor(workerData.status), false);

        // Zeile 2: HP-Bar | XP-Bar | Kills
        contentY += 14;

        // HP-Bar
        int barWidth = 60;
        drawProgressBar(context, contentX, contentY, barWidth, BAR_HEIGHT,
            workerData.currentHP, workerData.maxHP, getHPColor(workerData.currentHP, workerData.maxHP));
        String hpText = workerData.currentHP + "/" + workerData.maxHP;
        context.drawText(textRenderer, hpText, contentX + barWidth + 4, contentY - 1, TEXT_SECONDARY, false);

        // XP-Bar
        int xpBarX = contentX + barWidth + 50;
        float xpPercent = workerData.xpForNextLevel > 0 ? (float) workerData.xp / workerData.xpForNextLevel : 0;
        drawProgressBar(context, xpBarX, contentY, barWidth, BAR_HEIGHT,
            workerData.xp, workerData.xpForNextLevel, XP_COLOR);
        String xpText = String.format("%.0f%%", xpPercent * 100);
        context.drawText(textRenderer, xpText, xpBarX + barWidth + 4, contentY - 1, TEXT_SECONDARY, false);

        // Kills
        int killsX = xpBarX + barWidth + 40;
        context.drawText(textRenderer, "Kills: " + workerData.kills, killsX, contentY - 1, TEXT_SECONDARY, false);

        // Follow/Unfollow Button (rechts)
        int buttonX = x + entryWidth - BUTTON_WIDTH - PADDING - 5;
        int buttonY = y + (entryHeight - BUTTON_HEIGHT) / 2;
        renderFollowButton(context, buttonX, buttonY, mouseX, mouseY);
    }

    private void renderFollowButton(DrawContext context, int x, int y, int mouseX, int mouseY) {
        boolean buttonHovered = mouseX >= x && mouseX <= x + BUTTON_WIDTH && mouseY >= y && mouseY <= y + BUTTON_HEIGHT;

        String buttonText;
        int buttonColor;
        boolean enabled = true;

        if (workerData.workerUUID == null) {
            // Kein UUID - Button deaktiviert
            buttonText = "-";
            buttonColor = 0xFF404040;
            enabled = false;
        } else if (workerData.isFollowing && isFollowingMe()) {
            // Folgt mir - Unfollow
            buttonText = "Unfollow";
            buttonColor = buttonHovered ? 0xFF00AA00 : 0xFF008800;
        } else if (workerData.isFollowing) {
            // Folgt anderem Spieler
            buttonText = "Busy";
            buttonColor = 0xFF884444;
            enabled = false;
        } else if (parentList.getFollowerCount() >= 3) {
            // Max Follower erreicht
            buttonText = "Max";
            buttonColor = 0xFF666666;
            enabled = false;
        } else {
            // Verfügbar - Follow
            buttonText = "Follow";
            buttonColor = buttonHovered ? 0xFF4A90D9 : 0xFF3A7AB9;
        }

        // Button Hintergrund
        context.fill(x, y, x + BUTTON_WIDTH, y + BUTTON_HEIGHT, buttonColor);

        // Button Border
        if (enabled && buttonHovered) {
            context.fill(x, y, x + BUTTON_WIDTH, y + 1, 0xFFFFFFFF);
            context.fill(x, y + BUTTON_HEIGHT - 1, x + BUTTON_WIDTH, y + BUTTON_HEIGHT, 0xFFFFFFFF);
            context.fill(x, y, x + 1, y + BUTTON_HEIGHT, 0xFFFFFFFF);
            context.fill(x + BUTTON_WIDTH - 1, y, x + BUTTON_WIDTH, y + BUTTON_HEIGHT, 0xFFFFFFFF);
        }

        // Button Text (zentriert)
        int textWidth = textRenderer.getWidth(buttonText);
        int textX = x + (BUTTON_WIDTH - textWidth) / 2;
        int textY = y + (BUTTON_HEIGHT - 8) / 2;
        context.drawText(textRenderer, buttonText, textX, textY, enabled ? TEXT_COLOR : 0xFF888888, false);
    }

    private void drawProgressBar(DrawContext context, int x, int y, int width, int height, int current, int max, int color) {
        // Hintergrund
        context.fill(x, y, x + width, y + height, 0xFF404040);

        // Fortschritt
        float progress = max > 0 ? Math.min(1.0f, (float) current / max) : 0;
        int progressWidth = (int) (width * progress);
        if (progressWidth > 0) {
            context.fill(x, y, x + progressWidth, y + height, color);
        }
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
        if ("Active".equals(status)) return ACCENT_COLOR;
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
