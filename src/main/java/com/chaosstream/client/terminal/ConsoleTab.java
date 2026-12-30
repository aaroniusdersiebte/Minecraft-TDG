package com.chaosstream.client.terminal;

import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.network.ChaosCommandStatePacket;
import net.minecraft.client.gui.DrawContext;
import java.util.ArrayList;
import java.util.List;

/** KONSOLE-Tab (MS8): Streamer-Konsole. */
public final class ConsoleTab extends TerminalTab {
    public ConsoleTab(TerminalData data) {
        super(data);
    }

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

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        renderConsoleTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY) {
        return handleConsoleClick(mouseX, mouseY);
    }

    @Override
    public void refresh(long now) {
        if (now - lastConsoleRequestTime >= CONSOLE_REFRESH_INTERVAL_MS) {
            ClientNetworkHandler.requestCommandState();
            lastConsoleRequestTime = now;
        }
    }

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
        if (data.commandState == null) {
            context.drawText(textRenderer, decrypt("Lade Status...", decryptProgress, 100), boxX + 8, y + 6, TEXT_DIM, false);
        } else {
            String chaosText = "CHAOS: " + data.commandState.chaosLevel;
            context.drawText(textRenderer, decrypt(chaosText, decryptProgress, 100), boxX + 8, y + 6, WARNING_COLOR, false);

            String waveText = "WELLE: " + formatWaveState(data.commandState);
            context.drawText(textRenderer, decrypt(waveText, decryptProgress, 150), boxX + 110, y + 6, TEXT_CYAN, false);

            String speedText = data.commandState.speedModeEnabled ? "SPEED: Stufe " + data.commandState.speedLevel + "/7" : "SPEED: aus";
            context.drawText(textRenderer, decrypt(speedText, decryptProgress, 200), boxX + 8, y + 20, LABEL_COLOR, false);

            if (data.commandState.paused) {
                boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
                String pauseText = "|| PAUSE AKTIV ||";
                int pw = textRenderer.getWidth(pauseText);
                context.drawText(textRenderer, pauseText, boxX + boxWidth - pw - 8, y + 6, blink ? NEGATIVE_COLOR : WARNING_COLOR, false);
            }
        }
        y += 40;

        boolean known = data.commandState != null;
        boolean paused = known && data.commandState.paused;

        // --- Schalter ---
        context.drawText(textRenderer, decrypt("SCHALTER", decryptProgress, 200), boxX, y, TEXT_COLOR, false);
        y += 11;
        int gap = 4;
        int w4 = (boxWidth - gap * 3) / 4;
        int h = 18;
        addToggleButton(boxX, y, w4, h, "WELLEN", known && data.commandState.wavesEnabled, "waves", known);
        addToggleButton(boxX + (w4 + gap), y, w4, h, "SPEED", known && data.commandState.speedModeEnabled, "speed", known);
        addToggleButton(boxX + 2 * (w4 + gap), y, w4, h, "AUTODROP", known && data.commandState.autoDropEnabled, "autodrop", known);
        consoleButtons.add(new ConsoleButton(boxX + 3 * (w4 + gap), y, w4, h,
            paused ? "> WEITER" : "|| PAUSE", paused ? "resume" : "pause", false));
        y += h + 8;

        // --- Show-Einstellungen (MO2/MO4/MO5) ---
        int vol = known ? data.commandState.soundVolumePercent : 100;
        String showHeader = "SHOW" + (known ? "  (Mod-Sound " + vol + "%)" : "");
        context.drawText(textRenderer, decrypt(showHeader, decryptProgress, 225), boxX, y, TEXT_COLOR, false);
        y += 11;
        int w5s = (boxWidth - gap * 4) / 5;
        consoleButtons.add(new ConsoleButton(boxX, y, w5s, h, "LEISER", "sound " + Math.max(0, vol - 25), false));
        consoleButtons.add(new ConsoleButton(boxX + (w5s + gap), y, w5s, h, "LAUTER", "sound " + Math.min(100, vol + 25), false));
        boolean portalOn = known && data.commandState.ambientPortalSound;
        consoleButtons.add(new ConsoleButton(boxX + 2 * (w5s + gap), y, w5s, h,
            "PORTAL" + (known ? (portalOn ? ": AN" : ": AUS") : ": ?"), "sound portal " + (portalOn ? "off" : "on"), false));
        String quality = known ? data.commandState.particleQuality : "high";
        String nextQuality = switch (quality) {
            case "high" -> "medium";
            case "medium" -> "low";
            default -> "high";
        };
        String qualityLabel = switch (quality) {
            case "low" -> "FX: NIEDRIG";
            case "medium" -> "FX: MITTEL";
            default -> "FX: HOCH";
        };
        consoleButtons.add(new ConsoleButton(boxX + 3 * (w5s + gap), y, w5s, h,
            known ? qualityLabel : "FX: ?", "particles " + nextQuality, false));
        boolean tickerOn = known && data.commandState.tickerActionbar;
        consoleButtons.add(new ConsoleButton(boxX + 4 * (w5s + gap), y, w5s, h,
            "TICKER" + (known ? (tickerOn ? ": AN" : ": AUS") : ": ?"), "ticker " + (tickerOn ? "off" : "on"), false));
        y += h + 8;

        // --- Chaos ± ---
        context.drawText(textRenderer, decrypt("CHAOS", decryptProgress, 250), boxX, y, TEXT_COLOR, false);
        y += 11;
        int w5 = (boxWidth - gap * 4) / 5;
        consoleButtons.add(new ConsoleButton(boxX, y, w5, h, "-50", "remove 50", false));
        consoleButtons.add(new ConsoleButton(boxX + (w5 + gap), y, w5, h, "-10", "remove 10", false));
        consoleButtons.add(new ConsoleButton(boxX + 2 * (w5 + gap), y, w5, h, "+10", "add 10", false));
        consoleButtons.add(new ConsoleButton(boxX + 3 * (w5 + gap), y, w5, h, "+50", "add 50", false));
        consoleButtons.add(new ConsoleButton(boxX + 4 * (w5 + gap), y, w5, h, "RESET", "reset", true));
        y += h + 8;

        // --- Wellen ---
        context.drawText(textRenderer, decrypt("WELLEN", decryptProgress, 300), boxX, y, TEXT_COLOR, false);
        y += 11;
        int w3 = (boxWidth - gap * 2) / 3;
        consoleButtons.add(new ConsoleButton(boxX, y, w3, h, "Welle starten", "wave", true));
        consoleButtons.add(new ConsoleButton(boxX + (w3 + gap), y, w3, h, "Boss-Welle", "forceboss", true));
        consoleButtons.add(new ConsoleButton(boxX + 2 * (w3 + gap), y, w3, h, "Nacht setzen", "night", true));
        y += h + 8;

        // --- Test-Spawns ---
        context.drawText(textRenderer, decrypt("TEST-SPAWNS (bei dir)", decryptProgress, 350), boxX, y, TEXT_COLOR, false);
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
        context.drawText(textRenderer, hint, boxX, y, hintColor, false);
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
        context.drawText(textRenderer, label, textX, btn.y() + (btn.h() - 8) / 2, color, false);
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
}
