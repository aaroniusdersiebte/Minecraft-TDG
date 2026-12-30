package com.chaosstream.client.terminal;

import net.minecraft.client.gui.DrawContext;

/** COMMANDS-Tab: Command-Liste und Follower-Zeile. */
public final class CommandsTab extends TerminalTab {
    public CommandsTab(TerminalData data) {
        super(data);
    }

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        renderCommandsTab(context, panelLeft, contentY, decryptProgress, mouseX, mouseY, delta);
    }

    private void renderCommandsTab(DrawContext context, int panelLeft, int contentY, float decryptProgress, int mouseX, int mouseY, float delta) {
        int boxX = panelLeft + PADDING;

        context.drawText(textRenderer, decrypt("CHAOS COMMANDS", decryptProgress, 100), boxX, contentY, TEXT_COLOR, false);

        if (data.commandListWidget != null) {
            data.commandListWidget.render(context, mouseX, mouseY, delta);
        }

        context.drawText(textRenderer, decrypt("FOLLOWER (Viewer-Name):", decryptProgress, 150), boxX, data.commandsFooterY, LABEL_COLOR, false);
    }
}
