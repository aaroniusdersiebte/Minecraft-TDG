package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/**
 * HUD-Overlay für die Chaos "Terminal List"
 * Zeigt Faktoren mit Terminal-Decrypt-Animation während der Chaos-Check-Animation
 */
@Environment(EnvType.CLIENT)
public class ChaosListOverlay {
    private static ChaosListOverlay instance;

    // Einträge in der Liste
    private final List<ChaosFactorEntry> entries = new ArrayList<>();

    // State
    private boolean visible = false;
    private boolean showIntro = false;  // Zeigt Intro-Animation (Liste ohne Einträge)
    private long introStartTime = 0;     // Wann die Intro-Animation gestartet wurde
    private int runningTotal = 0;
    private boolean showFinal = false;

    // Running Total Animation
    private int displayedTotal = 0;       // Aktuell angezeigte Zahl (für Counter-Animation)
    private long totalUpdateTime = 0;     // Wann wurde das Total zuletzt geändert
    private boolean totalDecrypting = false;

    // Animation Settings
    private static final long ENTRY_ANIMATION_MS = 300;   // Slide-In Dauer
    private static final long FADE_OUT_DELAY_MS = 5000;   // Nach Finale ausblenden
    private static final long TOTAL_DECRYPT_MS = 600;     // Decrypt-Zeit für Total
    private static final long ENCRYPT_OUT_DURATION_MS = 1500; // Alles encrypten vor Ausblenden
    private long finaleTime = 0;

    // Layout Constants
    private static final int PANEL_WIDTH = 240;
    private static final int ENTRY_HEIGHT = 16;
    private static final int PADDING = 10;
    private static final int HEADER_HEIGHT = 28;
    private static final int FOOTER_HEIGHT = 24;

    // Terminal-Style Colors
    private static final int BG_COLOR = 0xE8101010;        // Fast schwarzer Hintergrund
    private static final int HEADER_COLOR = 0xFF1A0A2E;    // Dunkellila Header
    private static final int BORDER_COLOR = 0xFF4A1A7A;    // Lila Rand
    private static final int SCANLINE_COLOR = 0x10FFFFFF;  // Subtile Scanlines
    private static final int TEXT_COLOR = 0xFF00FF00;      // Terminal-Grün
    private static final int TEXT_DIM = 0xFF008800;        // Gedimmtes Grün
    private static final int HIGHLIGHT_BG = 0x40FFAA00;    // Gold-Highlight Hintergrund
    private static final int HIGHLIGHT_BORDER = 0xFFFFAA00; // Gold-Highlight Rand
    private static final int ROLLING_COLOR = 0xFFFFAA00;   // Gold für Rolling
    private static final int POINTS_POSITIVE = 0xFF00FF00; // Grün für positive
    private static final int POINTS_NEGATIVE = 0xFFFF3333; // Rot für negative
    private static final int DICE_ADD = 0xFF00FF00;        // Grün [+]
    private static final int DICE_SUB = 0xFFFF3333;        // Rot [-]
    private static final int DICE_MULT = 0xFFFFAA00;       // Gold [x/÷]
    private static final int TOTAL_COLOR = 0xFFFF00FF;     // Magenta für Total
    private static final int DECRYPT_COLOR = 0xFF00AAFF;   // Cyan für Decrypt-Effekt

    // Glitch-Zeichen für Total-Animation
    private static final String GLITCH_CHARS = "!@#$%^&*0123456789";

    /**
     * Singleton-Instanz
     */
    public static ChaosListOverlay getInstance() {
        if (instance == null) {
            instance = new ChaosListOverlay();
        }
        return instance;
    }

    /**
     * Setzt die Liste zurück (bei neuer Animation)
     * Startet auch die Intro-Animation
     */
    public void reset() {
        entries.clear();
        runningTotal = 0;
        displayedTotal = 0;
        visible = true;
        showIntro = true;
        introStartTime = System.currentTimeMillis();
        showFinal = false;
        finaleTime = 0;
        totalDecrypting = false;
    }

    /**
     * Fügt einen neuen Eintrag hinzu (normaler Faktor)
     */
    public void addEntry(String factorName, String factorValue, int points, String diceSymbol) {
        showIntro = false;  // Intro beenden wenn erster Eintrag kommt

        // Wenn bereits ein Rolling-Eintrag für diesen Faktor existiert, aktualisiere ihn
        ChaosFactorEntry rollingEntry = findRollingEntry(factorName);
        if (rollingEntry != null) {
            rollingEntry.setResult(points, diceSymbol);
        } else {
            entries.add(new ChaosFactorEntry(factorName, factorValue, points, diceSymbol));
        }
        visible = true;
    }

    /**
     * Fügt einen Rolling-Eintrag hinzu (Würfel-Animation aktiv)
     */
    public void addRollingEntry(String factorName, String factorValue, int basePoints) {
        showIntro = false;  // Intro beenden wenn erster Eintrag kommt

        // Entferne vorherige Highlights
        for (ChaosFactorEntry entry : entries) {
            entry.setHighlighted(false);
        }
        entries.add(new ChaosFactorEntry(factorName, factorValue, basePoints, true));
        visible = true;
    }

    /**
     * Findet einen Rolling-Eintrag nach Faktor-Namen
     */
    private ChaosFactorEntry findRollingEntry(String factorName) {
        for (ChaosFactorEntry entry : entries) {
            if (entry.isRolling() && entry.factorName.equals(factorName)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Aktualisiert den Running Total (mit Decrypt-Animation)
     */
    public void setRunningTotal(int total) {
        if (this.runningTotal != total) {
            this.totalUpdateTime = System.currentTimeMillis();
            this.totalDecrypting = true;
        }
        this.runningTotal = total;
    }

    /**
     * Markiert als Finale (zeigt Total prominent)
     */
    public void showFinale(int finalTotal) {
        this.runningTotal = finalTotal;
        this.showFinal = true;
        this.finaleTime = System.currentTimeMillis();
        this.totalUpdateTime = System.currentTimeMillis();
        this.totalDecrypting = true;
    }

    /**
     * Versteckt die Liste
     */
    public void hide() {
        visible = false;
    }

    /**
     * Hauptrender-Methode
     */
    public void render(DrawContext context, float tickDelta) {
        // Sichtbar wenn: visible UND (Intro-Phase ODER Einträge vorhanden)
        if (!visible || (!showIntro && entries.isEmpty())) {
            return;
        }

        float encryptProgress = 0.0f;

        // Nach Finale: Auto-Ausblenden nach Delay
        if (showFinal && finaleTime > 0) {
            long elapsed = System.currentTimeMillis() - finaleTime;
            
            // Phase vor dem Ausblenden: Alles encrypten
            long remaining = FADE_OUT_DELAY_MS - elapsed;
            if (remaining < ENCRYPT_OUT_DURATION_MS) {
                 encryptProgress = 1.0f - Math.max(0, (float) remaining / ENCRYPT_OUT_DURATION_MS);
            }
            
            if (elapsed > FADE_OUT_DELAY_MS) {
                visible = false;
                return;
            }
        }

        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;
        int screenWidth = client.getWindow().getScaledWidth();

        // Panel-Dimensionen berechnen
        int introLines = showIntro ? 3 : 0;  // Platz für Intro-Text
        int contentHeight = Math.max(entries.size(), introLines) * ENTRY_HEIGHT;
        int panelHeight = HEADER_HEIGHT + contentHeight + FOOTER_HEIGHT + PADDING * 2;

        // Position: Rechts oben (mit Abstand)
        int panelX = screenWidth - PANEL_WIDTH - 10;
        int panelY = 50;

        // Hintergrund zeichnen
        context.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + panelHeight, BG_COLOR);

        // Scanlines-Effekt (subtil)
        for (int y = panelY; y < panelY + panelHeight; y += 2) {
            context.fill(panelX, y, panelX + PANEL_WIDTH, y + 1, SCANLINE_COLOR);
        }

        // Rand (Terminal-Style doppelt)
        drawTerminalBorder(context, panelX, panelY, PANEL_WIDTH, panelHeight);

        // Header
        context.fill(panelX + 3, panelY + 3, panelX + PANEL_WIDTH - 3, panelY + HEADER_HEIGHT, HEADER_COLOR);
        String header = applyEncryption("> CHAOS_CHECK.exe", encryptProgress);
        context.drawText(textRenderer, header, panelX + PADDING, panelY + 10, TEXT_COLOR, false);

        // Blinkender Cursor nach Header
        if ((System.currentTimeMillis() / 500) % 2 == 0) {
            int cursorX = panelX + PADDING + textRenderer.getWidth(header);
            context.drawText(textRenderer, "_", cursorX, panelY + 10, TEXT_COLOR, false);
        }

        // Einträge zeichnen
        int entryY = panelY + HEADER_HEIGHT + PADDING;

        // Intro-Animation (wenn keine Einträge vorhanden)
        if (showIntro && entries.isEmpty()) {
            renderIntro(context, textRenderer, panelX, entryY);
            entryY += 3 * ENTRY_HEIGHT;  // Platz für 3 Intro-Zeilen
        } else {
            // Normale Einträge
            for (int i = 0; i < entries.size(); i++) {
                ChaosFactorEntry entry = entries.get(i);
                float animProgress = entry.getAnimationProgress(ENTRY_ANIMATION_MS);

                // Slide-In Animation (von rechts)
                int slideOffset = (int) ((1.0f - animProgress) * 50);
                float alpha = animProgress;

                if (alpha > 0.1f) {
                    renderEntry(context, textRenderer, entry, panelX + slideOffset, entryY, panelX, alpha, encryptProgress);
                }
                entryY += ENTRY_HEIGHT;
            }
        }

        // Trennlinie vor Total
        int separatorY = entryY + 4;
        context.fill(panelX + PADDING, separatorY, panelX + PANEL_WIDTH - PADDING, separatorY + 1, BORDER_COLOR);
        context.fill(panelX + PADDING, separatorY + 2, panelX + PANEL_WIDTH - PADDING, separatorY + 3, BORDER_COLOR);

        // Footer mit Total
        int footerY = separatorY + 8;
        renderTotal(context, textRenderer, panelX, footerY, encryptProgress);
    }

    /**
     * Zeichnet Terminal-Style Rand
     */
    private void drawTerminalBorder(DrawContext context, int x, int y, int width, int height) {
        // Äußerer Rand
        context.fill(x, y, x + width, y + 2, BORDER_COLOR);
        context.fill(x, y + height - 2, x + width, y + height, BORDER_COLOR);
        context.fill(x, y, x + 2, y + height, BORDER_COLOR);
        context.fill(x + width - 2, y, x + width, y + height, BORDER_COLOR);

        // Innerer Rand (subtiler)
        int innerColor = 0x80301050;
        context.fill(x + 2, y + 2, x + width - 2, y + 3, innerColor);
        context.fill(x + 2, y + height - 3, x + width - 2, y + height - 2, innerColor);
        context.fill(x + 2, y + 2, x + 3, y + height - 2, innerColor);
        context.fill(x + width - 3, y + 2, x + width - 2, y + height - 2, innerColor);
    }

    /**
     * Rendert einen einzelnen Eintrag
     */
    private void renderEntry(DrawContext context, TextRenderer textRenderer,
                             ChaosFactorEntry entry, int x, int y, int panelX, float alpha, float encryptProgress) {
        int textAlpha = (int) (alpha * 255) << 24;

        // Highlight-Hintergrund für aktive Zeile
        if (entry.isHighlighted()) {
            context.fill(panelX + 3, y - 1, panelX + PANEL_WIDTH - 3, y + ENTRY_HEIGHT - 3, HIGHLIGHT_BG);
            // Highlight-Rand links
            context.fill(panelX + 3, y - 1, panelX + 5, y + ENTRY_HEIGHT - 3, HIGHLIGHT_BORDER);
        }

        // Faktor-Name (decrypted oder encrypted bei FadeOut)
        String decryptedName = applyEncryption(entry.getDecryptedName(), encryptProgress);
        int nameColor = entry.isHighlighted() ? ROLLING_COLOR : (entry.isDecrypting() || encryptProgress > 0 ? DECRYPT_COLOR : TEXT_COLOR);
        context.drawText(textRenderer, decryptedName, x + PADDING, y, nameColor | textAlpha, false);

        // Faktor-Wert in Klammern
        String decryptedValue = entry.getDecryptedValue();
        if (!decryptedValue.isEmpty()) {
            String valueStr = " (" + applyEncryption(decryptedValue, encryptProgress) + ")";
            int valueX = x + PADDING + textRenderer.getWidth(decryptedName);
            int valueColor = entry.isDecrypting() || encryptProgress > 0 ? DECRYPT_COLOR : TEXT_DIM;
            context.drawText(textRenderer, valueStr, valueX, y, valueColor | textAlpha, false);
        }

        // Rechte Seite: Würfel-Symbol und Punkte
        int rightX = x + PANEL_WIDTH - PADDING;

        // Würfel-Symbol (animiert wenn Rolling)
        if (entry.hasDice()) {
            String currentSymbol = entry.getCurrentDiceSymbol();
            String diceStr = "[" + applyEncryption(currentSymbol, encryptProgress) + "]";
            int diceColor;
            if (entry.isRolling()) {
                // Pulsierendes Gold während Rolling
                int pulse = (int) (Math.sin(System.currentTimeMillis() / 100.0) * 40 + 215);
                diceColor = 0xFF000000 | (pulse << 16) | (pulse * 2 / 3 << 8);
            } else {
                diceColor = getDiceColor(currentSymbol);
                if (encryptProgress > 0) diceColor = DECRYPT_COLOR;
            }
            int diceWidth = textRenderer.getWidth(diceStr);
            rightX -= diceWidth + 4;
            context.drawText(textRenderer, diceStr, rightX, y, diceColor | textAlpha, false);
            rightX -= 4;
        }

        // Punkte
        String pointsStr = applyEncryption(entry.getDecryptedPoints(), encryptProgress);
        int pointsColor;
        if (entry.isRolling()) {
            // Flackernde Fragezeichen
            int flicker = (int) (Math.sin(System.currentTimeMillis() / 80.0) * 50 + 205);
            pointsColor = 0xFF000000 | (flicker << 16) | (flicker * 2 / 3 << 8);
        } else if (entry.isDecrypting() || encryptProgress > 0) {
            pointsColor = DECRYPT_COLOR;
        } else {
            pointsColor = entry.getPoints() >= 0 ? POINTS_POSITIVE : POINTS_NEGATIVE;
        }
        int pointsWidth = textRenderer.getWidth(pointsStr);
        context.drawText(textRenderer, pointsStr, rightX - pointsWidth, y, pointsColor | textAlpha, false);
    }

    /**
     * Rendert die Intro-Animation (während Liste noch leer ist)
     */
    private void renderIntro(DrawContext context, TextRenderer textRenderer, int panelX, int y) {
        long elapsed = System.currentTimeMillis() - introStartTime;

        // Zeile 1: "Initializing..."
        String line1 = decryptIntroText("Initializing...", elapsed, 0);
        context.drawText(textRenderer, line1, panelX + PADDING, y, DECRYPT_COLOR, false);

        // Zeile 2: "Loading stream data..."
        String line2 = decryptIntroText("Loading stream data...", elapsed, 400);
        context.drawText(textRenderer, line2, panelX + PADDING, y + ENTRY_HEIGHT, DECRYPT_COLOR, false);

        // Zeile 3: "Calculating factors..."
        String line3 = decryptIntroText("Calculating factors...", elapsed, 800);
        context.drawText(textRenderer, line3, panelX + PADDING, y + 2 * ENTRY_HEIGHT, DECRYPT_COLOR, false);

        // Blinkende Punkte am Ende der letzten aktiven Zeile
        int activeLineIndex = Math.min((int) (elapsed / 400), 2);
        int dotCount = (int) ((System.currentTimeMillis() / 300) % 4);
        String dots = ".".repeat(dotCount);

        String[] lines = {line1, line2, line3};
        if (activeLineIndex < 3) {
            int lineWidth = textRenderer.getWidth(lines[activeLineIndex]);
            int dotY = y + activeLineIndex * ENTRY_HEIGHT;
            context.drawText(textRenderer, dots, panelX + PADDING + lineWidth, dotY, TEXT_COLOR, false);
        }
    }

    /**
     * Decrypt-Effekt für Intro-Text mit Verzögerung
     */
    private String decryptIntroText(String text, long elapsed, long delay) {
        if (elapsed < delay) {
            // Noch nicht gestartet - zeige nur Glitch
            return generateGlitchText(text.length());
        }

        long textElapsed = elapsed - delay;
        float progress = Math.min(1.0f, (float) textElapsed / 600);  // 600ms zum Decrypten

        if (progress >= 1.0f) {
            return text;
        }

        int revealedChars = (int) (text.length() * progress);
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
     * Generiert zufälligen Glitch-Text
     */
    private String generateGlitchText(int length) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < length; i++) {
            int charIndex = (int) ((System.currentTimeMillis() / 50 + i * 3) % GLITCH_CHARS.length());
            result.append(GLITCH_CHARS.charAt(charIndex));
        }
        return result.toString();
    }
    
    /**
     * Wendet Encryption-Effekt basierend auf Progress an (1.0 = voll encrypted)
     */
    private String applyEncryption(String text, float progress) {
        if (progress <= 0.0f) return text;
        if (text == null) return "";
        
        StringBuilder result = new StringBuilder();
        int encryptedChars = (int) (text.length() * progress);
        
        // Zufälligen Startpunkt für Encryption, aber konsistent pro Frame
        int offset = (int) ((System.currentTimeMillis() / 100) % text.length());
        
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                result.append(c);
                continue;
            }
            
            // Entscheiden ob dieses Zeichen encrypted wird
            // Wir nutzen eine Pseudo-Random Logik damit es flackert
            boolean shouldEncrypt = false;
            
            if (progress >= 1.0f) {
                shouldEncrypt = true;
            } else {
                // Bei teilweisem Progress zufällig verteilen
                int r = (i + offset) * 17 % 100;
                if (r < progress * 100) {
                    shouldEncrypt = true;
                }
            }
            
            if (shouldEncrypt) {
                int charIndex = (int) ((System.currentTimeMillis() / 50 + i * 3) % GLITCH_CHARS.length());
                result.append(GLITCH_CHARS.charAt(charIndex));
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    /**
     * Rendert das Total mit Decrypt-Animation
     */
    private void renderTotal(DrawContext context, TextRenderer textRenderer, int panelX, int y, float encryptProgress) {
        // Label
        String label = showFinal ? "> TONIGHT'S_CHAOS:" : "> TOTAL:";
        label = applyEncryption(label, encryptProgress);
        int labelColor = showFinal ? TOTAL_COLOR : TEXT_COLOR;
        if (encryptProgress > 0) labelColor = DECRYPT_COLOR;
        
        context.drawText(textRenderer, label, panelX + PADDING, y, labelColor, false);

        // Wert (mit Decrypt-Animation)
        String valueStr;
        int valueColor;

        if (totalDecrypting) {
            long elapsed = System.currentTimeMillis() - totalUpdateTime;
            if (elapsed < TOTAL_DECRYPT_MS) {
                // Decrypt-Animation
                valueStr = decryptNumber(runningTotal, elapsed, TOTAL_DECRYPT_MS);
                valueColor = DECRYPT_COLOR;
            } else {
                // Animation fertig
                totalDecrypting = false;
                displayedTotal = runningTotal;
                valueStr = String.valueOf(runningTotal);
                valueColor = showFinal ? TOTAL_COLOR : TEXT_COLOR;
            }
        } else {
            valueStr = String.valueOf(runningTotal);
            valueColor = showFinal ? TOTAL_COLOR : TEXT_COLOR;
        }
        
        // Apply Fade-Out Encryption
        valueStr = applyEncryption(valueStr, encryptProgress);
        if (encryptProgress > 0) valueColor = DECRYPT_COLOR;

        int valueWidth = textRenderer.getWidth(valueStr);
        int valueX = panelX + PANEL_WIDTH - PADDING - valueWidth;
        context.drawText(textRenderer, valueStr, valueX, y, valueColor, false);

        // Blinkender Cursor am Ende (nur bei Final)
        if (showFinal && (System.currentTimeMillis() / 500) % 2 == 0) {
            context.drawText(textRenderer, "_", valueX + valueWidth + 2, y, TOTAL_COLOR, false);
        }
    }

    /**
     * Erzeugt Decrypt-Effekt für eine Zahl
     */
    private String decryptNumber(int targetNumber, long elapsed, long duration) {
        String target = String.valueOf(targetNumber);
        float progress = (float) elapsed / duration;
        int revealedChars = (int) (target.length() * progress);

        StringBuilder result = new StringBuilder();
        for (int i = 0; i < target.length(); i++) {
            if (i < revealedChars) {
                result.append(target.charAt(i));
            } else {
                // Zufälliges Zeichen das schnell wechselt
                int charIndex = (int) ((System.currentTimeMillis() / 40 + i * 7) % GLITCH_CHARS.length());
                result.append(GLITCH_CHARS.charAt(charIndex));
            }
        }
        return result.toString();
    }

    /**
     * Gibt die Farbe für ein Würfel-Symbol zurück
     */
    private int getDiceColor(String diceSymbol) {
        if (diceSymbol == null) return TEXT_COLOR;
        return switch (diceSymbol) {
            case "+" -> DICE_ADD;
            case "-" -> DICE_SUB;
            case "x2", "×", "x0.5", "%" -> DICE_MULT;
            default -> TEXT_COLOR;
        };
    }
}