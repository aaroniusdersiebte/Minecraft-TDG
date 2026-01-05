package com.chaosstream.client.hud;

import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.ResourceFlowDataPacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * HUD-Overlay für Resource-Flow Visualisierung
 * Gruppiertes Layout: Rohstoff → Produkt → Verbraucher
 * Terminal-Style mit Decrypt-Animation beim Öffnen
 */
@Environment(EnvType.CLIENT)
public class ResourceFlowOverlay {
    private static ResourceFlowOverlay instance;

    // State
    private boolean visible = false;
    private long openTime = 0;
    private long lastUpdateRequest = 0;
    private static final long UPDATE_INTERVAL_MS = 2000;

    // Daten vom Server
    private ResourceFlowDataPacket data = null;

    // Animation
    private static final long DECRYPT_DURATION_MS = 1200;
    private static final String GLITCH_CHARS = "!@#$%^&*0123456789";

    // Layout
    private static final int PANEL_WIDTH = 440;
    private static final int BOX_HEIGHT = 42;
    private static final int REVIVAL_BOX_HEIGHT = 60;  // NEU: Größere Box für Revival
    private static final int BOX_SPACING = 8;
    private static final int PADDING = 10;
    private static final int HEADER_HEIGHT = 26;
    private static final int FOOTER_HEIGHT = 22;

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
    private static final int POSITIVE_COLOR = 0xFF00FF00;
    private static final int NEGATIVE_COLOR = 0xFFFF5555;
    private static final int WARNING_COLOR = 0xFFFFAA00;
    private static final int ARROW_COLOR = 0xFF888888;
    private static final int LABEL_COLOR = 0xFFAAAAAA;
    private static final int REVIVAL_COLOR = 0xFF44AAFF;  // NEU: Hellblau für Revival
    private static final int REVIVAL_PROGRESS_BG = 0xFF1A1A2A;
    private static final int REVIVAL_PROGRESS_FG = 0xFF3388FF;

    public static ResourceFlowOverlay getInstance() {
        if (instance == null) {
            instance = new ResourceFlowOverlay();
        }
        return instance;
    }

    public void toggle() {
        if (visible) {
            hide();
        } else {
            show();
        }
    }

    public void show() {
        visible = true;
        openTime = System.currentTimeMillis();
        ClientNetworkHandler.requestResourceFlowData();
        lastUpdateRequest = System.currentTimeMillis();
    }

    public void hide() {
        visible = false;
    }

    public boolean isVisible() {
        return visible;
    }

    public void updateData(ResourceFlowDataPacket packet) {
        this.data = packet;
    }

    /**
     * Haupt-Render-Methode
     */
    public void render(DrawContext context, float tickDelta) {
        if (!visible) return;

        // Auto-Update
        long now = System.currentTimeMillis();
        if (now - lastUpdateRequest > UPDATE_INTERVAL_MS) {
            ClientNetworkHandler.requestResourceFlowData();
            lastUpdateRequest = now;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;

        // Decrypt-Progress
        long elapsed = now - openTime;
        float decryptProgress = Math.min(1.0f, (float) elapsed / DECRYPT_DURATION_MS);

        // Panel-Größe (6 Boxen + Revival-Box wenn NPCs in Queue)
        int numBoxes = 6;
        boolean showRevival = data != null && data.revivalQueueSize > 0;
        int panelHeight = HEADER_HEIGHT + (numBoxes * (BOX_HEIGHT + BOX_SPACING)) + FOOTER_HEIGHT + PADDING;
        if (showRevival) {
            panelHeight += REVIVAL_BOX_HEIGHT + BOX_SPACING;
        }

        // Zentrieren
        int screenWidth = client.getWindow().getScaledWidth();
        int screenHeight = client.getWindow().getScaledHeight();
        int panelX = (screenWidth - PANEL_WIDTH) / 2;
        int panelY = (screenHeight - panelHeight) / 2;

        // Hintergrund
        context.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + panelHeight, BG_COLOR);

        // Scanlines
        for (int y = panelY; y < panelY + panelHeight; y += 3) {
            context.fill(panelX, y, panelX + PANEL_WIDTH, y + 1, SCANLINE_COLOR);
        }

        // Border
        drawTerminalBorder(context, panelX, panelY, PANEL_WIDTH, panelHeight);

        // Header
        context.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + HEADER_HEIGHT, HEADER_COLOR);
        String header = decrypt("> RESOURCE_FLOW.exe", decryptProgress, 0);
        context.drawText(textRenderer, header, panelX + PADDING, panelY + 8, TEXT_COLOR, false);

        // Cursor-Blinken
        if ((now / 500) % 2 == 0 && decryptProgress >= 1.0f) {
            int cursorX = panelX + PADDING + textRenderer.getWidth("> RESOURCE_FLOW.exe");
            context.drawText(textRenderer, "_", cursorX, panelY + 8, TEXT_COLOR, false);
        }

        int contentY = panelY + HEADER_HEIGHT + PADDING / 2;

        if (data == null) {
            context.drawText(textRenderer, decrypt("Lade Daten...", decryptProgress, 200), panelX + PADDING, contentY + 20, TEXT_DIM, false);
        } else {
            // Box 1: STEIN → ZEMENT → MAUER (Bastler: 5 Stein → 2 Zement)
            contentY = renderFlowBox(context, textRenderer, panelX, contentY, decryptProgress, 100,
                "STEIN", "ZEMENT", "MAUER",
                ResourceType.STONE, ResourceType.CEMENT,
                String.format("Mauer %d%%", data.wallHealthPercent),
                data.wallHealthPercent < 100);

            // Box 2: HOLZ → MUNITION → TÜRME (Schmied: 5 Holz → 5 Ammo)
            contentY = renderFlowBox(context, textRenderer, panelX, contentY, decryptProgress, 200,
                "HOLZ", "MUNITION", "TUERME",
                ResourceType.WOOD, ResourceType.AMMO,
                String.format("%d Tuerme", data.towerCount),
                data.towerCount > 0);

            // Box 3: EISEN → RUESTUNG → NPCs (Schmied: 5 Eisen → 1 Rüstung, +20 HP)
            contentY = renderFlowBox(context, textRenderer, panelX, contentY, decryptProgress, 300,
                "EISEN", "RUESTUNG", "NPCs",
                ResourceType.IRON, ResourceType.ARMOR,
                "+20 HP/Nacht",
                true);

            // Box 4: NAHRUNG → ESSEN → NPCs (Koch: 2 Raw Food → 1 Cooked Food)
            contentY = renderFlowBox(context, textRenderer, panelX, contentY, decryptProgress, 400,
                "NAHRUNG", "ESSEN", "NPCs",
                ResourceType.RAW_FOOD, ResourceType.COOKED_FOOD,
                String.format("%d/Nacht", data.totalNPCs),
                true);

            // Box 5: GOLD → REPAIR_KIT → MAUER (Bastler: 2 Gold → 1 Repair Kit)
            contentY = renderFlowBox(context, textRenderer, panelX, contentY, decryptProgress, 500,
                "GOLD", "REPAIR_KIT", "MAUER",
                ResourceType.GOLD, ResourceType.REPAIR_KIT,
                "Reparatur",
                data.wallHealthPercent < 100);

            // Box 6: PILZE → SCHADENS-TRANK → +25% DMG (Alchemist: 5 Pilze → 1 Trank)
            contentY = renderFlowBox(context, textRenderer, panelX, contentY, decryptProgress, 600,
                "PILZE", "SCHADENS-TRANK", "+25% DMG",
                ResourceType.MUSHROOM, ResourceType.DAMAGE_POTION,
                "Alle NPCs",
                true);

            // Revival-Box (wenn NPCs in der Warteschlange)
            if (showRevival) {
                contentY = renderRevivalBox(context, textRenderer, panelX, contentY, decryptProgress, 700);
            }
        }

        // Footer
        int footerY = panelY + panelHeight - FOOTER_HEIGHT;
        context.fill(panelX + PADDING, footerY, panelX + PANEL_WIDTH - PADDING, footerY + 1, BORDER_COLOR);

        if (data != null) {
            String status = String.format("NPCs: %d | Core: %d%%", data.totalNPCs, data.coreHealthPercent);
            context.drawText(textRenderer, decrypt(status, decryptProgress, 600), panelX + PADDING, footerY + 6, TEXT_COLOR, false);
        }

        // Schließ-Hinweis
        String closeHint = "[H]";
        int hintWidth = textRenderer.getWidth(closeHint);
        context.drawText(textRenderer, closeHint, panelX + PANEL_WIDTH - hintWidth - PADDING, footerY + 6, TEXT_DIM, false);
    }

    /**
     * Rendert eine Flow-Box: Rohstoff → Produkt → Verbraucher
     * productName und productType können null sein für reine Rohstoff-Anzeige
     */
    private int renderFlowBox(DrawContext context, TextRenderer textRenderer, int panelX, int y,
                              float decryptProgress, int delayMs,
                              String rawName, String productName, String consumerName,
                              ResourceType rawType, ResourceType productType,
                              String consumerInfo, boolean hasActiveConsumption) {

        int boxX = panelX + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;

        // Box-Hintergrund
        context.fill(boxX, y, boxX + boxWidth, y + BOX_HEIGHT, BOX_BG_COLOR);
        drawBoxBorder(context, boxX, y, boxWidth, BOX_HEIGHT);

        // Titel-Zeile: ROHSTOFF → PRODUKT → VERBRAUCHER
        String title;
        if (productName == null) {
            title = rawName + " " + consumerInfo;
        } else if (consumerName != null) {
            title = rawName + " -> " + productName + " -> " + consumerName;
        } else {
            title = rawName + " -> " + productName;
        }
        context.drawText(textRenderer, decrypt(title, decryptProgress, delayMs), boxX + 6, y + 4, LABEL_COLOR, false);

        // Daten-Zeile
        ResourceFlowDataPacket.ResourceFlowData rawData = data.resources.get(rawType);
        ResourceFlowDataPacket.ResourceFlowData productData = productType != null ? data.resources.get(productType) : null;

        int dataY = y + 16;

        // Nur Rohstoff-Anzeige (wenn kein Produkt)
        if (rawData != null && productName == null) {
            String rawStock = String.format("%s: %d", rawName, rawData.currentStock);
            String rawRate = formatRate(rawData.productionRate);

            context.drawText(textRenderer, decrypt(rawStock, decryptProgress, delayMs + 50), boxX + 6, dataY, TEXT_CYAN, false);
            context.drawText(textRenderer, decrypt(rawRate, decryptProgress, delayMs + 100), boxX + 100, dataY, POSITIVE_COLOR, false);

            // Netto-Bilanz
            double netRate = rawData.productionRate - rawData.consumptionRate;
            String netStr = formatNetRate(netRate);
            int netColor = netRate > 0.1 ? POSITIVE_COLOR : (netRate < -0.1 ? NEGATIVE_COLOR : TEXT_DIM);
            int netX = boxX + boxWidth - textRenderer.getWidth(netStr) - 6;
            context.drawText(textRenderer, decrypt(netStr, decryptProgress, delayMs + 150), netX, dataY, netColor, false);
        }
        // Volle Rohstoff → Produkt Anzeige
        else if (rawData != null && productData != null) {
            // Rohstoff: Bestand + Rate
            String rawStock = String.format("%s: %d", rawName.substring(0, Math.min(5, rawName.length())), rawData.currentStock);
            String rawRate = formatRate(rawData.productionRate);

            context.drawText(textRenderer, decrypt(rawStock, decryptProgress, delayMs + 50), boxX + 6, dataY, TEXT_CYAN, false);
            context.drawText(textRenderer, decrypt(rawRate, decryptProgress, delayMs + 100), boxX + 70, dataY, POSITIVE_COLOR, false);

            // Pfeil
            context.drawText(textRenderer, decrypt("->", decryptProgress, delayMs + 150), boxX + 115, dataY, ARROW_COLOR, false);

            // Produkt: Bestand + Rate
            String prodStock = String.format("%s: %d", productName.substring(0, Math.min(5, productName.length())), productData.currentStock);
            String prodRate = formatRate(productData.productionRate);

            context.drawText(textRenderer, decrypt(prodStock, decryptProgress, delayMs + 200), boxX + 135, dataY, TEXT_CYAN, false);
            context.drawText(textRenderer, decrypt(prodRate, decryptProgress, delayMs + 250), boxX + 205, dataY, POSITIVE_COLOR, false);

            // Verbraucher-Info
            if (consumerName != null) {
                context.drawText(textRenderer, decrypt("->", decryptProgress, delayMs + 300), boxX + 250, dataY, ARROW_COLOR, false);

                int consumerColor = hasActiveConsumption ? WARNING_COLOR : TEXT_DIM;
                context.drawText(textRenderer, decrypt(consumerInfo, decryptProgress, delayMs + 350), boxX + 270, dataY, consumerColor, false);
            } else {
                context.drawText(textRenderer, decrypt(consumerInfo, decryptProgress, delayMs + 300), boxX + 250, dataY, TEXT_DIM, false);
            }

            // Netto-Bilanz (am Ende)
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

    private void drawTerminalBorder(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + 2, BORDER_COLOR);
        context.fill(x, y, x + 2, y + height, BORDER_COLOR);
        context.fill(x + width - 2, y, x + width, y + height, BORDER_COLOR);
        context.fill(x, y + height - 2, x + width, y + height, BORDER_COLOR);
    }

    private void drawBoxBorder(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + 1, BOX_BORDER_COLOR);
        context.fill(x, y, x + 1, y + height, BOX_BORDER_COLOR);
        context.fill(x + width - 1, y, x + width, y + height, BOX_BORDER_COLOR);
        context.fill(x, y + height - 1, x + width, y + height, BOX_BORDER_COLOR);
    }

    private String decrypt(String text, float progress, int extraDelayMs) {
        long elapsed = System.currentTimeMillis() - openTime;
        float adjustedProgress = Math.max(0, Math.min(1.0f, (float) (elapsed - extraDelayMs) / 400));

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

    /**
     * Rendert die Revival-Box mit Warteschlange und Fortschrittsanzeige
     * Zeigt Heiler-Anzahl und Revival-Geschwindigkeit
     */
    private int renderRevivalBox(DrawContext context, TextRenderer textRenderer, int panelX, int y,
                                  float decryptProgress, int delayMs) {
        int boxX = panelX + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;

        // Box-Hintergrund (etwas größer)
        context.fill(boxX, y, boxX + boxWidth, y + REVIVAL_BOX_HEIGHT, BOX_BG_COLOR);
        drawBoxBorder(context, boxX, y, boxWidth, REVIVAL_BOX_HEIGHT);

        // Titel mit Icon und Heiler-Info
        String speedLabel = getRevivalSpeedLabel(data.healerCount);
        String title = String.format("REVIVAL [%d] - %s", data.revivalQueueSize, speedLabel);
        context.drawText(textRenderer, decrypt(title, decryptProgress, delayMs), boxX + 6, y + 4, REVIVAL_COLOR, false);

        // Heiler-Anzahl rechts oben
        String healerInfo = String.format("[%d Heiler]", data.healerCount);
        int healerColor = data.healerCount > 0 ? POSITIVE_COLOR : NEGATIVE_COLOR;
        int healerWidth = textRenderer.getWidth(healerInfo);
        context.drawText(textRenderer, decrypt(healerInfo, decryptProgress, delayMs + 25),
            boxX + boxWidth - healerWidth - 6, y + 4, healerColor, false);

        // Aktuell wiederbelebender NPC
        int dataY = y + 16;
        if (data.currentlyRevivingName != null && data.healerCount > 0) {
            // Name und Klasse
            String revivingText = String.format(">> %s (%s)", data.currentlyRevivingName,
                data.currentlyRevivingClass != null ? data.currentlyRevivingClass : "?");
            context.drawText(textRenderer, decrypt(revivingText, decryptProgress, delayMs + 50), boxX + 6, dataY, TEXT_CYAN, false);

            // Fortschrittsbalken
            int barY = dataY + 12;
            int barWidth = boxWidth - 80;
            int barHeight = 8;

            // Zeit-Anzeige
            int minutes = data.revivalRemainingSeconds / 60;
            int seconds = data.revivalRemainingSeconds % 60;
            String timeStr = String.format("%d:%02d", minutes, seconds);
            int timeWidth = textRenderer.getWidth(timeStr);
            context.drawText(textRenderer, decrypt(timeStr, decryptProgress, delayMs + 100),
                boxX + boxWidth - timeWidth - 6, dataY, WARNING_COLOR, false);

            // Fortschrittsbalken Hintergrund
            context.fill(boxX + 6, barY, boxX + 6 + barWidth, barY + barHeight, REVIVAL_PROGRESS_BG);

            // Fortschrittsbalken Füllung
            float progress = 1.0f - ((float) data.revivalRemainingSeconds / Math.max(1, data.revivalTotalSeconds));
            int filledWidth = (int) (barWidth * Math.max(0, Math.min(1, progress)));
            if (filledWidth > 0) {
                context.fill(boxX + 6, barY, boxX + 6 + filledWidth, barY + barHeight, REVIVAL_PROGRESS_FG);
            }

            // Fortschrittsbalken Border
            drawBoxBorder(context, boxX + 6, barY, barWidth, barHeight);
        } else if (data.healerCount == 0) {
            // Keine Heiler - Pausiert
            context.drawText(textRenderer, decrypt("!! PAUSIERT - Heiler benoetigt !!", decryptProgress, delayMs + 50),
                boxX + 6, dataY, NEGATIVE_COLOR, false);
        } else {
            context.drawText(textRenderer, decrypt("Warte auf Heiler...", decryptProgress, delayMs + 50),
                boxX + 6, dataY, TEXT_DIM, false);
        }

        // Warteschlange (nächste NPCs)
        int queueY = y + 40;
        StringBuilder queueStr = new StringBuilder("Wartend: ");
        if (data.revivalQueue != null && !data.revivalQueue.isEmpty()) {
            for (int i = 0; i < data.revivalQueue.size(); i++) {
                if (i > 0) queueStr.append(", ");
                queueStr.append(data.revivalQueue.get(i));
            }
            // Zeige "..." wenn mehr NPCs in der Queue sind
            int remaining = data.revivalQueueSize - 1 - data.revivalQueue.size();
            if (remaining > 0) {
                queueStr.append(" (+").append(remaining).append(" mehr)");
            }
        } else if (data.revivalQueueSize > 1) {
            queueStr.append("...").append(data.revivalQueueSize - 1).append(" NPCs");
        } else {
            queueStr.append("-");
        }
        context.drawText(textRenderer, decrypt(queueStr.toString(), decryptProgress, delayMs + 150),
            boxX + 6, queueY, LABEL_COLOR, false);

        return y + REVIVAL_BOX_HEIGHT + BOX_SPACING;
    }

    /**
     * Gibt das Speed-Label basierend auf Heiler-Anzahl zurück
     */
    private String getRevivalSpeedLabel(int healerCount) {
        return switch (healerCount) {
            case 0 -> "PAUSIERT";
            case 1 -> "5 Min";
            case 2 -> "3 Min";
            default -> "2 Min";
        };
    }
}
