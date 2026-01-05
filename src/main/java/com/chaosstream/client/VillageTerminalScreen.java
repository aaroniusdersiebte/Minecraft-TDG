package com.chaosstream.client;

import com.chaosstream.client.widget.NPCListEntry;
import com.chaosstream.client.widget.NPCListWidget;
import com.chaosstream.client.widget.ResourceTooltipRenderer;
import com.chaosstream.client.widget.StatTooltipRenderer;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.network.ResourceFlowDataPacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Village Terminal Screen im Terminal-Stil
 * Ersetzt ResourceFlowOverlay + ChaosCommandScreen
 * Tab-System: RESOURCES + VILLAGE
 */
@Environment(EnvType.CLIENT)
public class VillageTerminalScreen extends Screen {

    // Tab-System
    private enum Tab {
        RESOURCES("RESOURCES"),
        VILLAGE("VILLAGE");

        private final String displayName;

        Tab(String displayName) {
            this.displayName = displayName;
        }
    }

    private Tab currentTab = Tab.RESOURCES;

    // Daten vom Server
    private ResourceFlowDataPacket resourceFlowData = null;
    private EconomyDataPacket economyData = null;

    // Widgets
    private NPCListWidget npcListWidget;

    // Animation
    private long openTime;
    private static final long DECRYPT_DURATION_MS = 800;
    private static final String GLITCH_CHARS = "!@#$%^&*0123456789";

    // Layout
    private static final int PANEL_WIDTH = 460;
    private static final int PANEL_HEIGHT = 400;
    private static final int PADDING = 10;
    private static final int HEADER_HEIGHT = 24;
    private static final int TAB_HEIGHT = 22;
    private static final int BOX_HEIGHT = 38;
    private static final int BOX_SPACING = 4;

    // Terminal-Style Colors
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
    private static final int ARROW_COLOR = 0xFF888888;
    private static final int LABEL_COLOR = 0xFFAAAAAA;
    private static final int TAB_ACTIVE_COLOR = 0xFF3A2A6A;
    private static final int TAB_INACTIVE_COLOR = 0xFF1A1A2A;
    private static final int REVIVAL_COLOR = 0xFF44AAFF;
    private static final int REVIVAL_PROGRESS_BG = 0xFF1A1A2A;
    private static final int REVIVAL_PROGRESS_FG = 0xFF3388FF;
    private static final int HP_BAR_BG = 0xFF1A1A1A;
    private static final int HP_BAR_FG = 0xFFFF4444;

    // Hover-State (beide ResourceTypes für Flow-Box)
    private ResourceType hoveredRawType = null;
    private ResourceType hoveredProductType = null;

    public VillageTerminalScreen() {
        super(Text.literal("Village Terminal"));
    }

    @Override
    protected void init() {
        super.init();
        this.openTime = System.currentTimeMillis();

        // Daten anfordern
        ClientNetworkHandler.requestResourceFlowData();
        ClientNetworkHandler.requestEconomyData();

        // NPCListWidget erstellen (für VILLAGE Tab)
        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int panelLeft = centerX - PANEL_WIDTH / 2;
        int panelTop = centerY - PANEL_HEIGHT / 2;

        // Position: Unter NPC LISTE Header
        int listTop = panelTop + 165;
        int listBottom = panelTop + PANEL_HEIGHT - 14;
        int listWidth = PANEL_WIDTH - PADDING * 4;

        npcListWidget = new NPCListWidget(
            this.client,
            listWidth,
            listBottom - listTop,
            listTop,
            listBottom,
            NPCListEntry.getEntryHeight()
        );
        npcListWidget.setLeftPos(panelLeft + PADDING * 2);

        if (economyData != null) {
            npcListWidget.updateEntries(economyData.workers);
        }

        this.addSelectableChild(npcListWidget);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context);

        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int panelLeft = centerX - PANEL_WIDTH / 2;
        int panelTop = centerY - PANEL_HEIGHT / 2;

        long elapsed = System.currentTimeMillis() - openTime;
        float decryptProgress = Math.min(1.0f, (float) elapsed / DECRYPT_DURATION_MS);

        // Panel-Hintergrund
        context.fill(panelLeft, panelTop, panelLeft + PANEL_WIDTH, panelTop + PANEL_HEIGHT, BG_COLOR);

        // Border
        drawBorder(context, panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT, BORDER_COLOR);

        // Header
        context.fill(panelLeft + 2, panelTop + 2, panelLeft + PANEL_WIDTH - 2, panelTop + HEADER_HEIGHT, HEADER_COLOR);
        String header = decrypt("> VILLAGE_TERMINAL.exe", decryptProgress, 0);
        context.drawText(this.textRenderer, header, panelLeft + 8, panelTop + 9, TEXT_COLOR, false);

        // Blinkender Cursor
        if (elapsed % 1000 < 500) {
            context.drawText(this.textRenderer, "_", panelLeft + 8 + textRenderer.getWidth(header), panelTop + 9, TEXT_COLOR, false);
        }

        // Scanlines
        drawScanlines(context, panelLeft, panelTop, PANEL_WIDTH, PANEL_HEIGHT);

        // Tab-Buttons
        int tabY = panelTop + HEADER_HEIGHT + 4;
        int tabWidth = 100;
        int tabX = panelLeft + PADDING;

        for (Tab tab : Tab.values()) {
            boolean isActive = tab == currentTab;
            int tabColor = isActive ? TAB_ACTIVE_COLOR : TAB_INACTIVE_COLOR;

            context.fill(tabX, tabY, tabX + tabWidth, tabY + TAB_HEIGHT, tabColor);
            drawBorder(context, tabX, tabY, tabWidth, TAB_HEIGHT, BOX_BORDER_COLOR);

            String tabText = decrypt(tab.displayName, decryptProgress, 100);
            int textX = tabX + (tabWidth - textRenderer.getWidth(tabText)) / 2;
            int textColor = isActive ? TEXT_COLOR : TEXT_DIM;
            context.drawText(this.textRenderer, tabText, textX, tabY + 7, textColor, false);

            tabX += tabWidth + 8;
        }

        // Tab-Content
        int contentY = panelTop + HEADER_HEIGHT + TAB_HEIGHT + 8;
        hoveredRawType = null;
        hoveredProductType = null;

        switch (currentTab) {
            case RESOURCES:
                renderResourcesTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY);
                break;
            case VILLAGE:
                renderVillageTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY, delta);
                break;
        }

        // Footer
        context.drawText(this.textRenderer, "[ESC] Schliessen", panelLeft + 8, panelTop + PANEL_HEIGHT - 12, TEXT_DIM, false);

        super.render(context, mouseX, mouseY, delta);

        // Tooltips (nach allem anderen)
        if (currentTab == Tab.RESOURCES && (hoveredRawType != null || hoveredProductType != null) && economyData != null) {
            renderFlowTooltip(context, mouseX, mouseY);
        }

        if (currentTab == Tab.VILLAGE && npcListWidget != null) {
            NPCListEntry hoveredEntry = npcListWidget.getHoveredEntry();
            if (hoveredEntry != null && hoveredEntry.getWorkerData() != null) {
                StatTooltipRenderer.render(context, this.textRenderer,
                    hoveredEntry.getWorkerData(), mouseX, mouseY, this.width, this.height);
            }
        }
    }

    private void renderResourcesTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY) {
        if (resourceFlowData == null) {
            context.drawText(this.textRenderer, decrypt("Lade Daten...", decryptProgress, 200), panelLeft + PADDING, contentY + 20, TEXT_DIM, false);
            return;
        }

        // 6 Resource-Flow-Boxen
        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 100,
            "STEIN", "ZEMENT", "MAUER",
            ResourceType.STONE, ResourceType.CEMENT,
            String.format("Mauer %d%%", resourceFlowData.wallHealthPercent),
            resourceFlowData.wallHealthPercent < 100, mouseX, mouseY);

        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 150,
            "HOLZ", "MUNITION", "TUERME",
            ResourceType.WOOD, ResourceType.AMMO,
            String.format("%d Tuerme", resourceFlowData.towerCount),
            resourceFlowData.towerCount > 0, mouseX, mouseY);

        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 200,
            "EISEN", "RUESTUNG", "NPCs",
            ResourceType.IRON, ResourceType.ARMOR,
            "+20 HP/Nacht",
            true, mouseX, mouseY);

        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 250,
            "NAHRUNG", "ESSEN", "NPCs",
            ResourceType.RAW_FOOD, ResourceType.COOKED_FOOD,
            String.format("%d/Nacht", resourceFlowData.totalNPCs),
            true, mouseX, mouseY);

        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 300,
            "GOLD", "REPAIR_KIT", "MAUER",
            ResourceType.GOLD, ResourceType.REPAIR_KIT,
            "Reparatur",
            resourceFlowData.wallHealthPercent < 100, mouseX, mouseY);

        renderFlowBox(context, panelLeft, contentY, decryptProgress, 350,
            "PILZE", "SCHADENS-TRANK", "+25% DMG",
            ResourceType.MUSHROOM, ResourceType.DAMAGE_POTION,
            "Alle NPCs",
            true, mouseX, mouseY);
    }

    private void renderVillageTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY, float delta) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;

        // Village Core HP
        drawBox(context, boxX, contentY, boxWidth, 40);
        context.drawText(this.textRenderer, decrypt("VILLAGE CORE", decryptProgress, 100), boxX + 8, contentY + 6, TEXT_COLOR, false);

        int coreHP = resourceFlowData != null ? resourceFlowData.coreHealthPercent : 0;
        String hpText = String.format("HP: %d%%", coreHP);
        context.drawText(this.textRenderer, decrypt(hpText, decryptProgress, 150), boxX + 8, contentY + 20, TEXT_WHITE, false);

        // HP-Bar
        int barX = boxX + 80;
        int barY = contentY + 20;
        int barWidth = boxWidth - 100;
        drawProgressBar(context, barX, barY, barWidth, 10, coreHP, 100, getHPColor(coreHP));

        contentY += 48;

        // Revival-Queue (wenn NPCs warten)
        if (resourceFlowData != null && resourceFlowData.revivalQueueSize > 0) {
            contentY = renderRevivalBox(context, panelLeft, contentY, decryptProgress);
        }

        // Gesamt-Statistik
        drawBox(context, boxX, contentY, boxWidth, 35);
        context.drawText(this.textRenderer, decrypt("STATISTIK", decryptProgress, 200), boxX + 8, contentY + 6, TEXT_COLOR, false);

        int totalDamage = calculateTotalDamage();
        int totalNPCs = economyData != null ? economyData.workers.size() : 0;
        String statsText = String.format("Gesamt-Schaden: %,d  |  NPCs: %d", totalDamage, totalNPCs);
        context.drawText(this.textRenderer, decrypt(statsText, decryptProgress, 250), boxX + 8, contentY + 20, TEXT_CYAN, false);

        contentY += 43;

        // NPC-Liste Header
        context.drawText(this.textRenderer, decrypt("NPC LISTE", decryptProgress, 300), boxX + 8, contentY, TEXT_COLOR, false);

        if (npcListWidget != null) {
            npcListWidget.render(context, mouseX, mouseY, delta);
        }
    }

    private int renderFlowBox(DrawContext context, int panelLeft, int y, float decryptProgress, int delayMs,
                               String rawName, String productName, String consumerName,
                               ResourceType rawType, ResourceType productType,
                               String consumerInfo, boolean hasActiveConsumption,
                               int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;

        // Hover-Detection
        boolean isHovered = mouseX >= boxX && mouseX <= boxX + boxWidth &&
                            mouseY >= y && mouseY <= y + BOX_HEIGHT;
        if (isHovered) {
            hoveredRawType = rawType;
            hoveredProductType = productType;
        }

        // Box-Hintergrund
        int bgColor = isHovered ? 0xFF151525 : BOX_BG_COLOR;
        context.fill(boxX, y, boxX + boxWidth, y + BOX_HEIGHT, bgColor);
        drawBoxBorder(context, boxX, y, boxWidth, BOX_HEIGHT);

        // Titel: ROHSTOFF -> PRODUKT -> VERBRAUCHER
        String title = rawName + " -> " + productName + " -> " + consumerName;
        context.drawText(this.textRenderer, decrypt(title, decryptProgress, delayMs), boxX + 6, y + 4, LABEL_COLOR, false);

        // Daten-Zeile
        if (resourceFlowData != null) {
            ResourceFlowDataPacket.ResourceFlowData rawData = resourceFlowData.resources.get(rawType);
            ResourceFlowDataPacket.ResourceFlowData productData = resourceFlowData.resources.get(productType);

            int dataY = y + 16;

            if (rawData != null && productData != null) {
                // Rohstoff
                String rawStock = String.format("%s: %d", rawName.substring(0, Math.min(5, rawName.length())), rawData.currentStock);
                String rawRate = formatRate(rawData.productionRate);
                context.drawText(this.textRenderer, decrypt(rawStock, decryptProgress, delayMs + 50), boxX + 6, dataY, TEXT_CYAN, false);
                context.drawText(this.textRenderer, decrypt(rawRate, decryptProgress, delayMs + 100), boxX + 70, dataY, POSITIVE_COLOR, false);

                // Pfeil
                context.drawText(this.textRenderer, decrypt("->", decryptProgress, delayMs + 150), boxX + 115, dataY, ARROW_COLOR, false);

                // Produkt
                String prodStock = String.format("%s: %d", productName.substring(0, Math.min(5, productName.length())), productData.currentStock);
                String prodRate = formatRate(productData.productionRate);
                context.drawText(this.textRenderer, decrypt(prodStock, decryptProgress, delayMs + 200), boxX + 135, dataY, TEXT_CYAN, false);
                context.drawText(this.textRenderer, decrypt(prodRate, decryptProgress, delayMs + 250), boxX + 205, dataY, POSITIVE_COLOR, false);

                // Verbraucher
                context.drawText(this.textRenderer, decrypt("->", decryptProgress, delayMs + 300), boxX + 250, dataY, ARROW_COLOR, false);
                int consumerColor = hasActiveConsumption ? WARNING_COLOR : TEXT_DIM;
                context.drawText(this.textRenderer, decrypt(consumerInfo, decryptProgress, delayMs + 350), boxX + 270, dataY, consumerColor, false);

                // Netto-Bilanz
                double netRate = productData.productionRate - productData.consumptionRate;
                String netStr = formatNetRate(netRate);
                int netColor = netRate > 0.1 ? POSITIVE_COLOR : (netRate < -0.1 ? NEGATIVE_COLOR : TEXT_DIM);
                int netX = boxX + boxWidth - textRenderer.getWidth(netStr) - 6;
                context.drawText(this.textRenderer, decrypt(netStr, decryptProgress, delayMs + 400), netX, dataY, netColor, false);
            }

            // Verbrauchs-Zeile
            int consumeY = y + 28;
            if (productData != null && productData.consumptionRate > 0.1) {
                String consumeStr = String.format("Verbrauch: %.1f/min", productData.consumptionRate);
                context.drawText(this.textRenderer, decrypt(consumeStr, decryptProgress, delayMs + 450), boxX + 135, consumeY, NEGATIVE_COLOR, false);
            }
        }

        return y + BOX_HEIGHT + BOX_SPACING;
    }

    private int renderRevivalBox(DrawContext context, int panelLeft, int y, float decryptProgress) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int boxHeight = 55;

        drawBox(context, boxX, y, boxWidth, boxHeight);

        // Titel
        String speedLabel = getRevivalSpeedLabel(resourceFlowData.healerCount);
        String title = String.format("REVIVAL [%d] - %s", resourceFlowData.revivalQueueSize, speedLabel);
        context.drawText(this.textRenderer, decrypt(title, decryptProgress, 150), boxX + 6, y + 4, REVIVAL_COLOR, false);

        // Heiler-Info
        String healerInfo = String.format("[%d Heiler]", resourceFlowData.healerCount);
        int healerColor = resourceFlowData.healerCount > 0 ? POSITIVE_COLOR : NEGATIVE_COLOR;
        int healerWidth = textRenderer.getWidth(healerInfo);
        context.drawText(this.textRenderer, decrypt(healerInfo, decryptProgress, 175), boxX + boxWidth - healerWidth - 6, y + 4, healerColor, false);

        // Aktuell wiederbelebender NPC
        int dataY = y + 16;
        if (resourceFlowData.currentlyRevivingName != null && resourceFlowData.healerCount > 0) {
            String revivingText = String.format(">> %s (%s)", resourceFlowData.currentlyRevivingName,
                resourceFlowData.currentlyRevivingClass != null ? resourceFlowData.currentlyRevivingClass : "?");
            context.drawText(this.textRenderer, decrypt(revivingText, decryptProgress, 200), boxX + 6, dataY, TEXT_CYAN, false);

            // Fortschrittsbalken
            int barY = dataY + 12;
            int barWidth = boxWidth - 80;
            float progress = 1.0f - ((float) resourceFlowData.revivalRemainingSeconds / Math.max(1, resourceFlowData.revivalTotalSeconds));

            context.fill(boxX + 6, barY, boxX + 6 + barWidth, barY + 8, REVIVAL_PROGRESS_BG);
            int filledWidth = (int) (barWidth * Math.max(0, Math.min(1, progress)));
            if (filledWidth > 0) {
                context.fill(boxX + 6, barY, boxX + 6 + filledWidth, barY + 8, REVIVAL_PROGRESS_FG);
            }

            // Zeit
            int minutes = resourceFlowData.revivalRemainingSeconds / 60;
            int seconds = resourceFlowData.revivalRemainingSeconds % 60;
            String timeStr = String.format("%d:%02d", minutes, seconds);
            int timeWidth = textRenderer.getWidth(timeStr);
            context.drawText(this.textRenderer, decrypt(timeStr, decryptProgress, 225), boxX + boxWidth - timeWidth - 6, dataY, WARNING_COLOR, false);
        } else if (resourceFlowData.healerCount == 0) {
            context.drawText(this.textRenderer, decrypt("!! PAUSIERT - Heiler benoetigt !!", decryptProgress, 200), boxX + 6, dataY, NEGATIVE_COLOR, false);
        }

        // Warteschlange
        int queueY = y + 40;
        StringBuilder queueStr = new StringBuilder("Wartend: ");
        if (resourceFlowData.revivalQueue != null && !resourceFlowData.revivalQueue.isEmpty()) {
            for (int i = 0; i < resourceFlowData.revivalQueue.size(); i++) {
                if (i > 0) queueStr.append(", ");
                queueStr.append(resourceFlowData.revivalQueue.get(i));
            }
        } else {
            queueStr.append("-");
        }
        context.drawText(this.textRenderer, decrypt(queueStr.toString(), decryptProgress, 250), boxX + 6, queueY, LABEL_COLOR, false);

        return y + boxHeight + BOX_SPACING;
    }

    private int calculateTotalDamage() {
        if (economyData == null || economyData.workers == null) return 0;
        int total = 0;
        for (EconomyDataPacket.WorkerData worker : economyData.workers) {
            total += worker.damageDealt;
        }
        return total;
    }

    private String formatRate(double rate) {
        if (rate > 0.1) {
            return String.format("+%.1f/m", rate);
        }
        return "-";
    }

    private String formatNetRate(double rate) {
        if (rate > 0.1) {
            return String.format("N:+%.1f", rate);
        } else if (rate < -0.1) {
            return String.format("N:%.1f", rate);
        }
        return "N:0";
    }

    private String getRevivalSpeedLabel(int healerCount) {
        return switch (healerCount) {
            case 0 -> "PAUSIERT";
            case 1 -> "5 Min";
            case 2 -> "3 Min";
            default -> "2 Min";
        };
    }

    private int getHPColor(int percent) {
        if (percent > 60) return POSITIVE_COLOR;
        if (percent > 30) return WARNING_COLOR;
        return NEGATIVE_COLOR;
    }

    private void drawBox(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + height, BOX_BG_COLOR);
        drawBoxBorder(context, x, y, width, height);
    }

    private void drawBoxBorder(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + 1, BOX_BORDER_COLOR);
        context.fill(x, y + height - 1, x + width, y + height, BOX_BORDER_COLOR);
        context.fill(x, y, x + 1, y + height, BOX_BORDER_COLOR);
        context.fill(x + width - 1, y, x + width, y + height, BOX_BORDER_COLOR);
    }

    private void drawBorder(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 2, color);
        context.fill(x, y + height - 2, x + width, y + height, color);
        context.fill(x, y, x + 2, y + height, color);
        context.fill(x + width - 2, y, x + width, y + height, color);
    }

    private void drawScanlines(DrawContext context, int x, int y, int width, int height) {
        for (int line = 0; line < height; line += 3) {
            context.fill(x, y + line, x + width, y + line + 1, SCANLINE_COLOR);
        }
    }

    private void drawProgressBar(DrawContext context, int x, int y, int width, int height, int current, int max, int color) {
        context.fill(x, y, x + width, y + height, HP_BAR_BG);
        int fillWidth = max > 0 ? (width * current) / max : 0;
        context.fill(x, y, x + fillWidth, y + height, color);
    }

    private String decrypt(String text, float progress, int delayMs) {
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

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Tab-Klick
        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int panelLeft = centerX - PANEL_WIDTH / 2;
        int panelTop = centerY - PANEL_HEIGHT / 2;

        int tabY = panelTop + HEADER_HEIGHT + 4;
        int tabWidth = 100;
        int tabX = panelLeft + PADDING;

        for (Tab tab : Tab.values()) {
            if (mouseX >= tabX && mouseX <= tabX + tabWidth &&
                mouseY >= tabY && mouseY <= tabY + TAB_HEIGHT) {
                currentTab = tab;
                return true;
            }
            tabX += tabWidth + 8;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // Daten-Update-Methoden
    public void updateResourceFlowData(ResourceFlowDataPacket data) {
        this.resourceFlowData = data;
    }

    public void updateEconomyData(EconomyDataPacket data) {
        this.economyData = data;
        if (npcListWidget != null && data != null) {
            npcListWidget.updateEntries(data.workers);
        }
    }

    /**
     * Rendert Tooltip für Flow-Box mit beiden ResourceTypes (Rohstoff + Produkt)
     */
    private void renderFlowTooltip(DrawContext context, int mouseX, int mouseY) {
        java.util.List<String> rawWorkers = hoveredRawType != null ?
            ResourceTooltipRenderer.getWorkersForResource(hoveredRawType, economyData.workers) :
            java.util.Collections.emptyList();
        java.util.List<String> productWorkers = hoveredProductType != null ?
            ResourceTooltipRenderer.getWorkersForResource(hoveredProductType, economyData.workers) :
            java.util.Collections.emptyList();

        // Tooltip-Größe berechnen
        int maxWidth = 0;
        String rawHeader = hoveredRawType != null ? hoveredRawType.getDisplayName() + " Sammler:" : null;
        String productHeader = hoveredProductType != null ? hoveredProductType.getDisplayName() + " Produzent:" : null;

        if (rawHeader != null) maxWidth = Math.max(maxWidth, textRenderer.getWidth(rawHeader));
        if (productHeader != null) maxWidth = Math.max(maxWidth, textRenderer.getWidth(productHeader));

        for (String name : rawWorkers) maxWidth = Math.max(maxWidth, textRenderer.getWidth("  • " + name));
        for (String name : productWorkers) maxWidth = Math.max(maxWidth, textRenderer.getWidth("  • " + name));

        int tooltipWidth = maxWidth + 16;
        tooltipWidth = Math.max(tooltipWidth, 120);

        int lineCount = 0;
        if (rawHeader != null) lineCount += 1 + Math.max(rawWorkers.size(), 1);
        if (productHeader != null) lineCount += 1 + Math.max(productWorkers.size(), 1);
        if (rawHeader != null && productHeader != null) lineCount += 1; // Separator

        int tooltipHeight = 12 + lineCount * 11;

        // Position
        int tooltipX = mouseX + 12;
        int tooltipY = mouseY - 8;
        if (tooltipX + tooltipWidth > this.width - 10) tooltipX = mouseX - tooltipWidth - 12;
        if (tooltipY + tooltipHeight > this.height - 10) tooltipY = this.height - tooltipHeight - 10;
        if (tooltipY < 10) tooltipY = 10;

        // Hintergrund
        context.fill(tooltipX, tooltipY, tooltipX + tooltipWidth, tooltipY + tooltipHeight, 0xF0101020);
        context.fill(tooltipX, tooltipY, tooltipX + tooltipWidth, tooltipY + 1, BOX_BORDER_COLOR);
        context.fill(tooltipX, tooltipY + tooltipHeight - 1, tooltipX + tooltipWidth, tooltipY + tooltipHeight, BOX_BORDER_COLOR);
        context.fill(tooltipX, tooltipY, tooltipX + 1, tooltipY + tooltipHeight, BOX_BORDER_COLOR);
        context.fill(tooltipX + tooltipWidth - 1, tooltipY, tooltipX + tooltipWidth, tooltipY + tooltipHeight, BOX_BORDER_COLOR);

        int contentX = tooltipX + 6;
        int contentY = tooltipY + 6;

        // Rohstoff-Worker
        if (rawHeader != null) {
            context.drawText(textRenderer, rawHeader, contentX, contentY, TEXT_CYAN, false);
            contentY += 11;
            if (rawWorkers.isEmpty()) {
                context.drawText(textRenderer, "  Keine", contentX, contentY, TEXT_DIM, false);
                contentY += 11;
            } else {
                for (String name : rawWorkers) {
                    context.drawText(textRenderer, "  • " + name, contentX, contentY, POSITIVE_COLOR, false);
                    contentY += 11;
                }
            }
        }

        // Separator
        if (rawHeader != null && productHeader != null) {
            context.fill(contentX, contentY + 2, tooltipX + tooltipWidth - 6, contentY + 3, 0xFF333344);
            contentY += 8;
        }

        // Produkt-Worker
        if (productHeader != null) {
            context.drawText(textRenderer, productHeader, contentX, contentY, WARNING_COLOR, false);
            contentY += 11;
            if (productWorkers.isEmpty()) {
                context.drawText(textRenderer, "  Keine", contentX, contentY, TEXT_DIM, false);
            } else {
                for (String name : productWorkers) {
                    context.drawText(textRenderer, "  • " + name, contentX, contentY, POSITIVE_COLOR, false);
                    contentY += 11;
                }
            }
        }
    }
}
