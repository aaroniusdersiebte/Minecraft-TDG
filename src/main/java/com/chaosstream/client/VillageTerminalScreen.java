package com.chaosstream.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.screen.Screen;
import com.chaosstream.client.terminal.CommandsTab;
import com.chaosstream.client.terminal.ConsoleTab;
import com.chaosstream.client.terminal.ExpeditionTab;
import com.chaosstream.client.terminal.MapTab;
import com.chaosstream.client.terminal.ResourcesTab;
import com.chaosstream.client.terminal.TerminalData;
import com.chaosstream.client.terminal.TerminalTab;
import com.chaosstream.client.terminal.TowersTab;
import com.chaosstream.client.terminal.VillageTab;
import com.chaosstream.client.widget.CommandListEntry;
import com.chaosstream.client.widget.CommandListWidget;
import com.chaosstream.client.widget.NPCListEntry;
import com.chaosstream.client.widget.NPCListWidget;
import com.chaosstream.network.ChaosCommandStatePacket;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.network.ExpeditionDataPacket;
import com.chaosstream.network.MapDataPacket;
import com.chaosstream.network.ResourceFlowDataPacket;
import com.chaosstream.network.VillageDataPacket;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import static com.chaosstream.client.terminal.TerminalDraw.*;
import java.util.EnumMap;
import java.util.Map;

/**
 * Village Terminal Screen im Terminal-Stil
 * Ersetzt ResourceFlowOverlay + ChaosCommandScreen
 * Tab-System: RESOURCES + VILLAGE + TUERME + COMMANDS + MAP + EXPEDITION + KONSOLE
 */
@Environment(EnvType.CLIENT)
public class VillageTerminalScreen extends Screen {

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

    private final TerminalData data = new TerminalData();
    private final MapTab mapTab = new MapTab(data);
    private final ExpeditionTab expeditionTab = new ExpeditionTab(data);
    private final Map<Tab, TerminalTab> tabs = new EnumMap<>(Map.of(
        Tab.RESOURCES, new ResourcesTab(data),
        Tab.VILLAGE, new VillageTab(data),
        Tab.TOWERS, new TowersTab(data),
        Tab.COMMANDS, new CommandsTab(data),
        Tab.MAP, mapTab,
        Tab.EXPEDITION, expeditionTab,
        Tab.CONSOLE, new ConsoleTab(data)));

    // Widgets
    private TextFieldWidget viewerNameField;
    private ButtonWidget assignFollowerButton;
    private ButtonWidget unassignFollowerButton;
    private ButtonWidget followerInventoryButton;

    // Animation
    private long openTime;

    public VillageTerminalScreen() {
        super(Text.literal("Village Terminal"));
    }

    @Override
    protected void init() {
        super.init();
        this.openTime = System.currentTimeMillis();
        for (TerminalTab tab : tabs.values()) {
            tab.attach(this.client, this.textRenderer, openTime);
        }

        // Daten anfordern
        ClientNetworkHandler.requestResourceFlowData();
        ClientNetworkHandler.requestEconomyData();
        ClientNetworkHandler.requestCommandState();
        ClientNetworkHandler.requestMapData();
        mapTab.markRequested();
        ClientNetworkHandler.requestExpeditionData();
        expeditionTab.markRequested();

        // NPCListWidget erstellen (für VILLAGE Tab)
        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int panelLeft = centerX - PANEL_WIDTH / 2;
        int panelTop = centerY - PANEL_HEIGHT / 2;

        // Position: Unter NPC LISTE Header
        int listTop = panelTop + 165;
        int listBottom = panelTop + PANEL_HEIGHT - 14;
        int listWidth = PANEL_WIDTH - PADDING * 4;

        data.npcListWidget = new NPCListWidget(
            this.client,
            listWidth,
            listBottom - listTop,
            listTop,
            listBottom,
            NPCListEntry.getEntryHeight()
        );
        data.npcListWidget.setLeftPos(panelLeft + PADDING * 2);

        if (data.economyData != null) {
            data.npcListWidget.updateEntries(data.economyData.workers);
        }

        this.addSelectableChild(data.npcListWidget);

        // CommandListWidget + Follower-Footer erstellen (für COMMANDS Tab)
        int cmdContentY = panelTop + HEADER_HEIGHT + TAB_HEIGHT + 8;
        int cmdListTop = cmdContentY + 14;
        int cmdFooterHeight = 54;
        data.commandsFooterY = panelTop + PANEL_HEIGHT - 14 - cmdFooterHeight;
        int cmdListBottom = data.commandsFooterY - 6;

        data.commandListWidget = new CommandListWidget(
            this.client,
            listWidth,
            cmdListBottom - cmdListTop,
            cmdListTop,
            cmdListBottom,
            CommandListEntry.getEntryHeight()
        );
        data.commandListWidget.setLeftPos(panelLeft + PADDING * 2);
        this.addSelectableChild(data.commandListWidget);

        int fieldX = panelLeft + PADDING * 2;
        int fieldY = data.commandsFooterY + 12;
        viewerNameField = new TextFieldWidget(textRenderer, fieldX, fieldY, 150, 16, Text.literal("Viewer Name"));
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
        String header = decrypt("> VILLAGE_TERMINAL.exe", openTime, 0);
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

            String tabText = decrypt(tab.displayName, openTime, 100);
            int textX = tabX + (tabWidth - textRenderer.getWidth(tabText)) / 2;
            int textColor = isActive ? TEXT_COLOR : TEXT_DIM;
            context.drawText(this.textRenderer, tabText, textX, tabY + 7, textColor, false);

            tabX += tabWidth + TAB_GAP;
        }

        // Tab-Content
        int contentY = panelTop + HEADER_HEIGHT + TAB_HEIGHT + 8;
        TerminalTab content = tabs.get(currentTab);
        content.render(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY, delta);
        content.refresh(System.currentTimeMillis());

        // Footer
        context.drawText(this.textRenderer, "[ESC] Schliessen", panelLeft + 8, panelTop + PANEL_HEIGHT - 12, TEXT_DIM, false);

        super.render(context, mouseX, mouseY, delta);

        // Tooltips (nach allem anderen)
        content.renderTooltip(context, mouseX, mouseY, this.width, this.height);
    }

    /** Tab-Breite so, dass alle Tabs in das Panel passen */
    private int getTabWidth() {
        int count = Tab.values().length;
        return (PANEL_WIDTH - PADDING * 2 - TAB_GAP * (count - 1)) / count;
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

        if (tabs.get(currentTab).mouseClicked(mouseX, mouseY)) {
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // Daten-Update-Methoden
    public void updateResourceFlowData(ResourceFlowDataPacket packet) {
        data.resourceFlowData = packet;
    }

    public void updateEconomyData(EconomyDataPacket packet) {
        data.economyData = packet;
        if (data.npcListWidget != null && packet != null) {
            data.npcListWidget.updateEntries(packet.workers);
        }
    }

    public void updateCommandState(ChaosCommandStatePacket packet) {
        data.commandState = packet;
        if (data.commandListWidget != null) {
            data.commandListWidget.updateState(packet);
        }
    }

    public void updateVillageData(VillageDataPacket packet) {
        data.villageData = packet;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (tabs.get(currentTab).mouseScrolled(amount)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, amount);
    }

    public void updateMapData(MapDataPacket packet) {
        data.mapData = packet;
    }

    public void updateExpeditionData(ExpeditionDataPacket packet) {
        data.expeditionData = packet;
        expeditionTab.onData(packet);
    }
}
