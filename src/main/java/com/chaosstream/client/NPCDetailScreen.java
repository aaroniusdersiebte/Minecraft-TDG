package com.chaosstream.client;

import com.chaosstream.client.hud.NPCDetailData;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.NPCActionPacket;
import com.chaosstream.npc.stats.NPCStat;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.Map;

/**
 * NPC-Detail-Screen im Terminal-Stil
 * Wird bei Rechtsklick auf Worker-NPC geöffnet
 */
@Environment(EnvType.CLIENT)
public class NPCDetailScreen extends Screen {
    private final NPCDetailData data;

    // Animation
    private long openTime;
    private static final long DECRYPT_DURATION_MS = 800;
    private static final String GLITCH_CHARS = "!@#$%^&*0123456789";

    // Layout
    private static final int PANEL_WIDTH = 500;
    private static final int PANEL_HEIGHT = 420;
    private static final int PADDING = 12;
    private static final int HEADER_HEIGHT = 28;

    // Terminal-Style Colors (aus ResourceFlowOverlay)
    private static final int BG_COLOR = 0xE8101010;
    private static final int HEADER_COLOR = 0xFF1A0A2E;
    private static final int BOX_BG_COLOR = 0xFF0A0A15;
    private static final int BOX_BORDER_COLOR = 0xFF3A2A5A;
    private static final int BORDER_COLOR = 0xFF4A1A7A;
    private static final int SCANLINE_COLOR = 0x08FFFFFF;
    private static final int TEXT_COLOR = 0xFF00FF00;
    private static final int TEXT_DIM = 0xFF008800;
    private static final int TEXT_CYAN = 0xFF00DDDD;
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int POSITIVE_COLOR = 0xFF00FF00;
    private static final int NEGATIVE_COLOR = 0xFFFF5555;
    private static final int WARNING_COLOR = 0xFFFFAA00;
    private static final int BUTTON_COLOR = 0xFF2A1A4A;
    private static final int BUTTON_HOVER_COLOR = 0xFF3A2A6A;
    private static final int HP_BAR_BG = 0xFF1A1A1A;
    private static final int HP_BAR_FG = 0xFFFF4444;
    private static final int XP_BAR_BG = 0xFF1A1A1A;
    private static final int XP_BAR_FG = 0xFF44FF44;

    // Klassen für Klassenwechsel-Buttons
    private static final String[] NPC_CLASSES = {
        "STONE_MINER", "IRON_MINER", "GOLD_MINER", "FARMER", "MUSHROOM_COLLECTOR", "WOOD_COLLECTOR",
        "COOK", "BLACKSMITH", "ALCHEMIST", "BLASTER", "HEALER", "BUILDER"
    };

    public NPCDetailScreen(NPCDetailData data) {
        super(Text.literal("NPC Details"));
        this.data = data;
    }

    @Override
    protected void init() {
        super.init();
        this.openTime = System.currentTimeMillis();

        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int panelLeft = centerX - PANEL_WIDTH / 2;
        int panelTop = centerY - PANEL_HEIGHT / 2;

        // Buttons rechts im Panel
        int buttonX = panelLeft + PANEL_WIDTH - 130;
        int buttonY = panelTop + HEADER_HEIGHT + 80;
        int buttonWidth = 110;
        int buttonHeight = 20;

        // Follow/Unfollow Button
        if (data.isFollowing) {
            this.addDrawableChild(ButtonWidget.builder(Text.literal("UNFOLLOW"), button -> {
                ClientNetworkHandler.sendNPCAction(data.workerUUID, NPCActionPacket.Action.UNFOLLOW);
            }).dimensions(buttonX, buttonY, buttonWidth, buttonHeight).build());
        } else {
            this.addDrawableChild(ButtonWidget.builder(Text.literal("FOLLOW"), button -> {
                ClientNetworkHandler.sendNPCAction(data.workerUUID, NPCActionPacket.Action.FOLLOW);
            }).dimensions(buttonX, buttonY, buttonWidth, buttonHeight).build());
        }

        // AI Reset Button
        this.addDrawableChild(ButtonWidget.builder(Text.literal("AI RESET"), button -> {
            ClientNetworkHandler.sendNPCAction(data.workerUUID, NPCActionPacket.Action.RESET_AI);
        }).dimensions(buttonX, buttonY + 25, buttonWidth, buttonHeight).build());

        // Heal Button
        this.addDrawableChild(ButtonWidget.builder(Text.literal("HEILEN"), button -> {
            ClientNetworkHandler.sendNPCAction(data.workerUUID, NPCActionPacket.Action.HEAL_NPC);
        }).dimensions(buttonX, buttonY + 50, buttonWidth, buttonHeight).build());

        // Klassenwechsel-Buttons (Admin-GUI: immer sichtbar, kein Cooldown-Check)
        int classButtonY = buttonY + 70;
        int classButtonWidth = 52;
        int classButtonHeight = 18;
        int col = 0;
        int row = 0;

        for (String npcClass : NPC_CLASSES) {
            if (npcClass.equals(data.npcClassName)) continue; // Aktuelle Klasse überspringen

            String displayName = getShortClassName(npcClass);
            int bx = panelLeft + PADDING + col * (classButtonWidth + 4);
            int by = panelTop + PANEL_HEIGHT - 75 + row * (classButtonHeight + 3);

            final String targetClass = npcClass;
            this.addDrawableChild(ButtonWidget.builder(Text.literal(displayName), button -> {
                ClientNetworkHandler.sendNPCAction(data.workerUUID, NPCActionPacket.Action.CHANGE_CLASS, targetClass.toLowerCase());
            }).dimensions(bx, by, classButtonWidth, classButtonHeight).build());

            col++;
            if (col >= 6) {
                col = 0;
                row++;
            }
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Dunkler Hintergrund
        this.renderBackground(context);

        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int panelLeft = centerX - PANEL_WIDTH / 2;
        int panelTop = centerY - PANEL_HEIGHT / 2;

        // Decrypt-Animation Progress
        long elapsed = System.currentTimeMillis() - openTime;
        float decryptProgress = Math.min(1.0f, (float) elapsed / DECRYPT_DURATION_MS);

        // Panel-Hintergrund
        context.fill(panelLeft, panelTop, panelLeft + PANEL_WIDTH, panelTop + PANEL_HEIGHT, BG_COLOR);

        // Border
        drawBorder(context, panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT, BORDER_COLOR);

        // Header
        context.fill(panelLeft + 2, panelTop + 2, panelLeft + PANEL_WIDTH - 2, panelTop + HEADER_HEIGHT, HEADER_COLOR);
        String header = decrypt("> NPC_TERMINAL.exe", decryptProgress, 0);
        context.drawText(this.textRenderer, header, panelLeft + 8, panelTop + 9, TEXT_COLOR, false);

        // Blinkender Cursor
        if (elapsed % 1000 < 500) {
            context.drawText(this.textRenderer, "_", panelLeft + 8 + textRenderer.getWidth(header), panelTop + 9, TEXT_COLOR, false);
        }

        // Scanlines
        drawScanlines(context, panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT);

        // Content
        int contentY = panelTop + HEADER_HEIGHT + 10;

        // === WORKER INFO BOX ===
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - 2 * PADDING;
        drawBox(context, boxX, contentY, boxWidth, 45);

        String workerLabel = decrypt("WORKER: ", decryptProgress, 50);
        String workerName = decrypt(data.viewerName, decryptProgress, 100);
        context.drawText(this.textRenderer, workerLabel, boxX + 8, contentY + 8, TEXT_DIM, false);
        context.drawText(this.textRenderer, workerName, boxX + 8 + textRenderer.getWidth(workerLabel), contentY + 8, TEXT_WHITE, false);

        String classLabel = decrypt("KLASSE: ", decryptProgress, 150);
        String className = decrypt(data.getClassDisplayName(), decryptProgress, 200);
        context.drawText(this.textRenderer, classLabel, boxX + 8, contentY + 22, TEXT_DIM, false);
        context.drawText(this.textRenderer, className, boxX + 8 + textRenderer.getWidth(classLabel), contentY + 22, TEXT_CYAN, false);

        String statusLabel = decrypt("STATUS: ", decryptProgress, 250);
        String status = data.isFollowing ? "Following" : "Active";
        int statusColor = data.isFollowing ? TEXT_CYAN : POSITIVE_COLOR;
        context.drawText(this.textRenderer, statusLabel, boxX + 200, contentY + 22, TEXT_DIM, false);
        context.drawText(this.textRenderer, decrypt(status, decryptProgress, 300), boxX + 200 + textRenderer.getWidth(statusLabel), contentY + 22, statusColor, false);

        contentY += 55;

        // === STATS BOX (links) ===
        int statsBoxWidth = 180;
        drawBox(context, boxX, contentY, statsBoxWidth, 212);

        context.drawText(this.textRenderer, decrypt("STATS", decryptProgress, 350), boxX + 8, contentY + 6, TEXT_COLOR, false);

        // Level
        context.drawText(this.textRenderer, "Level: " + data.level, boxX + 8, contentY + 22, TEXT_WHITE, false);

        // XP Bar
        context.drawText(this.textRenderer, "XP:", boxX + 8, contentY + 36, TEXT_DIM, false);
        drawProgressBar(context, boxX + 30, contentY + 36, 100, 10, data.getXPPercent(), XP_BAR_BG, XP_BAR_FG);
        context.drawText(this.textRenderer, data.xp + "/" + data.xpForNextLevel, boxX + 135, contentY + 36, TEXT_DIM, false);

        // HP Bar
        context.drawText(this.textRenderer, "HP:", boxX + 8, contentY + 50, TEXT_DIM, false);
        drawProgressBar(context, boxX + 30, contentY + 50, 100, 10, data.getHPPercent(), HP_BAR_BG, HP_BAR_FG);
        context.drawText(this.textRenderer, data.currentHP + "/" + data.maxHP, boxX + 135, contentY + 50, TEXT_DIM, false);

        // Kills & Damage
        context.drawText(this.textRenderer, "Kills: " + data.kills, boxX + 8, contentY + 66, TEXT_DIM, false);
        context.drawText(this.textRenderer, "Damage: " + data.damageDealt, boxX + 8, contentY + 78, TEXT_DIM, false);

        // Attribute
        context.drawText(this.textRenderer, "--- ATTRIBUTE ---", boxX + 8, contentY + 94, TEXT_COLOR, false);

        int attrY = contentY + 108;
        for (NPCStat stat : NPCStat.values()) {
            int value = data.stats.getOrDefault(stat, 0);
            String statLine = stat.getShortCode() + ": " + value + " " + getStatBonus(stat, value);
            int color = value > 0 ? TEXT_WHITE : TEXT_DIM;
            context.drawText(this.textRenderer, statLine, boxX + 8, attrY, color, false);
            attrY += 10;
        }

        // === AKTIONEN BOX (rechts) ===
        int actionsBoxX = boxX + statsBoxWidth + 10;
        int actionsBoxWidth = PANEL_WIDTH - 2 * PADDING - statsBoxWidth - 10;
        drawBox(context, actionsBoxX, contentY, actionsBoxWidth, 90);
        context.drawText(this.textRenderer, decrypt("AKTIONEN", decryptProgress, 400), actionsBoxX + 8, contentY + 6, TEXT_COLOR, false);

        // (Buttons werden von Minecraft gerendert)

        // === INVENTAR BOX (rechts unten, nur bei Follower) ===
        if (data.isFollowing && !data.inventory.isEmpty()) {
            int invBoxY = contentY + 100;
            drawBox(context, actionsBoxX, invBoxY, actionsBoxWidth, 80);
            context.drawText(this.textRenderer, decrypt("INVENTAR", decryptProgress, 450), actionsBoxX + 8, invBoxY + 6, TEXT_COLOR, false);

            int invY = invBoxY + 20;
            for (Map.Entry<ResourceType, Integer> entry : data.inventory.entrySet()) {
                if (entry.getValue() > 0) {
                    String invLine = entry.getKey().getDisplayName() + ": " + entry.getValue();
                    context.drawText(this.textRenderer, invLine, actionsBoxX + 8, invY, TEXT_CYAN, false);
                    invY += 10;
                    if (invY > invBoxY + 68) break; // Max 5 Einträge
                }
            }
            context.drawText(this.textRenderer, "Gesamt: " + data.getTotalInventoryItems() + " Items", actionsBoxX + 8, invBoxY + 66, TEXT_DIM, false);
        }

        // === KLASSENWECHSEL BEREICH ===
        int classChangeY = panelTop + PANEL_HEIGHT - 100;
        drawBox(context, boxX, classChangeY, boxWidth, 85);
        context.drawText(this.textRenderer, decrypt("UMSCHULEN", decryptProgress, 500), boxX + 8, classChangeY + 6, TEXT_COLOR, false);

        // Cooldown neben UMSCHULEN anzeigen (nicht darunter, wird von Buttons überdeckt)
        if (data.hasCooldown()) {
            context.drawText(this.textRenderer, "(" + data.getFormattedCooldown() + ")", boxX + 85, classChangeY + 6, WARNING_COLOR, false);
        }

        // (Klassen-Buttons werden von Minecraft gerendert)

        // Footer
        context.drawText(this.textRenderer, "[ESC] Schliessen", panelLeft + 8, panelTop + PANEL_HEIGHT - 14, TEXT_DIM, false);

        // Render Widgets (Buttons)
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawBox(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + height, BOX_BG_COLOR);
        drawBorder(context, x, y, width, height, BOX_BORDER_COLOR);
    }

    private void drawBorder(DrawContext context, int x, int y, int width, int height, int color) {
        // Oben
        context.fill(x, y, x + width, y + 1, color);
        // Unten
        context.fill(x, y + height - 1, x + width, y + height, color);
        // Links
        context.fill(x, y, x + 1, y + height, color);
        // Rechts
        context.fill(x + width - 1, y, x + width, y + height, color);
    }

    private void drawScanlines(DrawContext context, int x, int y, int width, int height) {
        for (int line = 0; line < height; line += 3) {
            context.fill(x, y + line, x + width, y + line + 1, SCANLINE_COLOR);
        }
    }

    private void drawProgressBar(DrawContext context, int x, int y, int width, int height, int percent, int bgColor, int fgColor) {
        context.fill(x, y, x + width, y + height, bgColor);
        int fillWidth = (width * percent) / 100;
        context.fill(x, y, x + fillWidth, y + height, fgColor);
    }

    private String decrypt(String text, float progress, int delayMs) {
        if (progress >= 1.0f) return text;

        long elapsed = System.currentTimeMillis() - openTime;
        float adjustedProgress = Math.max(0, (elapsed - delayMs) / (float) DECRYPT_DURATION_MS);
        if (adjustedProgress >= 1.0f) return text;

        StringBuilder result = new StringBuilder();
        int revealCount = (int) (text.length() * adjustedProgress);

        for (int i = 0; i < text.length(); i++) {
            if (i < revealCount) {
                result.append(text.charAt(i));
            } else if (adjustedProgress > 0) {
                result.append(GLITCH_CHARS.charAt((int) (Math.random() * GLITCH_CHARS.length())));
            } else {
                result.append(' ');
            }
        }
        return result.toString();
    }

    private String getStatBonus(NPCStat stat, int value) {
        if (value == 0) return "";
        return switch (stat) {
            case STRENGTH -> "(+" + (value * 10) + "% DMG)";
            case DEFENSE -> "(" + (value * 4) + "% Armor)";
            case DEXTERITY -> "(+" + (value * 5) + "% AtkSpd)";
            case CRITICAL -> "(" + value + "% Crit)";
            case VITALITY -> "(+" + value + " HP)";
            case WORK_SPEED -> "(+" + value + "% Work)";
            case EXPERTISE -> "(" + value + "% 2x Drop)";
            case MOVEMENT_SPEED -> "(+" + value + "% Speed)";
            case HP_REGEN -> "(+" + String.format("%.1f", value * 0.1) + " HP/5s)";
        };
    }

    private String getShortClassName(String className) {
        return switch (className) {
            case "STONE_MINER" -> "Stein";
            case "IRON_MINER" -> "Eisen";
            case "GOLD_MINER" -> "Gold";
            case "FARMER" -> "Bauer";
            case "MUSHROOM_COLLECTOR" -> "Pilz";
            case "WOOD_COLLECTOR" -> "Holz";
            case "COOK" -> "Koch";
            case "BLACKSMITH" -> "Schmied";
            case "ALCHEMIST" -> "Alchm";
            case "BLASTER" -> "Bastler";
            case "HEALER" -> "Heiler";
            case "BUILDER" -> "Builder";
            default -> className.substring(0, Math.min(6, className.length()));
        };
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
