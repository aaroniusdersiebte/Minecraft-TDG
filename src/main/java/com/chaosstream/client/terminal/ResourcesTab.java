package com.chaosstream.client.terminal;

import com.chaosstream.client.widget.ResourceTooltipRenderer;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.ResourceFlowDataPacket;
import net.minecraft.client.gui.DrawContext;

/** RESOURCES-Tab: Ressourcenfluss mit Tooltip. */
public final class ResourcesTab extends TerminalTab {
    public ResourcesTab(TerminalData data) {
        super(data);
    }

    private ResourceType hoveredRawType = null;
    private ResourceType hoveredProductType = null;

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        hoveredRawType = null;
        hoveredProductType = null;
        renderResourcesTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY);
    }

    @Override
    public void renderTooltip(DrawContext context, int mouseX, int mouseY, int width, int height) {
        if ((hoveredRawType != null || hoveredProductType != null) && data.economyData != null) {
            renderFlowTooltip(context, mouseX, mouseY, width, height);
        }
    }

    private void renderResourcesTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY) {
        if (data.resourceFlowData == null) {
            context.drawText(textRenderer, decrypt("Lade Daten...", decryptProgress, 200), panelLeft + PADDING, contentY + 20, TEXT_DIM, false);
            return;
        }

        // MG10: 4 Ressourcen
        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 100,
            "MATERIAL", "MUNITION", "TUERME",
            ResourceType.MATERIAL, ResourceType.AMMO,
            String.format("%d Tuerme", data.resourceFlowData.towerCount),
            data.resourceFlowData.towerCount > 0, mouseX, mouseY);

        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 150,
            "MATERIAL", null, null,
            ResourceType.MATERIAL, null,
            String.format("-> Mauer %d%%", data.resourceFlowData.wallHealthPercent),
            data.resourceFlowData.wallHealthPercent < 100, mouseX, mouseY);

        contentY = renderFlowBox(context, panelLeft, contentY, decryptProgress, 200,
            "METALL", null, null,
            ResourceType.METAL, null,
            "-> Ruestung / Upgrades",
            true, mouseX, mouseY);

        renderFlowBox(context, panelLeft, contentY, decryptProgress, 250,
            "NAHRUNG", null, null,
            ResourceType.FOOD, null,
            String.format("-> Buffs (%d NPCs)", data.resourceFlowData.totalNPCs),
            true, mouseX, mouseY);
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
        String title = productName == null
            ? rawName + " " + consumerInfo
            : rawName + " -> " + productName + " -> " + consumerName;
        context.drawText(textRenderer, decrypt(title, decryptProgress, delayMs), boxX + 6, y + 4, LABEL_COLOR, false);

        // Daten-Zeile
        if (data.resourceFlowData != null) {
            ResourceFlowDataPacket.ResourceFlowData rawData = data.resourceFlowData.resources.get(rawType);
            ResourceFlowDataPacket.ResourceFlowData productData =
                productType != null ? data.resourceFlowData.resources.get(productType) : null;

            int dataY = y + 16;

            if (rawData != null && productType == null) {
                context.drawText(textRenderer, decrypt(rawName + ": " + rawData.currentStock, decryptProgress, delayMs + 50), boxX + 6, dataY, TEXT_CYAN, false);
                context.drawText(textRenderer, decrypt(formatRate(rawData.productionRate), decryptProgress, delayMs + 100), boxX + 135, dataY, POSITIVE_COLOR, false);
                double net = rawData.productionRate - rawData.consumptionRate;
                String netStr = formatNetRate(net);
                int netColor = net > 0.1 ? POSITIVE_COLOR : (net < -0.1 ? NEGATIVE_COLOR : TEXT_DIM);
                context.drawText(textRenderer, decrypt(netStr, decryptProgress, delayMs + 150),
                    boxX + boxWidth - textRenderer.getWidth(netStr) - 6, dataY, netColor, false);
            } else if (rawData != null && productData != null) {
                // Rohstoff
                String rawStock = String.format("%s: %d", rawName.substring(0, Math.min(5, rawName.length())), rawData.currentStock);
                String rawRate = formatRate(rawData.productionRate);
                context.drawText(textRenderer, decrypt(rawStock, decryptProgress, delayMs + 50), boxX + 6, dataY, TEXT_CYAN, false);
                context.drawText(textRenderer, decrypt(rawRate, decryptProgress, delayMs + 100), boxX + 70, dataY, POSITIVE_COLOR, false);

                // Pfeil
                context.drawText(textRenderer, decrypt("->", decryptProgress, delayMs + 150), boxX + 115, dataY, ARROW_COLOR, false);

                // Produkt
                String prodStock = String.format("%s: %d", productName.substring(0, Math.min(5, productName.length())), productData.currentStock);
                String prodRate = formatRate(productData.productionRate);
                context.drawText(textRenderer, decrypt(prodStock, decryptProgress, delayMs + 200), boxX + 135, dataY, TEXT_CYAN, false);
                context.drawText(textRenderer, decrypt(prodRate, decryptProgress, delayMs + 250), boxX + 205, dataY, POSITIVE_COLOR, false);

                // Verbraucher
                context.drawText(textRenderer, decrypt("->", decryptProgress, delayMs + 300), boxX + 250, dataY, ARROW_COLOR, false);
                int consumerColor = hasActiveConsumption ? WARNING_COLOR : TEXT_DIM;
                context.drawText(textRenderer, decrypt(consumerInfo, decryptProgress, delayMs + 350), boxX + 270, dataY, consumerColor, false);

                // Netto-Bilanz
                double netRate = productData.productionRate - productData.consumptionRate;
                String netStr = formatNetRate(netRate);
                int netColor = netRate > 0.1 ? POSITIVE_COLOR : (netRate < -0.1 ? NEGATIVE_COLOR : TEXT_DIM);
                int netX = boxX + boxWidth - textRenderer.getWidth(netStr) - 6;
                context.drawText(textRenderer, decrypt(netStr, decryptProgress, delayMs + 400), netX, dataY, netColor, false);
            }

            // Verbrauchs-Zeile
            int consumeY = y + 28;
            if (productData != null && productData.consumptionRate > 0.1) {
                String consumeStr = String.format("Verbrauch: %.1f/min", productData.consumptionRate);
                context.drawText(textRenderer, decrypt(consumeStr, decryptProgress, delayMs + 450), boxX + 135, consumeY, NEGATIVE_COLOR, false);
            }
        }

        return y + BOX_HEIGHT + BOX_SPACING;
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

    /**
     * Rendert Tooltip für Flow-Box mit beiden ResourceTypes (Rohstoff + Produkt)
     */
    private void renderFlowTooltip(DrawContext context, int mouseX, int mouseY, int width, int height) {
        java.util.List<String> rawWorkers = hoveredRawType != null ?
            ResourceTooltipRenderer.getWorkersForResource(hoveredRawType, data.economyData.workers) :
            java.util.Collections.emptyList();
        java.util.List<String> productWorkers = hoveredProductType != null ?
            ResourceTooltipRenderer.getWorkersForResource(hoveredProductType, data.economyData.workers) :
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
        if (tooltipX + tooltipWidth > width - 10) tooltipX = mouseX - tooltipWidth - 12;
        if (tooltipY + tooltipHeight > height - 10) tooltipY = height - tooltipHeight - 10;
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
