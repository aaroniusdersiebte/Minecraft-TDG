package com.chaosstream.client;

import com.chaosstream.client.widget.NPCListEntry;
import com.chaosstream.client.widget.NPCListWidget;
import com.chaosstream.client.widget.ResourceTooltipRenderer;
import com.chaosstream.client.widget.StatTooltipRenderer;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.network.ChaosDataPacket;
import com.chaosstream.network.VillageDataPacket;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Haupt-GUI für Chaos Stream Mod
 * Tab-basiertes Command Center mit 4 Tabs:
 * - Chaos Dashboard (Chaos Level, Wave Status)
 * - Economy (Ressourcen, Worker, Produktion)
 * - NPCs (Worker-Liste, Revival-Queue)
 * - Village (Core HP, Towers, Map)
 */
@Environment(EnvType.CLIENT)
public class ChaosCommandScreen extends Screen {

    // Tab-System
    private enum Tab {
        ECONOMY("Economy", 0xFF2E8B57),   // Sea Green (FIRST!)
        CHAOS("Chaos", 0xFF8B0000),      // Dark Red
        NPCS("NPCs", 0xFF4169E1),         // Royal Blue
        VILLAGE("Village", 0xFFFF8C00);   // Dark Orange

        private final String displayName;
        private final int color;

        Tab(String displayName, int color) {
            this.displayName = displayName;
            this.color = color;
        }

        public String getDisplayName() {
            return displayName;
        }

        public int getColor() {
            return color;
        }
    }

    private Tab currentTab = Tab.ECONOMY;

    // Cached Daten vom Server
    private ChaosDataPacket chaosData;
    private EconomyDataPacket economyData;
    private VillageDataPacket villageData;

    // Widgets
    private NPCListWidget npcListWidget;

    // Hover-State für Economy Tab
    private ResourceType hoveredResourceType = null;

    // GUI Layout (Modern/Clean - mehr Whitespace)
    private static final int PADDING = 15;
    private static final int TAB_HEIGHT = 30;
    private static final int HEADER_HEIGHT = 40;

    // Farben (Modern/Clean dunkles Theme)
    private static final int BG_COLOR = 0xE8121212;           // Etwas heller
    private static final int PANEL_COLOR = 0xE0181818;        // Weniger transparent
    private static final int CARD_COLOR = 0xF0222222;         // Für Cards/Entries
    private static final int BORDER_COLOR = 0xFF2A2A2A;       // Subtiler
    private static final int ACCENT_COLOR = 0xFF4A90D9;       // Blau-Akzent
    private static final int TEXT_COLOR = 0xFFFFFFFF;         // Weiß
    private static final int TEXT_SECONDARY = 0xFFAAAAAA;     // Hellgrau
    private static final int HIGHLIGHT_COLOR = 0xFF00CC00;    // Grün für positive Werte
    private static final int WARNING_COLOR = 0xFFFFAA00;      // Orange für Warnungen
    private static final int DANGER_COLOR = 0xFFFF4444;       // Rot für Gefahren

    public ChaosCommandScreen() {
        super(Text.literal("Chaos Command Center"));
    }

    @Override
    protected void init() {
        super.init();

        // Tab-Buttons erstellen
        int tabWidth = 80;
        int tabY = HEADER_HEIGHT + PADDING;
        int tabX = this.width / 2 - (Tab.values().length * tabWidth) / 2;

        for (Tab tab : Tab.values()) {
            int finalTabX = tabX;
            ButtonWidget tabButton = ButtonWidget.builder(
                Text.literal(tab.getDisplayName()),
                button -> {
                    this.currentTab = tab;
                    updateNPCListVisibility();
                }
            )
            .dimensions(finalTabX, tabY, tabWidth - 5, 20)
            .build();

            this.addDrawableChild(tabButton);
            tabX += tabWidth;
        }

        // Close-Button
        this.addDrawableChild(ButtonWidget.builder(
            Text.literal("Schließen").formatted(Formatting.RED),
            button -> this.close()
        )
        .dimensions(this.width / 2 - 50, this.height - 30, 100, 20)
        .build());

        // NPCListWidget erstellen (für NPCs Tab)
        int panelY = HEADER_HEIGHT + TAB_HEIGHT + PADDING * 2;
        int panelHeight = this.height - panelY - 40;
        int listTop = panelY + 35; // Platz für Header
        int listBottom = panelY + panelHeight - PADDING;

        npcListWidget = new NPCListWidget(
            this.client,
            this.width - PADDING * 4,
            listBottom - listTop,
            listTop,
            listBottom,
            NPCListEntry.getEntryHeight()
        );
        npcListWidget.setLeftPos(PADDING * 2);

        // Widget initial befüllen falls Daten vorhanden
        if (economyData != null) {
            npcListWidget.updateEntries(economyData.workers);
        }

        this.addSelectableChild(npcListWidget);
        updateNPCListVisibility();
    }

    /**
     * Zeigt/Versteckt NPCListWidget je nach aktivem Tab
     */
    private void updateNPCListVisibility() {
        // Widget ist nur im NPCs-Tab aktiv
        // Die Sichtbarkeit wird über das Rendering gesteuert
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Hintergrund
        renderBackground(context);

        // Haupt-Panel
        int panelX = PADDING;
        int panelY = HEADER_HEIGHT + TAB_HEIGHT + PADDING * 2;
        int panelWidth = this.width - PADDING * 2;
        int panelHeight = this.height - panelY - 40;

        // Panel Background (Modern/Clean)
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, PANEL_COLOR);

        // Subtile Borders
        context.fill(panelX, panelY, panelX + panelWidth, panelY + 1, BORDER_COLOR);
        context.fill(panelX, panelY + panelHeight - 1, panelX + panelWidth, panelY + panelHeight, BORDER_COLOR);
        context.fill(panelX, panelY, panelX + 1, panelY + panelHeight, BORDER_COLOR);
        context.fill(panelX + panelWidth - 1, panelY, panelX + panelWidth, panelY + panelHeight, BORDER_COLOR);

        // Header mit Akzent-Linie
        String title = "CHAOS COMMAND CENTER";
        int titleX = this.width / 2 - this.textRenderer.getWidth(title) / 2;
        context.drawText(this.textRenderer, title, titleX, 15, 0xFFFFD700, true);

        // Akzent-Linie unter Header
        int accentLineY = HEADER_HEIGHT - 5;
        int accentLineWidth = 100;
        context.fill(this.width / 2 - accentLineWidth / 2, accentLineY,
                     this.width / 2 + accentLineWidth / 2, accentLineY + 2, ACCENT_COLOR);

        // Render Tab-Content
        switch (currentTab) {
            case CHAOS:
                renderChaosTab(context, panelX, panelY, panelWidth, panelHeight);
                break;
            case ECONOMY:
                renderEconomyTab(context, panelX, panelY, panelWidth, panelHeight, mouseX, mouseY);
                break;
            case NPCS:
                renderNPCsTab(context, panelX, panelY, panelWidth, panelHeight, mouseX, mouseY, delta);
                break;
            case VILLAGE:
                renderVillageTab(context, panelX, panelY, panelWidth, panelHeight);
                break;
        }

        super.render(context, mouseX, mouseY, delta);

        // Tooltips NACH allem anderen rendern (damit sie oben liegen)
        if (currentTab == Tab.NPCS && npcListWidget != null) {
            NPCListEntry hoveredEntry = npcListWidget.getHoveredEntry();
            if (hoveredEntry != null && hoveredEntry.getWorkerData() != null) {
                StatTooltipRenderer.render(context, this.textRenderer,
                    hoveredEntry.getWorkerData(), mouseX, mouseY, this.width, this.height);
            }
        }

        // Resource-Tooltip für Economy Tab
        if (currentTab == Tab.ECONOMY && hoveredResourceType != null && economyData != null) {
            ResourceTooltipRenderer.render(context, this.textRenderer,
                hoveredResourceType, economyData.workers, mouseX, mouseY, this.width, this.height);
        }
    }

    /**
     * Chaos Dashboard Tab
     */
    private void renderChaosTab(DrawContext context, int x, int y, int width, int height) {
        int contentX = x + PADDING;
        int contentY = y + PADDING;

        if (chaosData == null) {
            context.drawText(this.textRenderer, "Keine Chaos-Daten verfügbar...", contentX, contentY, TEXT_SECONDARY, false);
            context.drawText(this.textRenderer, "Drücke 'R' zum Neuladen", contentX, contentY + 15, TEXT_SECONDARY, false);
            return;
        }

        // Chaos Level - Große Anzeige
        String chaosText = "CHAOS LEVEL: " + chaosData.chaosLevel;
        int chaosColor = getChaosColor(chaosData.chaosLevel);
        context.drawText(this.textRenderer, chaosText, contentX, contentY, chaosColor, true);
        contentY += 25;

        // Progress Bar für Chaos Level (0-500)
        int barWidth = width - PADDING * 4;
        int barHeight = 20;
        drawProgressBar(context, contentX, contentY, barWidth, barHeight, chaosData.chaosLevel, 500, chaosColor);
        contentY += 35;

        // Stats in 2 Spalten
        int col1X = contentX;
        int col2X = contentX + width / 2;
        int rowY = contentY;

        // Spalte 1: Chaos Stats
        drawLabel(context, "Total Chaos:", col1X, rowY, TEXT_SECONDARY);
        drawValue(context, String.valueOf(chaosData.totalChaos), col1X + 120, rowY, HIGHLIGHT_COLOR);
        rowY += 20;

        drawLabel(context, "Spawn Multiplier:", col1X, rowY, TEXT_SECONDARY);
        drawValue(context, String.format("%.2fx", chaosData.spawnMultiplier), col1X + 120, rowY, WARNING_COLOR);
        rowY += 20;

        drawLabel(context, "Mob Spawn Count:", col1X, rowY, TEXT_SECONDARY);
        drawValue(context, String.valueOf(chaosData.mobSpawnCount), col1X + 120, rowY, TEXT_COLOR);
        rowY += 30;

        // Spalte 2: Wave Status
        rowY = contentY;
        drawLabel(context, "Wave Status:", col2X, rowY, TEXT_SECONDARY);
        drawValue(context, chaosData.isWaveActive ? "AKTIV" : "Inaktiv", col2X + 120, rowY,
            chaosData.isWaveActive ? DANGER_COLOR : HIGHLIGHT_COLOR);
        rowY += 20;

        drawLabel(context, "Phase:", col2X, rowY, TEXT_SECONDARY);
        drawValue(context, chaosData.wavePhase, col2X + 120, rowY, TEXT_COLOR);
        rowY += 20;

        if (chaosData.currentWaveNumber > 0) {
            drawLabel(context, "Wave Nummer:", col2X, rowY, TEXT_SECONDARY);
            drawValue(context, String.valueOf(chaosData.currentWaveNumber) + " / 5", col2X + 120, rowY, WARNING_COLOR);
            rowY += 20;
        }

        if (chaosData.waveCooldownSeconds > 0) {
            drawLabel(context, "Nächste Wave:", col2X, rowY, TEXT_SECONDARY);
            drawValue(context, chaosData.waveCooldownSeconds + "s", col2X + 120, rowY, TEXT_COLOR);
            rowY += 20;
        }

        drawLabel(context, "Monster Alive:", col2X, rowY, TEXT_SECONDARY);
        drawValue(context, String.valueOf(chaosData.monstersAlive), col2X + 120, rowY, DANGER_COLOR);
    }

    /**
     * Economy Dashboard Tab - Grid-basiertes Layout mit Aktivitäts-Indikatoren
     */
    private void renderEconomyTab(DrawContext context, int x, int y, int width, int height, int mouseX, int mouseY) {
        int contentX = x + PADDING;
        int contentY = y + PADDING;

        // Reset hovered resource
        hoveredResourceType = null;

        if (economyData == null) {
            context.drawText(this.textRenderer, "Keine Economy-Daten verfügbar...", contentX, contentY, TEXT_SECONDARY, false);
            context.drawText(this.textRenderer, "Drücke 'R' zum Neuladen", contentX, contentY + 15, TEXT_SECONDARY, false);
            return;
        }

        // Ressourcen-Header mit Worker-Count
        String headerText = "RESSOURCEN";
        context.drawText(this.textRenderer, headerText, contentX, contentY, 0xFFFFD700, true);

        // Total Worker Count rechts
        String workerCountText = economyData.workers.size() + " Worker aktiv";
        int workerCountX = x + width - PADDING - textRenderer.getWidth(workerCountText);
        context.drawText(this.textRenderer, workerCountText, workerCountX, contentY, ACCENT_COLOR, true);

        contentY += 20;

        // Trennlinie
        context.fill(contentX, contentY, x + width - PADDING, contentY + 1, BORDER_COLOR);
        contentY += 15;

        // 3x3 Grid für Ressourcen
        List<ResourceType> resourceList = new ArrayList<>(economyData.resources.keySet());
        int columns = 3;
        int cardSpacing = 8;
        int cardHeight = 75; // Etwas höher für Worker-Count

        int availableWidth = width - PADDING * 4;
        int cardWidth = (availableWidth - (columns - 1) * cardSpacing) / columns;

        for (int i = 0; i < resourceList.size(); i++) {
            ResourceType type = resourceList.get(i);
            int amount = economyData.resources.get(type);

            int col = i % columns;
            int row = i / columns;
            int cardX = contentX + col * (cardWidth + cardSpacing);
            int cardY = contentY + row * (cardHeight + cardSpacing);

            // Hover-Detection
            boolean isHovered = mouseX >= cardX && mouseX <= cardX + cardWidth &&
                                mouseY >= cardY && mouseY <= cardY + cardHeight;
            if (isHovered) {
                hoveredResourceType = type;
            }

            // Worker-Count für diese Ressource
            int workerCount = ResourceTooltipRenderer.getWorkerCountForResource(type, economyData.workers);
            int activityColor = ResourceTooltipRenderer.getActivityColor(workerCount);

            // Card Background
            int bgColor = isHovered ? 0xF02A2A2A : CARD_COLOR;
            context.fill(cardX + 1, cardY + 1, cardX + cardWidth + 1, cardY + cardHeight + 1, 0x40000000);
            context.fill(cardX, cardY, cardX + cardWidth, cardY + cardHeight, bgColor);

            // Aktivitäts-Border (links, 3px breit)
            context.fill(cardX, cardY, cardX + 3, cardY + cardHeight, activityColor);

            // Top-Border mit Ressourcen-Farbe
            context.fill(cardX, cardY, cardX + cardWidth, cardY + 2, 0xFF555555); // Top colored border (Gray)

            // Hover-Highlight
            if (isHovered) {
                context.fill(cardX + cardWidth - 1, cardY, cardX + cardWidth, cardY + cardHeight, ACCENT_COLOR);
            }

            // Icon
            int iconSize = 14;
            int iconX = cardX + 10;
            int iconY = cardY + 8;
            context.fill(iconX, iconY, iconX + iconSize, iconY + iconSize, getResourceColor(type));

            // Ressourcen-Name (neben Icon)
            String name = type.getDisplayName();
            context.drawText(this.textRenderer, name, iconX + iconSize + 6, iconY + 3, TEXT_COLOR, false);

            // Menge (groß, links)
            String amountText = String.valueOf(amount);
            context.drawText(this.textRenderer, amountText, cardX + 10, cardY + 28, TEXT_COLOR, true);

            // Produktionsrate (neben Menge)
            if (economyData.productionRates.containsKey(type)) {
                double rate = economyData.productionRates.get(type);
                String rateText = String.format("+%.1f/Tag", rate);
                int rateColor = rate > 0 ? HIGHLIGHT_COLOR : TEXT_SECONDARY;
                context.drawText(this.textRenderer, rateText, cardX + 10 + textRenderer.getWidth(amountText) + 8,
                    cardY + 28, rateColor, false);
            }

            // Worker-Count (unten links)
            String workerText = workerCount + " Worker";
            int workerTextColor = workerCount > 0 ? activityColor : TEXT_SECONDARY;
            context.drawText(this.textRenderer, workerText, cardX + 10, cardY + cardHeight - 18, workerTextColor, false);

            // Aktivitäts-Indikator (Punkt rechts unten)
            int dotX = cardX + cardWidth - 14;
            int dotY = cardY + cardHeight - 14;
            context.fill(dotX, dotY, dotX + 8, dotY + 8, activityColor);
        }

        // Hover-Hinweis unten
        int gridRows = (resourceList.size() + columns - 1) / columns;
        int hintY = contentY + gridRows * (cardHeight + cardSpacing) + 10;
        context.drawText(this.textRenderer, "Hover für Worker-Details", contentX, hintY, TEXT_SECONDARY, false);
    }

    /**
     * NPCs Tab - Interaktive scrollbare NPC-Liste
     */
    private void renderNPCsTab(DrawContext context, int x, int y, int width, int height, int mouseX, int mouseY, float delta) {
        int contentX = x + PADDING;
        int contentY = y + PADDING;

        // Header
        String header = "NPC MANAGEMENT";
        context.drawText(this.textRenderer, header, contentX, contentY, 0xFFFFD700, true);

        // Follower-Counter (rechts vom Header)
        if (npcListWidget != null) {
            String followerText = "Follower: " + npcListWidget.getFollowerCount() + "/3";
            int followerX = x + width - PADDING - textRenderer.getWidth(followerText);
            int followerColor = npcListWidget.getFollowerCount() >= 3 ? DANGER_COLOR : ACCENT_COLOR;
            context.drawText(this.textRenderer, followerText, followerX, contentY, followerColor, true);
        }

        contentY += 20;

        // Trennlinie
        context.fill(contentX, contentY, x + width - PADDING, contentY + 1, BORDER_COLOR);
        contentY += 10;

        // NPCListWidget rendern
        if (npcListWidget != null) {
            npcListWidget.render(context, mouseX, mouseY, delta);
        }

        // Keine Daten Hinweis
        if (economyData == null || economyData.workers.isEmpty()) {
            int noDataY = y + height / 2;
            String noData = "Keine NPCs gefunden";
            int noDataX = x + width / 2 - textRenderer.getWidth(noData) / 2;
            context.drawText(this.textRenderer, noData, noDataX, noDataY, TEXT_SECONDARY, false);
        }
    }

    /**
     * Village Overview Tab
     */
    private void renderVillageTab(DrawContext context, int x, int y, int width, int height) {
        int contentX = x + PADDING;
        int contentY = y + PADDING;

        if (villageData == null) {
            context.drawText(this.textRenderer, "Keine Village-Daten verfügbar...", contentX, contentY, TEXT_SECONDARY, false);
            context.drawText(this.textRenderer, "Drücke 'R' zum Neuladen", contentX, contentY + 15, TEXT_SECONDARY, false);
            return;
        }

        // Village Core Status
        context.drawText(this.textRenderer, "=== VILLAGE CORE ===", contentX, contentY, 0xFFFFD700, true);
        contentY += 20;

        drawLabel(context, "Position:", contentX, contentY, TEXT_SECONDARY);
        String posText = String.format("X: %d, Y: %d, Z: %d",
            villageData.corePos.getX(), villageData.corePos.getY(), villageData.corePos.getZ());
        drawValue(context, posText, contentX + 80, contentY, TEXT_COLOR);
        contentY += 20;

        drawLabel(context, "Health:", contentX, contentY, TEXT_SECONDARY);
        String hpText = villageData.coreHP + " / " + villageData.coreMaxHP;
        int hpColor = getHealthColor(villageData.coreHP, villageData.coreMaxHP);
        drawValue(context, hpText, contentX + 80, contentY, hpColor);
        contentY += 10;

        // HP Progress Bar
        int barWidth = width - PADDING * 4;
        drawProgressBar(context, contentX, contentY, barWidth, 15, villageData.coreHP, villageData.coreMaxHP, hpColor);
        contentY += 30;

        // Towers
        context.drawText(this.textRenderer, "=== TOWERS (" + villageData.towers.size() + ") ===",
            contentX, contentY, 0xFFFFD700, true);
        contentY += 20;

        if (villageData.towers.isEmpty()) {
            context.drawText(this.textRenderer, "Keine Towers platziert", contentX, contentY, TEXT_SECONDARY, false);
        } else {
            // Spalten-Header
            drawLabel(context, "Position", contentX, contentY, TEXT_SECONDARY);
            drawLabel(context, "Type", contentX + 200, contentY, TEXT_SECONDARY);
            drawLabel(context, "Level", contentX + 300, contentY, TEXT_SECONDARY);
            contentY += 15;

            int maxTowers = Math.min(villageData.towers.size(), 8);
            for (int i = 0; i < maxTowers; i++) {
                VillageDataPacket.TowerData tower = villageData.towers.get(i);

                String towerPos = String.format("%d, %d, %d",
                    tower.position.getX(), tower.position.getY(), tower.position.getZ());
                context.drawText(this.textRenderer, towerPos, contentX, contentY, TEXT_COLOR, false);
                context.drawText(this.textRenderer, tower.type, contentX + 200, contentY, 0xFFFF8C00, false);
                context.drawText(this.textRenderer, "Lvl " + tower.level, contentX + 300, contentY, HIGHLIGHT_COLOR, false);

                contentY += 15;
            }

            if (villageData.towers.size() > maxTowers) {
                context.drawText(this.textRenderer, "... und " + (villageData.towers.size() - maxTowers) + " weitere",
                    contentX, contentY, TEXT_SECONDARY, false);
            }
        }
    }

    // ===== Helper Methods =====

    private void drawLabel(DrawContext context, String text, int x, int y, int color) {
        context.drawText(this.textRenderer, text, x, y, color, false);
    }

    private void drawValue(DrawContext context, String text, int x, int y, int color) {
        context.drawText(this.textRenderer, text, x, y, color, true);
    }

    private void drawProgressBar(DrawContext context, int x, int y, int width, int height, int current, int max, int color) {
        // Background
        context.fill(x, y, x + width, y + height, 0xFF404040);

        // Progress
        float progress = Math.min(1.0f, (float) current / max);
        int progressWidth = (int) (width * progress);
        context.fill(x, y, x + progressWidth, y + height, color);

        // Border
        context.fill(x, y, x + width, y + 1, BORDER_COLOR);
        context.fill(x, y + height - 1, x + width, y + height, BORDER_COLOR);

        // Text
        String text = current + " / " + max;
        int textX = x + width / 2 - this.textRenderer.getWidth(text) / 2;
        context.drawText(this.textRenderer, text, textX, y + (height - 8) / 2, TEXT_COLOR, true);
    }

    private int getChaosColor(int chaosLevel) {
        if (chaosLevel < 50) return HIGHLIGHT_COLOR;      // Grün
        if (chaosLevel < 100) return 0xFFFFFF00;          // Gelb
        if (chaosLevel < 200) return WARNING_COLOR;       // Orange
        return DANGER_COLOR;                              // Rot
    }

    private int getHealthColor(int current, int max) {
        float percent = (float) current / max;
        if (percent > 0.6f) return HIGHLIGHT_COLOR;       // Grün
        if (percent > 0.3f) return WARNING_COLOR;         // Orange
        return DANGER_COLOR;                              // Rot
    }

    private int getResourceColor(ResourceType type) {
        switch (type) {
            case STONE: return 0xFF808080;        // Grau
            case IRON: return 0xFFC0C0C0;         // Silber
            case GOLD: return 0xFFFFD700;         // Gold
            case RAW_FOOD: return 0xFF32CD32;     // Grün
            case MUSHROOM: return 0xFF8B4513;     // Braun (Pilze)
            case WOOD: return 0xFFDEB887;         // Beige (Holz)
            case COOKED_FOOD: return 0xFFFF8C00;  // Orange
            case CEMENT: return 0xFF696969;       // Dunkelgrau
            case AMMO: return 0xFFFFFF00;         // Gelb
            case REPAIR_KIT: return 0xFF00CED1;   // Cyan
            case ARMOR: return 0xFF4169E1;        // Königsblau (Rüstung)
            case DAMAGE_POTION: return 0xFFDA70D6; // Orchidee (Lila)
            default: return TEXT_COLOR;
        }
    }

    @Override
    public boolean shouldPause() {
        return false; // Spiel läuft weiter
    }

    // ===== Daten-Update-Methoden (von ClientNetworkHandler aufgerufen) =====

    public void updateChaosData(ChaosDataPacket data) {
        this.chaosData = data;
    }

    public void updateEconomyData(EconomyDataPacket data) {
        this.economyData = data;

        // NPCListWidget aktualisieren
        if (npcListWidget != null && data != null) {
            npcListWidget.updateEntries(data.workers);
        }
    }

    public void updateVillageData(VillageDataPacket data) {
        this.villageData = data;
    }
}
