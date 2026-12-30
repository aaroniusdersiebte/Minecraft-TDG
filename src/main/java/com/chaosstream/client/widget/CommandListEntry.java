package com.chaosstream.client.widget;

import com.chaosstream.client.ChaosCommandRegistry;
import com.chaosstream.client.ChaosCommandRegistry.CommandDef;
import com.chaosstream.client.ClientNetworkHandler;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.AlwaysSelectedEntryListWidget;
import net.minecraft.text.Text;

/**
 * Einzelner Command-Eintrag: Label links, typ-abhängige Steuerelemente rechts
 * (Run-Button / Toggle / Stepper / Cycle-Selector). Custom-gerendert wie
 * NPCListEntry, keine vanilla ButtonWidgets (vermeidet Fokus-/Scroll-Konflikte).
 */
@Environment(EnvType.CLIENT)
public class CommandListEntry extends AlwaysSelectedEntryListWidget.Entry<CommandListEntry> {
    private final CommandListWidget parentList;
    private final CommandDef def;
    private final MinecraftClient client;
    private final TextRenderer textRenderer;

    private static final int ENTRY_HEIGHT = 24;
    private static final int PADDING = 4;
    private static final int BTN_HEIGHT = 16;
    private static final int SMALL_BTN_WIDTH = 16;
    private static final int RUN_BTN_WIDTH = 42;
    private static final int VALUE_WIDTH = 60;
    private static final int TOGGLE_BTN_WIDTH = 60;

    private static final int BG_COLOR = 0xFF0A0A15;
    private static final int BG_HOVER_COLOR = 0xFF151525;
    private static final int BORDER_COLOR = 0xFF3A2A5A;
    private static final int TEXT_COLOR = 0xFF00FF00;
    private static final int TEXT_CYAN = 0xFF00DDDD;
    private static final int ON_COLOR = 0xFF00FF00;
    private static final int OFF_COLOR = 0xFFFF5555;

    // Klick-Bereiche (in render() aktualisiert, für mouseClicked genutzt)
    private int lastX, lastEntryWidth;

    public CommandListEntry(CommandListWidget parentList, CommandDef def) {
        this.parentList = parentList;
        this.def = def;
        this.client = MinecraftClient.getInstance();
        this.textRenderer = client.textRenderer;
    }

    @Override
    public void render(DrawContext context, int index, int y, int x, int entryWidth, int entryHeight,
                       int mouseX, int mouseY, boolean hovered, float tickDelta) {
        this.lastX = x;
        this.lastEntryWidth = entryWidth;

        int bgColor = hovered ? BG_HOVER_COLOR : BG_COLOR;
        context.fill(x, y, x + entryWidth, y + entryHeight - 2, bgColor);
        drawTerminalBorder(context, x, y, entryWidth, entryHeight - 2);

        int textY = y + (entryHeight - 2 - 8) / 2;
        context.drawText(textRenderer, def.label, x + PADDING + 4, textY, TEXT_COLOR, false);

        int controlY = y + (entryHeight - 2 - BTN_HEIGHT) / 2;
        int rightEdge = x + entryWidth - PADDING - 4;

        switch (def.type) {
            case NONE -> renderRunButton(context, rightEdge - RUN_BTN_WIDTH, controlY, mouseX, mouseY);
            case TOGGLE -> renderToggleButton(context, rightEdge - TOGGLE_BTN_WIDTH, controlY, mouseX, mouseY);
            case STEPPER -> {
                int runX = rightEdge - RUN_BTN_WIDTH;
                int plusX = runX - 6 - SMALL_BTN_WIDTH;
                int valueX = plusX - VALUE_WIDTH;
                int minusX = valueX - SMALL_BTN_WIDTH;
                renderSmallButton(context, minusX, controlY, "-", mouseX, mouseY);
                renderValueText(context, valueX, controlY, def.formatValue());
                renderSmallButton(context, plusX, controlY, "+", mouseX, mouseY);
                renderRunButton(context, runX, controlY, mouseX, mouseY);
            }
            case CYCLE -> {
                int runX = rightEdge - RUN_BTN_WIDTH;
                int nextX = runX - 6 - SMALL_BTN_WIDTH;
                int valueX = nextX - VALUE_WIDTH;
                int prevX = valueX - SMALL_BTN_WIDTH;
                renderSmallButton(context, prevX, controlY, "<", mouseX, mouseY);
                renderValueText(context, valueX, controlY, def.cycleValues[def.currentCycleIndex]);
                renderSmallButton(context, nextX, controlY, ">", mouseX, mouseY);
                renderRunButton(context, runX, controlY, mouseX, mouseY);
            }
        }
    }

    private void renderRunButton(DrawContext context, int x, int y, int mouseX, int mouseY) {
        boolean hovered = isOver(mouseX, mouseY, x, y, RUN_BTN_WIDTH, BTN_HEIGHT);
        int bg = hovered ? 0xFF1A2A3A : 0xFF0A1A2A;
        int border = hovered ? TEXT_CYAN : 0xFF006688;
        drawButtonBox(context, x, y, RUN_BTN_WIDTH, bg, border);
        drawCenteredText(context, "[RUN]", x, y, RUN_BTN_WIDTH, TEXT_CYAN);
    }

    private void renderSmallButton(DrawContext context, int x, int y, String symbol, int mouseX, int mouseY) {
        boolean hovered = isOver(mouseX, mouseY, x, y, SMALL_BTN_WIDTH, BTN_HEIGHT);
        int bg = hovered ? 0xFF2A2A3A : 0xFF1A1A2A;
        drawButtonBox(context, x, y, SMALL_BTN_WIDTH, bg, BORDER_COLOR);
        drawCenteredText(context, symbol, x, y, SMALL_BTN_WIDTH, TEXT_COLOR);
    }

    private void renderValueText(DrawContext context, int x, int y, String value) {
        context.fill(x, y, x + VALUE_WIDTH, y + BTN_HEIGHT, 0xFF050510);
        drawCenteredText(context, value, x, y, VALUE_WIDTH, TEXT_CYAN);
    }

    private void renderToggleButton(DrawContext context, int x, int y, int mouseX, int mouseY) {
        boolean enabled = parentList.isToggleEnabled(def.toggleKey);
        boolean hovered = isOver(mouseX, mouseY, x, y, TOGGLE_BTN_WIDTH, BTN_HEIGHT);
        String text = enabled ? "[ON]" : "[OFF]";
        int color = enabled ? ON_COLOR : OFF_COLOR;
        int bg = hovered ? 0xFF1A2A1A : 0xFF0A1A0A;
        drawButtonBox(context, x, y, TOGGLE_BTN_WIDTH, bg, color);
        drawCenteredText(context, text, x, y, TOGGLE_BTN_WIDTH, color);
    }

    private void drawButtonBox(DrawContext context, int x, int y, int width, int bg, int border) {
        context.fill(x, y, x + width, y + BTN_HEIGHT, bg);
        context.fill(x, y, x + width, y + 1, border);
        context.fill(x, y + BTN_HEIGHT - 1, x + width, y + BTN_HEIGHT, border);
        context.fill(x, y, x + 1, y + BTN_HEIGHT, border);
        context.fill(x + width - 1, y, x + width, y + BTN_HEIGHT, border);
    }

    private void drawCenteredText(DrawContext context, String text, int x, int y, int width, int color) {
        int textWidth = textRenderer.getWidth(text);
        int textX = x + (width - textWidth) / 2;
        int textY = y + (BTN_HEIGHT - 8) / 2;
        context.drawText(textRenderer, text, textX, textY, color, false);
    }

    private void drawTerminalBorder(DrawContext context, int x, int y, int width, int height) {
        context.fill(x, y, x + width, y + 1, BORDER_COLOR);
        context.fill(x, y + height - 1, x + width, y + height, BORDER_COLOR);
        context.fill(x, y, x + 1, y + height, BORDER_COLOR);
        context.fill(x + width - 1, y, x + width, y + height, BORDER_COLOR);
    }

    private boolean isOver(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return false;

        int x = lastX;
        int entryWidth = lastEntryWidth;
        int rightEdge = x + entryWidth - PADDING - 4;

        // Die Liste reicht Klicks nur an das aktuell gehoverte Entry weiter,
        // d.h. mouseY liegt bereits innerhalb dieser Zeile - nur X-Bereiche prüfen.
        switch (def.type) {
            case NONE -> {
                int runX = rightEdge - RUN_BTN_WIDTH;
                if (mouseX >= runX && mouseX <= runX + RUN_BTN_WIDTH) {
                    run();
                    return true;
                }
            }
            case TOGGLE -> {
                int btnX = rightEdge - TOGGLE_BTN_WIDTH;
                if (mouseX >= btnX && mouseX <= btnX + TOGGLE_BTN_WIDTH) {
                    boolean currentlyOn = parentList.isToggleEnabled(def.toggleKey);
                    def.currentToggleTargetOn = !currentlyOn;
                    run();
                    return true;
                }
            }
            case STEPPER -> {
                int runX = rightEdge - RUN_BTN_WIDTH;
                int plusX = runX - 6 - SMALL_BTN_WIDTH;
                int valueX = plusX - VALUE_WIDTH;
                int minusX = valueX - SMALL_BTN_WIDTH;

                if (mouseX >= runX && mouseX <= runX + RUN_BTN_WIDTH) {
                    run();
                    return true;
                } else if (mouseX >= plusX && mouseX <= plusX + SMALL_BTN_WIDTH) {
                    def.stepUp();
                    return true;
                } else if (mouseX >= minusX && mouseX <= minusX + SMALL_BTN_WIDTH) {
                    def.stepDown();
                    return true;
                }
            }
            case CYCLE -> {
                int runX = rightEdge - RUN_BTN_WIDTH;
                int nextX = runX - 6 - SMALL_BTN_WIDTH;
                int valueX = nextX - VALUE_WIDTH;
                int prevX = valueX - SMALL_BTN_WIDTH;

                if (mouseX >= runX && mouseX <= runX + RUN_BTN_WIDTH) {
                    run();
                    return true;
                } else if (mouseX >= nextX && mouseX <= nextX + SMALL_BTN_WIDTH) {
                    def.cycleNext();
                    return true;
                } else if (mouseX >= prevX && mouseX <= prevX + SMALL_BTN_WIDTH) {
                    // Rückwärts zykeln: (n-1) Mal vorwärts, günstig genug für kleine Listen
                    for (int i = 1; i < def.cycleValues.length; i++) def.cycleNext();
                    return true;
                }
            }
        }

        return false;
    }

    private void run() {
        ClientNetworkHandler.sendExecuteCommand(def.buildArgsString());
    }

    @Override
    public Text getNarration() {
        return Text.literal(def.label);
    }

    public static int getEntryHeight() {
        return ENTRY_HEIGHT;
    }
}
