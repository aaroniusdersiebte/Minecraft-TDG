package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.Random;

/**
 * Overlay für Surprise-Wheel Animation (Glücksrad)
 * Zeigt Spinner-Animation wenn ein Viewer Überraschung auslöst
 */
@Environment(EnvType.CLIENT)
public class SurpriseWheelOverlay {
    private static SurpriseWheelOverlay instance;

    // Layout-Konstanten
    private static final int PANEL_WIDTH = 180;
    private static final int PANEL_HEIGHT = 120;
    private static final int PADDING = 8;

    // Timing
    private static final long SPIN_DURATION_MS = 3000;   // 3 Sekunden Spin
    private static final long RESULT_DURATION_MS = 2000; // 2 Sekunden Ergebnis

    // Farben
    private static final int BG_COLOR = 0xE8101010;
    private static final int BORDER_COLOR = 0xFFFFAA00;
    private static final int TEXT_COLOR = 0xFFFFFFFF;

    // Event-Typen mit Farben (muss mit Server SurpriseType enum übereinstimmen!)
    private static final String[] EVENT_NAMES = {
        "Ressourcen",    // 0 - RESOURCES
        "Lootbox",       // 1 - LOOTBOX
        "Blitzschlag!",  // 2 - LIGHTNING
        "Teleport!",     // 3 - TELEPORT
        "Monster",       // 4 - MOB_WAVE
        "TNT!",          // 5 - TNT
        "Verlangsamung", // 6 - SLOWNESS
        "Blindheit"      // 7 - BLINDNESS
    };
    private static final String[] EVENT_ICONS = {
        "\u2605",  // ★ Ressourcen
        "\u2734",  // ✴ Lootbox
        "\u26A1",  // ⚡ Blitz
        "\u2728",  // ✨ Teleport
        "\u2620",  // ☠ Monster
        "\u2622",  // ☢ TNT
        "\u23F3",  // ⏳ Slowness
        "\u2B24"   // ⬤ Blindness (dunkler Kreis)
    };
    private static final int[] EVENT_COLORS = {
        0xFF44FF44,  // Grün - Ressourcen
        0xFFFFDD00,  // Gold - Lootbox
        0xFF00FFFF,  // Cyan - Blitz
        0xFF9900FF,  // Lila - Teleport
        0xFFFF4444,  // Rot - Monster
        0xFFFF8800,  // Orange - TNT
        0xFF666666,  // Grau - Slowness
        0xFF111111   // Dunkel - Blindness
    };
    private static final int EVENT_COUNT = 8;

    // Boss-Typen mit Farben (muss mit Server BossType enum übereinstimmen! FIRE/ICE/POISON/LIGHTNING)
    private static final String[] BOSS_NAMES = {
        "Inferno-Tyrann", // 0 - FIRE
        "Frost-Monarch",  // 1 - ICE
        "Pest-Ältester",  // 2 - POISON
        "Sturm-Rufer"     // 3 - LIGHTNING
    };
    private static final String[] BOSS_ICONS = {
        "🔥", // 🔥 Feuer
        "❄",       // ❄ Eis
        "☠",       // ☠ Gift
        "⚡"        // ⚡ Blitz
    };
    private static final int[] BOSS_COLORS = {
        0xFFFF6600,  // Orange - Feuer
        0xFF66DDFF,  // Cyan - Eis
        0xFF44DD44,  // Grün - Gift
        0xFFFFEE44   // Gelb - Blitz
    };
    private static final int BOSS_COUNT = 4;

    // State
    private boolean active = false;
    private boolean isBossRoll = false;
    private String viewerName = "";
    private int resultIndex = 0;
    private long startTime = 0;
    private long seed = 0;

    private SurpriseWheelOverlay() {}

    public static SurpriseWheelOverlay getInstance() {
        if (instance == null) {
            instance = new SurpriseWheelOverlay();
        }
        return instance;
    }

    /**
     * Startet die Animation
     */
    public void startAnimation(String viewerName, int resultIndex, long seed) {
        this.isBossRoll = false;
        this.viewerName = viewerName;
        this.resultIndex = resultIndex;
        this.seed = seed;
        this.startTime = System.currentTimeMillis();
        this.active = true;
    }

    /**
     * Startet die Boss-Auswahl-Animation (Wave 5) - selbes Overlay, eigener Datensatz/Header.
     */
    public void startBossAnimation(int resultIndex, long seed) {
        this.isBossRoll = true;
        this.viewerName = "";
        this.resultIndex = resultIndex;
        this.seed = seed;
        this.startTime = System.currentTimeMillis();
        this.active = true;
    }

    private String[] activeNames() { return isBossRoll ? BOSS_NAMES : EVENT_NAMES; }
    private String[] activeIcons() { return isBossRoll ? BOSS_ICONS : EVENT_ICONS; }
    private int[] activeColors() { return isBossRoll ? BOSS_COLORS : EVENT_COLORS; }
    private int activeCount() { return isBossRoll ? BOSS_COUNT : EVENT_COUNT; }

    /**
     * Rendert das Overlay
     */
    public void render(DrawContext context, float tickDelta) {
        if (!active) return;

        long elapsed = System.currentTimeMillis() - startTime;

        // Prüfe ob Animation abgelaufen
        if (elapsed > SPIN_DURATION_MS + RESULT_DURATION_MS) {
            active = false;
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;
        int screenWidth = client.getWindow().getScaledWidth();
        int screenHeight = client.getWindow().getScaledHeight();

        // Position: Mitte des Bildschirms
        int panelX = (screenWidth - PANEL_WIDTH) / 2;
        int panelY = (screenHeight - PANEL_HEIGHT) / 2 - 50; // Etwas höher

        // Zeichne Hintergrund
        context.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + PANEL_HEIGHT, BG_COLOR);

        // Zeichne Border (pulsierend während Spin)
        int borderAlpha = 0xFF;
        if (elapsed < SPIN_DURATION_MS) {
            borderAlpha = 0xAA + (int)(Math.sin(elapsed / 100.0) * 0x55);
        }
        int borderColor = (borderAlpha << 24) | (BORDER_COLOR & 0x00FFFFFF);
        drawBorder(context, panelX, panelY, PANEL_WIDTH, PANEL_HEIGHT, borderColor, 2);

        // Header
        String header = isBossRoll ? "\u26A1 BOSS ERSCHEINT \u26A1" : "\u2728 ÜBERRASCHUNG \u2728";
        int headerWidth = textRenderer.getWidth(header);
        context.drawText(textRenderer, header, panelX + (PANEL_WIDTH - headerWidth) / 2, panelY + PADDING, BORDER_COLOR, false);

        // Viewer-Name (nur bei Surprise-Events, Boss-Auswahl hat keinen Auslöser-Viewer)
        if (!isBossRoll) {
            String byText = "von " + viewerName;
            int byWidth = textRenderer.getWidth(byText);
            context.drawText(textRenderer, byText, panelX + (PANEL_WIDTH - byWidth) / 2, panelY + PADDING + 12, 0xFF888888, false);
        }

        // Spinner-Bereich
        int spinnerY = panelY + 40;
        int spinnerHeight = 50;

        if (elapsed < SPIN_DURATION_MS) {
            // Spinning-Phase
            renderSpinner(context, textRenderer, panelX, spinnerY, elapsed);
        } else {
            // Ergebnis-Phase
            renderResult(context, textRenderer, panelX, spinnerY, elapsed - SPIN_DURATION_MS);
        }
    }

    /**
     * Rendert den Spinner während der Drehung
     */
    private void renderSpinner(DrawContext context, TextRenderer textRenderer, int panelX, int y, long elapsed) {
        Random spinRandom = new Random(seed);

        // Berechne welches Element angezeigt wird (basierend auf Zeit)
        // Startet schnell, wird langsamer
        double progress = elapsed / (double) SPIN_DURATION_MS;
        double easeOut = 1.0 - Math.pow(1.0 - progress, 3); // Cubic ease-out

        // Gesamte Rotationen + finale Position
        int count = activeCount();
        int totalSpins = 5 + spinRandom.nextInt(3); // 5-7 volle Rotationen
        double totalProgress = (totalSpins * count) + resultIndex + (spinRandom.nextDouble() * 0.3);
        int currentIndex = (int) (totalProgress * easeOut) % count;

        // Zeige aktuelles Element
        String icon = activeIcons()[currentIndex];
        String name = activeNames()[currentIndex];
        int color = activeColors()[currentIndex];

        // Flicker-Effekt
        if ((elapsed / 50) % 2 == 0 && progress < 0.8) {
            color = (color & 0x00FFFFFF) | 0xAA000000;
        }

        // Icon (groß)
        int iconX = panelX + (PANEL_WIDTH - textRenderer.getWidth(icon)) / 2;
        context.drawText(textRenderer, icon, iconX, y + 10, color, true);

        // Name
        int nameWidth = textRenderer.getWidth(name);
        context.drawText(textRenderer, name, panelX + (PANEL_WIDTH - nameWidth) / 2, y + 30, color, false);

        // Indikator-Pfeile
        context.drawText(textRenderer, "\u25B6", panelX + PADDING, y + 20, BORDER_COLOR, false);  // ▶
        context.drawText(textRenderer, "\u25C0", panelX + PANEL_WIDTH - PADDING - 8, y + 20, BORDER_COLOR, false);  // ◀
    }

    /**
     * Rendert das finale Ergebnis
     */
    private void renderResult(DrawContext context, TextRenderer textRenderer, int panelX, int y, long elapsed) {
        String icon = activeIcons()[resultIndex];
        String name = activeNames()[resultIndex];
        int color = activeColors()[resultIndex];

        // Pulsierender Effekt
        double pulse = 1.0 + Math.sin(elapsed / 150.0) * 0.2;
        int alpha = (int) (255 * pulse);
        alpha = Math.min(255, Math.max(200, alpha));
        color = (alpha << 24) | (color & 0x00FFFFFF);

        // Icon (groß)
        int iconX = panelX + (PANEL_WIDTH - textRenderer.getWidth(icon)) / 2;
        context.drawText(textRenderer, icon, iconX, y + 10, color, true);

        // Name (groß)
        int nameWidth = textRenderer.getWidth(name);
        context.drawText(textRenderer, name, panelX + (PANEL_WIDTH - nameWidth) / 2, y + 30, color, true);
    }

    /**
     * Zeichnet einen Border
     */
    private void drawBorder(DrawContext context, int x, int y, int width, int height, int color, int thickness) {
        // Oben
        context.fill(x, y, x + width, y + thickness, color);
        // Unten
        context.fill(x, y + height - thickness, x + width, y + height, color);
        // Links
        context.fill(x, y, x + thickness, y + height, color);
        // Rechts
        context.fill(x + width - thickness, y, x + width, y + height, color);
    }

    /**
     * Prüft ob Animation aktiv ist
     */
    public boolean isActive() {
        return active;
    }
}
