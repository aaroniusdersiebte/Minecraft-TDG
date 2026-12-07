package com.chaosstream.client;

import com.chaosstream.TowerLevelConfig;
import com.chaosstream.client.widget.CommandListEntry;
import com.chaosstream.client.widget.CommandListWidget;
import com.chaosstream.client.widget.NPCListEntry;
import com.chaosstream.client.widget.NPCListWidget;
import com.chaosstream.client.widget.ResourceTooltipRenderer;
import com.chaosstream.client.widget.StatTooltipRenderer;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.ChaosCommandStatePacket;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.network.ExpeditionDataPacket;
import com.chaosstream.network.MapDataPacket;
import com.chaosstream.network.ResourceFlowDataPacket;
import com.chaosstream.network.VillageDataPacket;
import com.chaosstream.npc.expedition.ExpeditionQuest;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Village Terminal Screen im Terminal-Stil
 * Ersetzt ResourceFlowOverlay + ChaosCommandScreen
 * Tab-System: RESOURCES + VILLAGE + TUERME + COMMANDS + MAP + EXPEDITION + KONSOLE
 */
@Environment(EnvType.CLIENT)
public class VillageTerminalScreen extends Screen {

    // Tab-System
    private enum Tab {
        RESOURCES("RESOURCES"),
        VILLAGE("VILLAGE"),
        TOWERS("TUERME"),
        COMMANDS("COMMANDS"),
        MAP("MAP"),
        EXPEDITION("EXPEDITION"),
        CONSOLE("KONSOLE");

        private final String displayName;

        Tab(String displayName) {
            this.displayName = displayName;
        }
    }

    private Tab currentTab = Tab.RESOURCES;

    // Daten vom Server
    private ResourceFlowDataPacket resourceFlowData = null;
    private EconomyDataPacket economyData = null;
    private MapDataPacket mapData = null;

    // MAP-Tab State
    private UUID selectedPatrolWorker = null;
    private long lastMapRequestTime = 0;
    private static final long MAP_REFRESH_INTERVAL_MS = 500;
    // Geometrie des zuletzt gerenderten Map-Frames (für Klick-Umrechnung Screen -> Welt)
    private int mapBoxX, mapBoxY, mapBoxWidth, mapBoxHeight;
    private double mapScale = 1.0;
    private int mapCenterScreenX, mapCenterScreenY;
    private int mapCoreX, mapCoreZ;

    // EXPEDITION-Tab State
    private ExpeditionDataPacket expeditionData = null;
    private long lastExpeditionRequestTime = 0;
    private static final long EXPEDITION_REFRESH_INTERVAL_MS = 2000;
    private final Set<UUID> selectedExpeditionVolunteers = new LinkedHashSet<>();
    private ExpeditionQuest selectedExpeditionQuest = null;
    private final List<VolunteerRowRect> volunteerRowRects = new ArrayList<>();
    private final List<QuestCardRect> questCardRects = new ArrayList<>();
    private SendButtonRect sendExpeditionButtonRect = null;

    private record VolunteerRowRect(int x, int y, int w, int h, UUID workerUuid) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record QuestCardRect(int x, int y, int w, int h, ExpeditionQuest quest) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    // TUERME-Tab State (MG5 Turm-Upgrades)
    private VillageDataPacket villageData = null;
    private long lastVillageRequestTime = 0;
    private static final long VILLAGE_REFRESH_INTERVAL_MS = 2000;
    private static final long TOWER_UPGRADE_CLICK_COOLDOWN_MS = 500;
    private static final int TOWER_ROW_HEIGHT = 34;
    private long lastTowerUpgradeClickTime = 0;
    private int towerScrollOffset = 0;
    private String towerHoverTooltip = null;
    private final List<TowerUpgradeButtonRect> towerUpgradeButtons = new ArrayList<>();

    /** Klickbarer Upgrade-Button pro Turm-Zeile */
    private record TowerUpgradeButtonRect(int x, int y, int w, int h, UUID towerId, boolean enabled, int nextLevel) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    // KONSOLE-Tab State (MS8 Streamer-Konsole)
    private ChaosCommandStatePacket commandState = null;
    private long lastConsoleRequestTime = 0;
    private static final long CONSOLE_REFRESH_INTERVAL_MS = 1000;
    private static final long CONFIRM_WINDOW_MS = 2500;
    private final List<ConsoleButton> consoleButtons = new ArrayList<>();
    private String pendingConfirmArgs = null;
    private long pendingConfirmTime = 0;
    private String consoleLastAction = null;
    private long consoleLastActionTime = 0;

    /** Klickbarer Konsolen-Button; needsConfirm = Zweitklick innerhalb CONFIRM_WINDOW_MS nötig */
    private record ConsoleButton(int x, int y, int w, int h, String label, String args, boolean needsConfirm) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record SendButtonRect(int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    // Widgets
    private NPCListWidget npcListWidget;
    private CommandListWidget commandListWidget;
    private TextFieldWidget viewerNameField;
    private ButtonWidget assignFollowerButton;
    private ButtonWidget unassignFollowerButton;
    private ButtonWidget followerInventoryButton;
    private int commandsFooterY;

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
    private static final int TAB_GAP = 4;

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
        ClientNetworkHandler.requestCommandState();
        ClientNetworkHandler.requestMapData();
        lastMapRequestTime = System.currentTimeMillis();
        ClientNetworkHandler.requestExpeditionData();
        lastExpeditionRequestTime = System.currentTimeMillis();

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

        // CommandListWidget + Follower-Footer erstellen (für COMMANDS Tab)
        int cmdContentY = panelTop + HEADER_HEIGHT + TAB_HEIGHT + 8;
        int cmdListTop = cmdContentY + 14;
        int cmdFooterHeight = 54;
        commandsFooterY = panelTop + PANEL_HEIGHT - 14 - cmdFooterHeight;
        int cmdListBottom = commandsFooterY - 6;

        commandListWidget = new CommandListWidget(
            this.client,
            listWidth,
            cmdListBottom - cmdListTop,
            cmdListTop,
            cmdListBottom,
            CommandListEntry.getEntryHeight()
        );
        commandListWidget.setLeftPos(panelLeft + PADDING * 2);
        this.addSelectableChild(commandListWidget);

        int fieldX = panelLeft + PADDING * 2;
        int fieldY = commandsFooterY + 12;
        viewerNameField = new TextFieldWidget(this.textRenderer, fieldX, fieldY, 150, 16, Text.literal("Viewer Name"));
        viewerNameField.setMaxLength(32);
        viewerNameField.setSuggestion("Viewer-Name eingeben...");
        this.addDrawableChild(viewerNameField);

        int btnY = fieldY + 16 + 6;
        int btnWidth = 90;
        int btnHeight = 18;
        int btnGap = 6;
        assignFollowerButton = ButtonWidget.builder(Text.literal("Assign"), b -> onFollowerAction("assign_follower"))
            .dimensions(fieldX, btnY, btnWidth, btnHeight).build();
        unassignFollowerButton = ButtonWidget.builder(Text.literal("Unassign"), b -> onFollowerAction("unassign_follower"))
            .dimensions(fieldX + btnWidth + btnGap, btnY, btnWidth, btnHeight).build();
        followerInventoryButton = ButtonWidget.builder(Text.literal("Inventory"), b -> onFollowerAction("follower_inventory"))
            .dimensions(fieldX + 2 * (btnWidth + btnGap), btnY, btnWidth, btnHeight).build();
        this.addDrawableChild(assignFollowerButton);
        this.addDrawableChild(unassignFollowerButton);
        this.addDrawableChild(followerInventoryButton);

        updateFooterVisibility();
    }

    private void onFollowerAction(String commandPrefix) {
        if (viewerNameField == null) return;
        String name = viewerNameField.getText().trim();
        if (name.isEmpty()) return;
        String arg = name.contains(" ") ? "\"" + name.replace("\"", "") + "\"" : name;
        ClientNetworkHandler.sendExecuteCommand(commandPrefix + " " + arg);
    }

    private void updateFooterVisibility() {
        boolean commandsActive = currentTab == Tab.COMMANDS;
        if (viewerNameField != null) viewerNameField.setVisible(commandsActive);
        if (assignFollowerButton != null) {
            assignFollowerButton.visible = commandsActive;
            assignFollowerButton.active = commandsActive;
        }
        if (unassignFollowerButton != null) {
            unassignFollowerButton.visible = commandsActive;
            unassignFollowerButton.active = commandsActive;
        }
        if (followerInventoryButton != null) {
            followerInventoryButton.visible = commandsActive;
            followerInventoryButton.active = commandsActive;
        }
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
        int tabWidth = getTabWidth();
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

            tabX += tabWidth + TAB_GAP;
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
            case TOWERS:
                renderTowersTab(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY);
                break;
            case COMMANDS:
                renderCommandsTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY, delta);
                break;
            case MAP:
                renderMapTab(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY);
                break;
            case EXPEDITION:
                renderExpeditionTab(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY);
                break;
            case CONSOLE:
                renderConsoleTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY);
                break;
        }

        if (currentTab == Tab.CONSOLE) {
            long now = System.currentTimeMillis();
            if (now - lastConsoleRequestTime >= CONSOLE_REFRESH_INTERVAL_MS) {
                ClientNetworkHandler.requestCommandState();
                lastConsoleRequestTime = now;
            }
        }

        if (currentTab == Tab.MAP) {
            long now = System.currentTimeMillis();
            if (now - lastMapRequestTime >= MAP_REFRESH_INTERVAL_MS) {
                ClientNetworkHandler.requestMapData();
                lastMapRequestTime = now;
            }
        }

        if (currentTab == Tab.TOWERS) {
            long now = System.currentTimeMillis();
            if (now - lastVillageRequestTime >= VILLAGE_REFRESH_INTERVAL_MS) {
                ClientNetworkHandler.requestVillageData();
                lastVillageRequestTime = now;
            }
        }

        if (currentTab == Tab.EXPEDITION) {
            long now = System.currentTimeMillis();
            if (now - lastExpeditionRequestTime >= EXPEDITION_REFRESH_INTERVAL_MS) {
                ClientNetworkHandler.requestExpeditionData();
                lastExpeditionRequestTime = now;
            }
        }

        // Footer
        context.drawText(this.textRenderer, "[ESC] Schliessen", panelLeft + 8, panelTop + PANEL_HEIGHT - 12, TEXT_DIM, false);

        super.render(context, mouseX, mouseY, delta);

        // Tooltips (nach allem anderen)
        if (currentTab == Tab.RESOURCES && (hoveredRawType != null || hoveredProductType != null) && economyData != null) {
            renderFlowTooltip(context, mouseX, mouseY);
        }

        if (currentTab == Tab.TOWERS && towerHoverTooltip != null) {
            context.drawTooltip(this.textRenderer, Text.literal(towerHoverTooltip), mouseX, mouseY);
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

    private void renderCommandsTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY, float delta) {
        int boxX = panelLeft + PADDING;

        context.drawText(this.textRenderer, decrypt("CHAOS COMMANDS", decryptProgress, 100), boxX, contentY, TEXT_COLOR, false);

        if (commandListWidget != null) {
            commandListWidget.render(context, mouseX, mouseY, delta);
        }

        context.drawText(this.textRenderer, decrypt("FOLLOWER (Viewer-Name):", decryptProgress, 150), boxX, commandsFooterY, LABEL_COLOR, false);
    }

    private void renderMapTab(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int boxY = contentY;
        int helpHeight = 12;
        int boxHeight = (panelTop + PANEL_HEIGHT - 14) - boxY - helpHeight - 4;

        // Geometrie für Klick-Umrechnung merken
        mapBoxX = boxX;
        mapBoxY = boxY;
        mapBoxWidth = boxWidth;
        mapBoxHeight = boxHeight;
        mapCenterScreenX = boxX + boxWidth / 2;
        mapCenterScreenY = boxY + boxHeight / 2;

        drawBox(context, boxX, boxY, boxWidth, boxHeight);

        if (mapData == null || !mapData.hasCore) {
            context.drawText(this.textRenderer, decrypt("Kein Village Core gesetzt", decryptProgress, 100),
                boxX + 8, boxY + 8, TEXT_DIM, false);
            return;
        }

        mapCoreX = mapData.corePos.getX();
        mapCoreZ = mapData.corePos.getZ();

        // Auto-Zoom: alle Entities sollen ins Quadrat passen (min. 16 Blöcke Radius, max. Skalierung 4px/Block)
        double maxDist = 16.0;
        for (MapDataPacket.PlayerEntry p : mapData.players) {
            maxDist = Math.max(maxDist, Math.max(Math.abs(p.pos.getX() - mapCoreX), Math.abs(p.pos.getZ() - mapCoreZ)));
        }
        for (MapDataPacket.NpcEntry n : mapData.npcs) {
            maxDist = Math.max(maxDist, Math.max(Math.abs(n.pos.getX() - mapCoreX), Math.abs(n.pos.getZ() - mapCoreZ)));
        }
        int margin = 10;
        double halfSize = Math.min(boxWidth, boxHeight) / 2.0 - margin;
        mapScale = Math.min(4.0, halfSize / maxDist);

        // Core-Marker (Mittelpunkt)
        context.fill(mapCenterScreenX - 3, mapCenterScreenY - 3, mapCenterScreenX + 4, mapCenterScreenY + 4, 0xFFFFD700);
        drawBorder(context, mapCenterScreenX - 4, mapCenterScreenY - 4, 9, 9, 0xFFAA8800);

        // Spieler
        for (MapDataPacket.PlayerEntry p : mapData.players) {
            int sx = worldToScreenX(p.pos.getX());
            int sy = worldToScreenZ(p.pos.getZ());
            boolean self = client != null && client.player != null && p.uuid.equals(client.player.getUuid());
            int color = self ? TEXT_CYAN : TEXT_WHITE;
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, color);
            if (isHovering(mouseX, mouseY, sx, sy, 4)) {
                context.drawText(this.textRenderer, p.name, sx + 6, sy - 4, TEXT_WHITE, true);
            }
        }

        // NPCs
        for (MapDataPacket.NpcEntry n : mapData.npcs) {
            int sx = worldToScreenX(n.pos.getX());
            int sy = worldToScreenZ(n.pos.getZ());
            boolean selected = n.workerUUID.equals(selectedPatrolWorker);
            int color = selected ? WARNING_COLOR : POSITIVE_COLOR;
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, color);
            if (selected) {
                drawBorder(context, sx - 3, sy - 3, 7, 7, WARNING_COLOR);
            }
            if (isHovering(mouseX, mouseY, sx, sy, 4)) {
                String label = n.viewerName + " (" + n.jobClass + ")";
                context.drawText(this.textRenderer, label, sx + 6, sy - 4, TEXT_WHITE, true);
            }
        }

        // Hilfetext
        String help = selectedPatrolWorker != null
            ? "Ziel anklicken zum Patrouillieren (nochmal NPC klicken = abwaehlen)"
            : "NPC anklicken um Patrol-Ziel zu setzen";
        context.drawText(this.textRenderer, decrypt(help, decryptProgress, 200),
            boxX + 4, boxY + boxHeight + 2, TEXT_DIM, false);
    }

    private int worldToScreenX(int worldX) {
        return mapCenterScreenX + (int) Math.round((worldX - mapCoreX) * mapScale);
    }

    private int worldToScreenZ(int worldZ) {
        return mapCenterScreenY + (int) Math.round((worldZ - mapCoreZ) * mapScale);
    }

    private boolean isHovering(int mouseX, int mouseY, int sx, int sy, int radius) {
        return Math.abs(mouseX - sx) <= radius && Math.abs(mouseY - sy) <= radius;
    }

    /**
     * Klick-Handling für den MAP-Tab. Gibt true zurück wenn der Klick verarbeitet wurde.
     */
    private boolean handleMapClick(double mouseX, double mouseY) {
        if (mapData == null || !mapData.hasCore) {
            return false;
        }
        if (mouseX < mapBoxX || mouseX > mapBoxX + mapBoxWidth || mouseY < mapBoxY || mouseY > mapBoxY + mapBoxHeight) {
            return false;
        }

        // Erst prüfen ob ein NPC-Punkt getroffen wurde
        for (MapDataPacket.NpcEntry n : mapData.npcs) {
            int sx = worldToScreenX(n.pos.getX());
            int sy = worldToScreenZ(n.pos.getZ());
            if (isHovering((int) mouseX, (int) mouseY, sx, sy, 4)) {
                selectedPatrolWorker = n.workerUUID.equals(selectedPatrolWorker) ? null : n.workerUUID;
                return true;
            }
        }

        // Kein NPC getroffen -> falls einer ausgewählt ist, Ziel setzen
        if (selectedPatrolWorker != null) {
            int worldX = mapCoreX + (int) Math.round((mouseX - mapCenterScreenX) / mapScale);
            int worldZ = mapCoreZ + (int) Math.round((mouseY - mapCenterScreenY) / mapScale);
            BlockPos target = new BlockPos(worldX, mapData.corePos.getY(), worldZ);
            ClientNetworkHandler.sendPatrolCommand(selectedPatrolWorker, target);
            selectedPatrolWorker = null;
        }

        return true;
    }

    private void renderExpeditionTab(DrawContext context, int panelLeft, int panelTop, int contentY,
                                      float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int y = contentY;

        volunteerRowRects.clear();
        questCardRects.clear();
        sendExpeditionButtonRect = null;

        if (expeditionData == null) {
            context.drawText(this.textRenderer, decrypt("Lade Daten...", decryptProgress, 100), boxX, y, TEXT_DIM, false);
            return;
        }

        // Freiwillige
        String volHeader = String.format("FREIWILLIGE (%d ausgewaehlt: %d/3)",
            expeditionData.volunteers.size(), selectedExpeditionVolunteers.size());
        context.drawText(this.textRenderer, decrypt(volHeader, decryptProgress, 100), boxX, y, TEXT_COLOR, false);
        y += 12;

        int rowHeight = 10;
        if (expeditionData.volunteers.isEmpty()) {
            context.drawText(this.textRenderer, decrypt("Keine Freiwilligen (!expedition im Chat)", decryptProgress, 150), boxX + 4, y, TEXT_DIM, false);
            y += rowHeight;
        } else {
            int shown = Math.min(expeditionData.volunteers.size(), 6);
            for (int i = 0; i < shown; i++) {
                ExpeditionDataPacket.VolunteerEntry v = expeditionData.volunteers.get(i);
                boolean selected = selectedExpeditionVolunteers.contains(v.workerUuid);
                boolean hovered = mouseX >= boxX && mouseX <= boxX + boxWidth && mouseY >= y && mouseY <= y + rowHeight;

                if (selected) {
                    context.fill(boxX, y, boxX + boxWidth, y + rowHeight, 0xFF2A3A5A);
                } else if (hovered) {
                    context.fill(boxX, y, boxX + boxWidth, y + rowHeight, 0xFF151525);
                }

                String box = selected ? "[x] " : "[ ] ";
                String line = box + v.viewerName + " (" + v.jobClass + ", Lv" + v.level + ") STR" + v.strStat + " DEF" + v.defStat + " HP" + v.hpStat;
                int color = selected ? TEXT_COLOR : TEXT_WHITE;
                context.drawText(this.textRenderer, line, boxX + 4, y + 1, color, false);

                volunteerRowRects.add(new VolunteerRowRect(boxX, y, boxWidth, rowHeight, v.workerUuid));
                y += rowHeight;
            }
            if (expeditionData.volunteers.size() > shown) {
                context.drawText(this.textRenderer, "... +" + (expeditionData.volunteers.size() - shown) + " mehr", boxX + 4, y, TEXT_DIM, false);
                y += rowHeight;
            }
        }

        y += 6;

        // Quest-Karten
        context.drawText(this.textRenderer, decrypt("QUEST", decryptProgress, 200), boxX, y, TEXT_COLOR, false);
        y += 12;

        ExpeditionQuest[] quests = ExpeditionQuest.values();
        int cardGap = 4;
        int cardWidth = (boxWidth - cardGap) / 2;
        int cardHeight = 30;
        for (int i = 0; i < quests.length; i++) {
            ExpeditionQuest quest = quests[i];
            int col = i % 2;
            int row = i / 2;
            int cardX = boxX + col * (cardWidth + cardGap);
            int cardY = y + row * (cardHeight + cardGap);
            boolean selected = quest == selectedExpeditionQuest;
            boolean hovered = mouseX >= cardX && mouseX <= cardX + cardWidth && mouseY >= cardY && mouseY <= cardY + cardHeight;

            context.fill(cardX, cardY, cardX + cardWidth, cardY + cardHeight, selected ? TAB_ACTIVE_COLOR : (hovered ? 0xFF151525 : BOX_BG_COLOR));
            drawBoxBorder(context, cardX, cardY, cardWidth, cardHeight);

            String title = quest.getDisplayName() + " (" + (quest.getDurationSeconds() / 60) + "m)";
            context.drawText(this.textRenderer, title, cardX + 4, cardY + 3, selected ? TEXT_COLOR : TEXT_WHITE, false);

            String chances = String.format("Erfolg %d%% / Tod %d%%",
                Math.round(quest.getBaseSuccessChance() * 100), Math.round(quest.getBaseDeathChance() * 100));
            context.drawText(this.textRenderer, chances, cardX + 4, cardY + 14, LABEL_COLOR, false);

            questCardRects.add(new QuestCardRect(cardX, cardY, cardWidth, cardHeight, quest));
        }
        int cardRows = (quests.length + 1) / 2;
        y += cardRows * (cardHeight + cardGap);

        y += 4;

        // Losschicken-Button
        boolean canSend = !selectedExpeditionVolunteers.isEmpty() && selectedExpeditionQuest != null;
        int btnWidth = 160;
        int btnHeight = 16;
        int btnBg = canSend ? TAB_ACTIVE_COLOR : TAB_INACTIVE_COLOR;
        context.fill(boxX, y, boxX + btnWidth, y + btnHeight, btnBg);
        drawBorder(context, boxX, y, btnWidth, btnHeight, BOX_BORDER_COLOR);
        String sendLabel = "> LOSSCHICKEN <";
        int sendTextX = boxX + (btnWidth - textRenderer.getWidth(sendLabel)) / 2;
        context.drawText(this.textRenderer, sendLabel, sendTextX, y + 4, canSend ? TEXT_COLOR : TEXT_DIM, false);
        if (canSend) {
            sendExpeditionButtonRect = new SendButtonRect(boxX, y, btnWidth, btnHeight);
        }
        y += btnHeight + 8;

        // Aktive Expeditionen
        context.drawText(this.textRenderer, decrypt("AKTIVE EXPEDITIONEN", decryptProgress, 300), boxX, y, TEXT_COLOR, false);
        y += 12;

        if (expeditionData.active.isEmpty()) {
            context.drawText(this.textRenderer, "Keine aktiven Expeditionen", boxX + 4, y, TEXT_DIM, false);
        } else {
            for (ExpeditionDataPacket.ActiveEntry entry : expeditionData.active) {
                String questDisplay = questDisplayName(entry.questName);
                String members = String.join(", ", entry.memberNames);
                String timer = String.format("%02d:%02d", entry.remainingSeconds / 60, entry.remainingSeconds % 60);
                String line = questDisplay + " [" + members + "] - " + timer;
                context.drawText(this.textRenderer, line, boxX + 4, y, TEXT_CYAN, false);
                y += rowHeight + 2;
            }
        }
    }

    // ===================== TUERME-Tab (MG5) =====================

    private void renderTowersTab(DrawContext context, int panelLeft, int panelTop, int contentY,
                                 float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        towerUpgradeButtons.clear();

        context.drawText(this.textRenderer, decrypt("TUERME & UPGRADES (Stufe 1-" + TowerLevelConfig.MAX_LEVEL + ")",
            decryptProgress, 100), boxX, contentY, TEXT_COLOR, false);
        int y = contentY + 13;

        if (villageData == null) {
            context.drawText(this.textRenderer, decrypt("Lade Turm-Daten...", decryptProgress, 150), boxX + 4, y, TEXT_DIM, false);
            return;
        }
        if (villageData.towers.isEmpty()) {
            context.drawText(this.textRenderer, decrypt("Keine Tuerme gebaut.", decryptProgress, 150), boxX + 4, y, TEXT_DIM, false);
            return;
        }

        // Sichtbare Zeilen + Scroll-Begrenzung
        int listBottom = panelTop + PANEL_HEIGHT - 16;
        int visibleRows = Math.max(1, (listBottom - y) / TOWER_ROW_HEIGHT);
        int maxOffset = Math.max(0, villageData.towers.size() - visibleRows);
        towerScrollOffset = Math.min(towerScrollOffset, maxOffset);

        towerHoverTooltip = null;
        int end = Math.min(villageData.towers.size(), towerScrollOffset + visibleRows);
        for (int i = towerScrollOffset; i < end; i++) {
            VillageDataPacket.TowerData tower = villageData.towers.get(i);
            int rowH = TOWER_ROW_HEIGHT - 4;
            drawBox(context, boxX, y, boxWidth, rowH);

            // Zeile 1: Name, Stufe, Position
            String title = tower.displayName + "  [Stufe " + tower.level + "/" + tower.maxLevel + "]";
            context.drawText(this.textRenderer, decrypt(title, decryptProgress, 150), boxX + 6, y + 5,
                tower.level >= tower.maxLevel ? WARNING_COLOR : TEXT_WHITE, false);
            String posText = tower.position.getX() + ", " + tower.position.getY() + ", " + tower.position.getZ();
            context.drawText(this.textRenderer, posText, boxX + 6 + textRenderer.getWidth(title) + 8, y + 5, LABEL_COLOR, false);

            // Zeile 2: Kosten der nächsten Stufe
            boolean isMax = tower.level >= tower.maxLevel;
            String costText = isMax ? "Hoechststufe erreicht" : "Kosten: " + formatTowerCost(tower);
            int costColor = isMax ? TEXT_DIM : (tower.canAfford ? POSITIVE_COLOR : NEGATIVE_COLOR);
            context.drawText(this.textRenderer, decrypt(costText, decryptProgress, 200), boxX + 6, y + 17, costColor, false);

            // Upgrade-Button rechts
            int btnW = 64;
            int btnH = 18;
            int btnX = boxX + boxWidth - btnW - 6;
            int btnY = y + (rowH - btnH) / 2;
            boolean enabled = !isMax && tower.canAfford && tower.mayUpgrade;
            String label = isMax ? "MAX" : (!tower.mayUpgrade ? "GESPERRT" : "UPGRADE");
            boolean hovered = mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= btnY && mouseY <= btnY + btnH;
            context.fill(btnX, btnY, btnX + btnW, btnY + btnH,
                enabled ? (hovered ? TAB_ACTIVE_COLOR : TAB_INACTIVE_COLOR) : BOX_BG_COLOR);
            drawBorder(context, btnX, btnY, btnW, btnH, enabled ? BORDER_COLOR : BOX_BORDER_COLOR);
            int labelColor = enabled ? TEXT_COLOR : (isMax ? WARNING_COLOR : TEXT_DIM);
            context.drawText(this.textRenderer, label, btnX + (btnW - textRenderer.getWidth(label)) / 2, btnY + 5, labelColor, false);
            towerUpgradeButtons.add(new TowerUpgradeButtonRect(btnX, btnY, btnW, btnH, tower.id, enabled, tower.level + 1));

            if (hovered && !isMax) {
                towerHoverTooltip = "Stufe " + (tower.level + 1) + ": " + TowerLevelConfig.describeBonus(tower.level + 1)
                    + (!tower.mayUpgrade ? " (nur Besitzer/Host)" : (!tower.canAfford ? " (zu wenig Ressourcen)" : ""));
            }

            y += TOWER_ROW_HEIGHT;
        }

        // Scroll-Hinweis
        if (maxOffset > 0) {
            String scrollText = (towerScrollOffset + 1) + "-" + end + " / " + villageData.towers.size() + "  [Mausrad]";
            context.drawText(this.textRenderer, scrollText, boxX + boxWidth - textRenderer.getWidth(scrollText),
                contentY, LABEL_COLOR, false);
        }
    }

    /** Formatiert die Upgrade-Kosten eines Turms, z. B. "15 Eisen, 20 Stein" */
    private String formatTowerCost(VillageDataPacket.TowerData tower) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> entry : tower.upgradeCost.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            String name;
            try {
                name = ResourceType.valueOf(entry.getKey()).getDisplayName();
            } catch (IllegalArgumentException e) {
                name = entry.getKey();
            }
            sb.append(entry.getValue()).append(' ').append(name);
        }
        return sb.toString();
    }

    /** Klick auf Upgrade-Button im TUERME-Tab: nur anfragen, Server validiert */
    private boolean handleTowerClick(double mouseX, double mouseY) {
        for (TowerUpgradeButtonRect rect : towerUpgradeButtons) {
            if (!rect.contains(mouseX, mouseY)) continue;
            long now = System.currentTimeMillis();
            if (rect.enabled() && now - lastTowerUpgradeClickTime >= TOWER_UPGRADE_CLICK_COOLDOWN_MS) {
                lastTowerUpgradeClickTime = now;
                ClientNetworkHandler.sendTowerUpgrade(rect.towerId());
            }
            return true;
        }
        return false;
    }

    /** Tab-Breite so, dass alle Tabs in das Panel passen */
    private int getTabWidth() {
        int count = Tab.values().length;
        return (PANEL_WIDTH - PADDING * 2 - TAB_GAP * (count - 1)) / count;
    }

    // ===================== KONSOLE-Tab (MS8) =====================

    private void renderConsoleTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int y = contentY;
        consoleButtons.clear();

        // Bestätigungsfenster abgelaufen?
        if (pendingConfirmArgs != null && System.currentTimeMillis() - pendingConfirmTime > CONFIRM_WINDOW_MS) {
            pendingConfirmArgs = null;
        }

        // --- Status-Box ---
        drawBox(context, boxX, y, boxWidth, 34);
        if (commandState == null) {
            context.drawText(this.textRenderer, decrypt("Lade Status...", decryptProgress, 100), boxX + 8, y + 6, TEXT_DIM, false);
        } else {
            String chaosText = "CHAOS: " + commandState.chaosLevel;
            context.drawText(this.textRenderer, decrypt(chaosText, decryptProgress, 100), boxX + 8, y + 6, WARNING_COLOR, false);

            String waveText = "WELLE: " + formatWaveState(commandState);
            context.drawText(this.textRenderer, decrypt(waveText, decryptProgress, 150), boxX + 110, y + 6, TEXT_CYAN, false);

            String speedText = commandState.speedModeEnabled ? "SPEED: Stufe " + commandState.speedLevel + "/7" : "SPEED: aus";
            context.drawText(this.textRenderer, decrypt(speedText, decryptProgress, 200), boxX + 8, y + 20, LABEL_COLOR, false);

            if (commandState.paused) {
                boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
                String pauseText = "|| PAUSE AKTIV ||";
                int pw = textRenderer.getWidth(pauseText);
                context.drawText(this.textRenderer, pauseText, boxX + boxWidth - pw - 8, y + 6, blink ? NEGATIVE_COLOR : WARNING_COLOR, false);
            }
        }
        y += 40;

        boolean known = commandState != null;
        boolean paused = known && commandState.paused;

        // --- Schalter ---
        context.drawText(this.textRenderer, decrypt("SCHALTER", decryptProgress, 200), boxX, y, TEXT_COLOR, false);
        y += 11;
        int gap = 4;
        int w4 = (boxWidth - gap * 3) / 4;
        int h = 18;
        addToggleButton(boxX, y, w4, h, "WELLEN", known && commandState.wavesEnabled, "waves", known);
        addToggleButton(boxX + (w4 + gap), y, w4, h, "SPEED", known && commandState.speedModeEnabled, "speed", known);
        addToggleButton(boxX + 2 * (w4 + gap), y, w4, h, "AUTODROP", known && commandState.autoDropEnabled, "autodrop", known);
        consoleButtons.add(new ConsoleButton(boxX + 3 * (w4 + gap), y, w4, h,
            paused ? "> WEITER" : "|| PAUSE", paused ? "resume" : "pause", false));
        y += h + 8;

        // --- Chaos ± ---
        context.drawText(this.textRenderer, decrypt("CHAOS", decryptProgress, 250), boxX, y, TEXT_COLOR, false);
        y += 11;
        int w5 = (boxWidth - gap * 4) / 5;
        consoleButtons.add(new ConsoleButton(boxX, y, w5, h, "-50", "remove 50", false));
        consoleButtons.add(new ConsoleButton(boxX + (w5 + gap), y, w5, h, "-10", "remove 10", false));
        consoleButtons.add(new ConsoleButton(boxX + 2 * (w5 + gap), y, w5, h, "+10", "add 10", false));
        consoleButtons.add(new ConsoleButton(boxX + 3 * (w5 + gap), y, w5, h, "+50", "add 50", false));
        consoleButtons.add(new ConsoleButton(boxX + 4 * (w5 + gap), y, w5, h, "RESET", "reset", true));
        y += h + 8;

        // --- Wellen ---
        context.drawText(this.textRenderer, decrypt("WELLEN", decryptProgress, 300), boxX, y, TEXT_COLOR, false);
        y += 11;
        int w3 = (boxWidth - gap * 2) / 3;
        consoleButtons.add(new ConsoleButton(boxX, y, w3, h, "Welle starten", "wave", true));
        consoleButtons.add(new ConsoleButton(boxX + (w3 + gap), y, w3, h, "Boss-Welle", "forceboss", true));
        consoleButtons.add(new ConsoleButton(boxX + 2 * (w3 + gap), y, w3, h, "Nacht setzen", "night", true));
        y += h + 8;

        // --- Test-Spawns ---
        context.drawText(this.textRenderer, decrypt("TEST-SPAWNS (bei dir)", decryptProgress, 350), boxX, y, TEXT_COLOR, false);
        y += 11;
        String[][] tests = {
            {"Creeper", "test creeper"}, {"Lootbox", "test lootbox"}, {"TNT", "test tnt"}, {"Blitz", "test lightning"},
            {"Essen", "test food"}, {"Ueberraschung", "test surprise"}, {"Golem", "test support"}, {"Sapper", "spawnsapper"}
        };
        for (int i = 0; i < tests.length; i++) {
            int col = i % 4;
            int row = i / 4;
            consoleButtons.add(new ConsoleButton(boxX + col * (w4 + gap), y + row * (h + gap), w4, h,
                tests[i][0], tests[i][1], false));
        }
        y += 2 * (h + gap) + 4;

        // --- Buttons zeichnen ---
        for (ConsoleButton btn : consoleButtons) {
            drawConsoleButton(context, btn, mouseX, mouseY);
        }

        // --- Hinweis-/Feedbackzeile ---
        String hint;
        int hintColor = TEXT_DIM;
        if (pendingConfirmArgs != null) {
            hint = "Nochmal klicken zum Bestaetigen: /chaos " + pendingConfirmArgs;
            hintColor = WARNING_COLOR;
        } else if (consoleLastAction != null && System.currentTimeMillis() - consoleLastActionTime < 3000) {
            hint = "> /chaos " + consoleLastAction;
            hintColor = TEXT_CYAN;
        } else {
            hint = "Rot umrandet = Doppelklick-Bestaetigung";
        }
        context.drawText(this.textRenderer, hint, boxX, y, hintColor, false);
    }

    private void addToggleButton(int x, int y, int w, int h, String name, boolean on, String argsPrefix, boolean known) {
        String label = name + (known ? (on ? ": AN" : ": AUS") : ": ?");
        consoleButtons.add(new ConsoleButton(x, y, w, h, label, argsPrefix + (on ? " off" : " on"), false));
    }

    private void drawConsoleButton(DrawContext context, ConsoleButton btn, int mouseX, int mouseY) {
        boolean hovered = btn.contains(mouseX, mouseY);
        boolean confirming = btn.args().equals(pendingConfirmArgs);
        int bg = confirming ? 0xFF4A2A1A : (hovered ? TAB_ACTIVE_COLOR : TAB_INACTIVE_COLOR);
        context.fill(btn.x(), btn.y(), btn.x() + btn.w(), btn.y() + btn.h(), bg);

        int border = btn.needsConfirm() ? 0xFF7A2A2A : BOX_BORDER_COLOR;
        if (confirming) border = WARNING_COLOR;
        context.fill(btn.x(), btn.y(), btn.x() + btn.w(), btn.y() + 1, border);
        context.fill(btn.x(), btn.y() + btn.h() - 1, btn.x() + btn.w(), btn.y() + btn.h(), border);
        context.fill(btn.x(), btn.y(), btn.x() + 1, btn.y() + btn.h(), border);
        context.fill(btn.x() + btn.w() - 1, btn.y(), btn.x() + btn.w(), btn.y() + btn.h(), border);

        String label = confirming ? "SICHER?" : btn.label();
        int color = getConsoleLabelColor(btn, confirming);
        int textX = btn.x() + (btn.w() - textRenderer.getWidth(label)) / 2;
        context.drawText(this.textRenderer, label, textX, btn.y() + (btn.h() - 8) / 2, color, false);
    }

    private int getConsoleLabelColor(ConsoleButton btn, boolean confirming) {
        if (confirming) return WARNING_COLOR;
        String label = btn.label();
        if (label.endsWith(": AN")) return POSITIVE_COLOR;
        if (label.endsWith(": AUS")) return NEGATIVE_COLOR;
        if (btn.args().equals("resume")) return WARNING_COLOR;
        if (label.startsWith("-")) return TEXT_CYAN;
        if (label.startsWith("+")) return WARNING_COLOR;
        return TEXT_WHITE;
    }

    private String formatWaveState(ChaosCommandStatePacket state) {
        if (!state.wavesEnabled) return "deaktiviert";
        if (state.waveNumber > 0) return state.waveNumber + "/5 aktiv";
        return switch (state.wavePhase) {
            case "INACTIVE" -> "keine";
            case "WARNING" -> "Warnung!";
            case "FINISHED" -> "beendet";
            default -> state.wavePhase.startsWith("COOLDOWN") ? "Pause zw. Wellen" : state.wavePhase;
        };
    }

    /**
     * Klick-Handling für den KONSOLE-Tab. Gibt true zurück wenn der Klick verarbeitet wurde.
     */
    private boolean handleConsoleClick(double mouseX, double mouseY) {
        for (ConsoleButton btn : consoleButtons) {
            if (!btn.contains(mouseX, mouseY)) continue;

            if (btn.needsConfirm() && !btn.args().equals(pendingConfirmArgs)) {
                pendingConfirmArgs = btn.args();
                pendingConfirmTime = System.currentTimeMillis();
                return true;
            }

            pendingConfirmArgs = null;
            ClientNetworkHandler.sendExecuteCommand(btn.args());
            consoleLastAction = btn.args();
            consoleLastActionTime = System.currentTimeMillis();
            return true;
        }
        return false;
    }

    private String questDisplayName(String questEnumName) {
        try {
            return ExpeditionQuest.valueOf(questEnumName).getDisplayName();
        } catch (IllegalArgumentException e) {
            return questEnumName;
        }
    }

    /**
     * Klick-Handling für den EXPEDITION-Tab. Gibt true zurück wenn der Klick verarbeitet wurde.
     */
    private boolean handleExpeditionClick(double mouseX, double mouseY) {
        for (VolunteerRowRect rect : volunteerRowRects) {
            if (rect.contains(mouseX, mouseY)) {
                if (selectedExpeditionVolunteers.contains(rect.workerUuid())) {
                    selectedExpeditionVolunteers.remove(rect.workerUuid());
                } else if (selectedExpeditionVolunteers.size() < 3) {
                    selectedExpeditionVolunteers.add(rect.workerUuid());
                }
                return true;
            }
        }

        for (QuestCardRect rect : questCardRects) {
            if (rect.contains(mouseX, mouseY)) {
                selectedExpeditionQuest = rect.quest() == selectedExpeditionQuest ? null : rect.quest();
                return true;
            }
        }

        if (sendExpeditionButtonRect != null && sendExpeditionButtonRect.contains(mouseX, mouseY)) {
            ClientNetworkHandler.sendExpedition(new ArrayList<>(selectedExpeditionVolunteers), selectedExpeditionQuest.name());
            selectedExpeditionVolunteers.clear();
            selectedExpeditionQuest = null;
            return true;
        }

        return false;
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
        int tabWidth = getTabWidth();
        int tabX = panelLeft + PADDING;

        for (Tab tab : Tab.values()) {
            if (mouseX >= tabX && mouseX <= tabX + tabWidth &&
                mouseY >= tabY && mouseY <= tabY + TAB_HEIGHT) {
                currentTab = tab;
                updateFooterVisibility();
                return true;
            }
            tabX += tabWidth + TAB_GAP;
        }

        if (currentTab == Tab.CONSOLE && handleConsoleClick(mouseX, mouseY)) {
            return true;
        }

        if (currentTab == Tab.MAP && handleMapClick(mouseX, mouseY)) {
            return true;
        }

        if (currentTab == Tab.EXPEDITION && handleExpeditionClick(mouseX, mouseY)) {
            return true;
        }

        if (currentTab == Tab.TOWERS && handleTowerClick(mouseX, mouseY)) {
            return true;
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

    public void updateCommandState(ChaosCommandStatePacket data) {
        this.commandState = data;
        if (commandListWidget != null) {
            commandListWidget.updateState(data);
        }
    }

    public void updateVillageData(VillageDataPacket data) {
        this.villageData = data;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (currentTab == Tab.TOWERS) {
            towerScrollOffset = Math.max(0, towerScrollOffset - (int) Math.signum(amount));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, amount);
    }

    public void updateMapData(MapDataPacket data) {
        this.mapData = data;
    }

    public void updateExpeditionData(ExpeditionDataPacket data) {
        this.expeditionData = data;
        if (data != null) {
            selectedExpeditionVolunteers.removeIf(uuid ->
                data.volunteers.stream().noneMatch(v -> v.workerUuid.equals(uuid)));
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
