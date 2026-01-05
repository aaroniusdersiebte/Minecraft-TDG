package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Overlay für Viewer-Events (rechts oben, unter ChaosListOverlay)
 * Zeigt die letzten 5 Viewer-Aktionen mit Slide-in Animation
 */
@Environment(EnvType.CLIENT)
public class ViewerEventOverlay {
    private static ViewerEventOverlay instance;

    // Layout-Konstanten
    private static final int PANEL_WIDTH = 220;
    private static final int ENTRY_HEIGHT = 24;
    private static final int HEADER_HEIGHT = 18;
    private static final int PADDING = 6;
    private static final int MAX_EVENTS = 5;
    private static final long EVENT_DURATION_MS = 10000; // 10 Sekunden sichtbar
    private static final long FADE_DURATION_MS = 1000;   // 1 Sekunde Fade-out
    private static final long SLIDE_DURATION_MS = 300;   // 300ms Slide-in

    // Farben (Terminal-Style)
    private static final int BG_COLOR = 0xE8101010;
    private static final int HEADER_BG = 0xFF1A0A2E;
    private static final int BORDER_COLOR = 0xFF4A1A7A;
    private static final int TEXT_COLOR = 0xFF00FF00;
    private static final int TEXT_DIM = 0xFF008800;
    private static final int REVIVE_COLOR = 0xFF44FF44;
    private static final int SURPRISE_COLOR = 0xFFFFAA00;
    private static final int SUPPORT_COLOR = 0xFF44AAFF;
    private static final int PUSH_COLOR = 0xFFFF44FF;

    // Event-Typ Icons
    private static final String REVIVE_ICON = "\u2665";    // ♥
    private static final String SURPRISE_ICON = "?";       // ?
    private static final String SUPPORT_ICON = "\u2694";   // ⚔
    private static final String PUSH_ICON = "\u2191";      // ↑

    private final List<EventEntry> events = new ArrayList<>();

    public static class EventEntry {
        public final String viewerName;
        public final String eventType;
        public final String target;
        public final long timestamp;
        public long addedTime;

        public EventEntry(String viewerName, String eventType, String target, long timestamp) {
            this.viewerName = viewerName;
            this.eventType = eventType;
            this.target = target;
            this.timestamp = timestamp;
            this.addedTime = System.currentTimeMillis();
        }
    }

    private ViewerEventOverlay() {}

    public static ViewerEventOverlay getInstance() {
        if (instance == null) {
            instance = new ViewerEventOverlay();
        }
        return instance;
    }

    /**
     * Fügt ein neues Event hinzu
     */
    public void addEvent(String viewerName, String eventType, String target, long timestamp) {
        EventEntry entry = new EventEntry(viewerName, eventType, target, timestamp);
        events.add(0, entry); // Neueste oben

        // Entferne alte Events wenn zu viele
        while (events.size() > MAX_EVENTS) {
            events.remove(events.size() - 1);
        }
    }

    /**
     * Rendert das Overlay
     */
    public void render(DrawContext context, float tickDelta) {
        // Entferne abgelaufene Events
        long now = System.currentTimeMillis();
        Iterator<EventEntry> it = events.iterator();
        while (it.hasNext()) {
            EventEntry e = it.next();
            if (now - e.addedTime > EVENT_DURATION_MS + FADE_DURATION_MS) {
                it.remove();
            }
        }

        // Nichts rendern wenn keine Events
        if (events.isEmpty()) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;
        int screenWidth = client.getWindow().getScaledWidth();

        // Position: Rechts oben, unter ChaosListOverlay (ca. Y=180)
        int panelX = screenWidth - PANEL_WIDTH - 10;
        int panelY = 180;

        // Berechne Panel-Höhe
        int panelHeight = HEADER_HEIGHT + (events.size() * ENTRY_HEIGHT) + PADDING * 2;

        // Zeichne Hintergrund
        context.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + panelHeight, BG_COLOR);

        // Zeichne Border
        context.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + 1, BORDER_COLOR);
        context.fill(panelX, panelY + panelHeight - 1, panelX + PANEL_WIDTH, panelY + panelHeight, BORDER_COLOR);
        context.fill(panelX, panelY, panelX + 1, panelY + panelHeight, BORDER_COLOR);
        context.fill(panelX + PANEL_WIDTH - 1, panelY, panelX + PANEL_WIDTH, panelY + panelHeight, BORDER_COLOR);

        // Zeichne Header
        context.fill(panelX + 1, panelY + 1, panelX + PANEL_WIDTH - 1, panelY + HEADER_HEIGHT, HEADER_BG);
        String header = "> VIEWER_EVENTS.log";
        context.drawText(textRenderer, header, panelX + PADDING, panelY + 5, TEXT_COLOR, false);

        // Zeichne Events
        int y = panelY + HEADER_HEIGHT + PADDING;
        for (EventEntry entry : events) {
            float alpha = calculateAlpha(entry, now);
            if (alpha <= 0) continue;

            // Slide-in Animation
            float slideProgress = Math.min(1.0f, (now - entry.addedTime) / (float) SLIDE_DURATION_MS);
            int slideOffset = (int) ((1.0f - slideProgress) * 50);

            // Event-Typ Farbe und Icon
            int typeColor = getEventColor(entry.eventType);
            String icon = getEventIcon(entry.eventType);

            // Zeichne Icon + Viewer-Name
            int textX = panelX + PADDING + slideOffset;
            int alphaInt = (int) (alpha * 255);
            int colorWithAlpha = (typeColor & 0x00FFFFFF) | (alphaInt << 24);
            int dimWithAlpha = (TEXT_DIM & 0x00FFFFFF) | (alphaInt << 24);

            // Zeile 1: [Icon] ViewerName → EventType
            String line1 = icon + " " + entry.viewerName + " \u2192 " + entry.eventType;
            context.drawText(textRenderer, line1, textX, y, colorWithAlpha, false);

            // Zeile 2: Target (eingerückt)
            String line2 = "   " + entry.target;
            context.drawText(textRenderer, line2, textX, y + 10, dimWithAlpha, false);

            y += ENTRY_HEIGHT;
        }
    }

    /**
     * Berechnet Alpha-Wert für Fade-out
     */
    private float calculateAlpha(EventEntry entry, long now) {
        long age = now - entry.addedTime;
        if (age < EVENT_DURATION_MS) {
            return 1.0f;
        } else if (age < EVENT_DURATION_MS + FADE_DURATION_MS) {
            return 1.0f - ((age - EVENT_DURATION_MS) / (float) FADE_DURATION_MS);
        }
        return 0.0f;
    }

    /**
     * Gibt Farbe für Event-Typ zurück
     */
    private int getEventColor(String eventType) {
        return switch (eventType) {
            case "REVIVE" -> REVIVE_COLOR;
            case "SURPRISE" -> SURPRISE_COLOR;
            case "SUPPORT" -> SUPPORT_COLOR;
            case "PUSH" -> PUSH_COLOR;
            default -> TEXT_COLOR;
        };
    }

    /**
     * Gibt Icon für Event-Typ zurück
     */
    private String getEventIcon(String eventType) {
        return switch (eventType) {
            case "REVIVE" -> REVIVE_ICON;
            case "SURPRISE" -> SURPRISE_ICON;
            case "SUPPORT" -> SUPPORT_ICON;
            case "PUSH" -> PUSH_ICON;
            default -> ">";
        };
    }

    /**
     * Leert alle Events
     */
    public void clear() {
        events.clear();
    }
}
