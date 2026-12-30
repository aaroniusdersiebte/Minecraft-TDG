package com.chaosstream.client.terminal;

import com.chaosstream.client.widget.NPCListEntry;
import com.chaosstream.client.widget.StatTooltipRenderer;
import com.chaosstream.network.EconomyDataPacket;
import net.minecraft.client.gui.DrawContext;

/** VILLAGE-Tab: Core-HP, Revival, Statistik, NPC-Liste. */
public final class VillageTab extends TerminalTab {
    public VillageTab(TerminalData data) {
        super(data);
    }

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        renderVillageTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY, delta);
    }

    @Override
    public void renderTooltip(DrawContext context, int mouseX, int mouseY, int width, int height) {
        if (data.npcListWidget == null) return;
        NPCListEntry hoveredEntry = data.npcListWidget.getHoveredEntry();
        if (hoveredEntry != null && hoveredEntry.getWorkerData() != null) {
            StatTooltipRenderer.render(context, textRenderer,
                hoveredEntry.getWorkerData(), mouseX, mouseY, width, height);
        }
    }

    private void renderVillageTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY, float delta) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;

        // Village Core HP
        drawBox(context, boxX, contentY, boxWidth, 40);
        context.drawText(textRenderer, decrypt("VILLAGE CORE", decryptProgress, 100), boxX + 8, contentY + 6, TEXT_COLOR, false);

        int coreHP = data.resourceFlowData != null ? data.resourceFlowData.coreHealthPercent : 0;
        String hpText = String.format("HP: %d%%", coreHP);
        context.drawText(textRenderer, decrypt(hpText, decryptProgress, 150), boxX + 8, contentY + 20, TEXT_WHITE, false);

        // HP-Bar
        int barX = boxX + 80;
        int barY = contentY + 20;
        int barWidth = boxWidth - 100;
        drawProgressBar(context, barX, barY, barWidth, 10, coreHP, 100, getHPColor(coreHP));

        contentY += 48;

        // Revival-Queue (wenn NPCs warten)
        if (data.resourceFlowData != null && data.resourceFlowData.revivalQueueSize > 0) {
            contentY = renderRevivalBox(context, panelLeft, contentY, decryptProgress);
        }

        // Gesamt-Statistik
        drawBox(context, boxX, contentY, boxWidth, 35);
        context.drawText(textRenderer, decrypt("STATISTIK", decryptProgress, 200), boxX + 8, contentY + 6, TEXT_COLOR, false);

        int totalDamage = calculateTotalDamage();
        int totalNPCs = data.economyData != null ? data.economyData.workers.size() : 0;
        String statsText = String.format("Gesamt-Schaden: %,d  |  NPCs: %d", totalDamage, totalNPCs);
        context.drawText(textRenderer, decrypt(statsText, decryptProgress, 250), boxX + 8, contentY + 20, TEXT_CYAN, false);

        contentY += 43;

        // NPC-Liste Header
        context.drawText(textRenderer, decrypt("NPC LISTE", decryptProgress, 300), boxX + 8, contentY, TEXT_COLOR, false);

        if (data.npcListWidget != null) {
            data.npcListWidget.render(context, mouseX, mouseY, delta);
        }
    }

    private int renderRevivalBox(DrawContext context, int panelLeft, int y, float decryptProgress) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int boxHeight = 55;

        drawBox(context, boxX, y, boxWidth, boxHeight);

        // Titel
        String speedLabel = getRevivalSpeedLabel(data.resourceFlowData.healerCount);
        String title = String.format("REVIVAL [%d] - %s", data.resourceFlowData.revivalQueueSize, speedLabel);
        context.drawText(textRenderer, decrypt(title, decryptProgress, 150), boxX + 6, y + 4, REVIVAL_COLOR, false);

        // Heiler-Info
        String healerInfo = String.format("[%d Heiler]", data.resourceFlowData.healerCount);
        int healerColor = data.resourceFlowData.healerCount > 0 ? POSITIVE_COLOR : NEGATIVE_COLOR;
        int healerWidth = textRenderer.getWidth(healerInfo);
        context.drawText(textRenderer, decrypt(healerInfo, decryptProgress, 175), boxX + boxWidth - healerWidth - 6, y + 4, healerColor, false);

        // Aktuell wiederbelebender NPC
        int dataY = y + 16;
        if (data.resourceFlowData.currentlyRevivingName != null && data.resourceFlowData.healerCount > 0) {
            String revivingText = String.format(">> %s (%s)", data.resourceFlowData.currentlyRevivingName,
                data.resourceFlowData.currentlyRevivingClass != null ? data.resourceFlowData.currentlyRevivingClass : "?");
            context.drawText(textRenderer, decrypt(revivingText, decryptProgress, 200), boxX + 6, dataY, TEXT_CYAN, false);

            // Fortschrittsbalken
            int barY = dataY + 12;
            int barWidth = boxWidth - 80;
            float progress = 1.0f - ((float) data.resourceFlowData.revivalRemainingSeconds / Math.max(1, data.resourceFlowData.revivalTotalSeconds));

            context.fill(boxX + 6, barY, boxX + 6 + barWidth, barY + 8, REVIVAL_PROGRESS_BG);
            int filledWidth = (int) (barWidth * Math.max(0, Math.min(1, progress)));
            if (filledWidth > 0) {
                context.fill(boxX + 6, barY, boxX + 6 + filledWidth, barY + 8, REVIVAL_PROGRESS_FG);
            }

            // Zeit
            int minutes = data.resourceFlowData.revivalRemainingSeconds / 60;
            int seconds = data.resourceFlowData.revivalRemainingSeconds % 60;
            String timeStr = String.format("%d:%02d", minutes, seconds);
            int timeWidth = textRenderer.getWidth(timeStr);
            context.drawText(textRenderer, decrypt(timeStr, decryptProgress, 225), boxX + boxWidth - timeWidth - 6, dataY, WARNING_COLOR, false);
        } else if (data.resourceFlowData.healerCount == 0) {
            context.drawText(textRenderer, decrypt("!! PAUSIERT - Heiler benoetigt !!", decryptProgress, 200), boxX + 6, dataY, NEGATIVE_COLOR, false);
        }

        // Warteschlange
        int queueY = y + 40;
        StringBuilder queueStr = new StringBuilder("Wartend: ");
        if (data.resourceFlowData.revivalQueue != null && !data.resourceFlowData.revivalQueue.isEmpty()) {
            for (int i = 0; i < data.resourceFlowData.revivalQueue.size(); i++) {
                if (i > 0) queueStr.append(", ");
                queueStr.append(data.resourceFlowData.revivalQueue.get(i));
            }
        } else {
            queueStr.append("-");
        }
        context.drawText(textRenderer, decrypt(queueStr.toString(), decryptProgress, 250), boxX + 6, queueY, LABEL_COLOR, false);

        return y + boxHeight + BOX_SPACING;
    }

    private int calculateTotalDamage() {
        if (data.economyData == null || data.economyData.workers == null) return 0;
        int total = 0;
        for (EconomyDataPacket.WorkerData worker : data.economyData.workers) {
            total += worker.damageDealt;
        }
        return total;
    }

    private String getRevivalSpeedLabel(int healerCount) {
        return switch (healerCount) {
            case 0 -> "PAUSIERT";
            case 1 -> "5 Min";
            case 2 -> "3 Min";
            default -> "2 Min";
        };
    }
}
