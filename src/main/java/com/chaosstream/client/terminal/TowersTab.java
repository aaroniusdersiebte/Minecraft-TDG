package com.chaosstream.client.terminal;

import com.chaosstream.TowerLevelConfig;
import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.VillageDataPacket;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** TUERME-Tab (MG5): Turm-Upgrades. */
public final class TowersTab extends TerminalTab {
    public TowersTab(TerminalData data) {
        super(data);
    }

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

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        renderTowersTab(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY) {
        return handleTowerClick(mouseX, mouseY);
    }

    @Override
    public boolean mouseScrolled(double amount) {
        towerScrollOffset = Math.max(0, towerScrollOffset - (int) Math.signum(amount));
        return true;
    }

    @Override
    public void renderTooltip(DrawContext context, int mouseX, int mouseY, int width, int height) {
        if (towerHoverTooltip != null) {
            context.drawTooltip(textRenderer, Text.literal(towerHoverTooltip), mouseX, mouseY);
        }
    }

    @Override
    public void refresh(long now) {
        if (now - lastVillageRequestTime >= VILLAGE_REFRESH_INTERVAL_MS) {
            ClientNetworkHandler.requestVillageData();
            lastVillageRequestTime = now;
        }
    }

    private void renderTowersTab(DrawContext context, int panelLeft, int panelTop, int contentY,
                                 float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        towerUpgradeButtons.clear();

        context.drawText(textRenderer, decrypt("TUERME & UPGRADES (Stufe 1-" + TowerLevelConfig.MAX_LEVEL + ")",
            decryptProgress, 100), boxX, contentY, TEXT_COLOR, false);
        int y = contentY + 13;

        if (data.villageData == null) {
            context.drawText(textRenderer, decrypt("Lade Turm-Daten...", decryptProgress, 150), boxX + 4, y, TEXT_DIM, false);
            return;
        }
        if (data.villageData.towers.isEmpty()) {
            context.drawText(textRenderer, decrypt("Keine Tuerme gebaut.", decryptProgress, 150), boxX + 4, y, TEXT_DIM, false);
            return;
        }

        // Sichtbare Zeilen + Scroll-Begrenzung
        int listBottom = panelTop + PANEL_HEIGHT - 16;
        int visibleRows = Math.max(1, (listBottom - y) / TOWER_ROW_HEIGHT);
        int maxOffset = Math.max(0, data.villageData.towers.size() - visibleRows);
        towerScrollOffset = Math.min(towerScrollOffset, maxOffset);

        towerHoverTooltip = null;
        int end = Math.min(data.villageData.towers.size(), towerScrollOffset + visibleRows);
        for (int i = towerScrollOffset; i < end; i++) {
            VillageDataPacket.TowerData tower = data.villageData.towers.get(i);
            int rowH = TOWER_ROW_HEIGHT - 4;
            drawBox(context, boxX, y, boxWidth, rowH);

            // Zeile 1: Name, Stufe, Position
            String title = tower.displayName + "  [Stufe " + tower.level + "/" + tower.maxLevel + "]";
            context.drawText(textRenderer, decrypt(title, decryptProgress, 150), boxX + 6, y + 5,
                tower.level >= tower.maxLevel ? WARNING_COLOR : TEXT_WHITE, false);
            String posText = tower.position.getX() + ", " + tower.position.getY() + ", " + tower.position.getZ();
            context.drawText(textRenderer, posText, boxX + 6 + textRenderer.getWidth(title) + 8, y + 5, LABEL_COLOR, false);

            // Zeile 2: Kosten der nächsten Stufe
            boolean isMax = tower.level >= tower.maxLevel;
            String costText = isMax ? "Hoechststufe erreicht" : "Kosten: " + formatTowerCost(tower);
            int costColor = isMax ? TEXT_DIM : (tower.canAfford ? POSITIVE_COLOR : NEGATIVE_COLOR);
            context.drawText(textRenderer, decrypt(costText, decryptProgress, 200), boxX + 6, y + 17, costColor, false);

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
            context.drawText(textRenderer, label, btnX + (btnW - textRenderer.getWidth(label)) / 2, btnY + 5, labelColor, false);
            towerUpgradeButtons.add(new TowerUpgradeButtonRect(btnX, btnY, btnW, btnH, tower.id, enabled, tower.level + 1));

            if (hovered && !isMax) {
                towerHoverTooltip = "Stufe " + (tower.level + 1) + ": " + TowerLevelConfig.describeBonus(tower.level + 1)
                    + (!tower.mayUpgrade ? " (nur Besitzer/Host)" : (!tower.canAfford ? " (zu wenig Ressourcen)" : ""));
            }

            y += TOWER_ROW_HEIGHT;
        }

        // Scroll-Hinweis
        if (maxOffset > 0) {
            String scrollText = (towerScrollOffset + 1) + "-" + end + " / " + data.villageData.towers.size() + "  [Mausrad]";
            context.drawText(textRenderer, scrollText, boxX + boxWidth - textRenderer.getWidth(scrollText),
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
}
