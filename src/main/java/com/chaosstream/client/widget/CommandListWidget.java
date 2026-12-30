package com.chaosstream.client.widget;

import com.chaosstream.client.ChaosCommandRegistry;
import com.chaosstream.network.ChaosCommandStatePacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.AlwaysSelectedEntryListWidget;

/**
 * Scrollbare Liste aller /chaos-Commands für das COMMANDS-Tab im Village Terminal.
 * Analog zu NPCListWidget aufgebaut (gleicher Terminal-Stil).
 */
@Environment(EnvType.CLIENT)
public class CommandListWidget extends AlwaysSelectedEntryListWidget<CommandListEntry> {
    private ChaosCommandStatePacket state = null;

    public CommandListWidget(MinecraftClient client, int width, int height, int top, int bottom, int itemHeight) {
        super(client, width, height, top, bottom, itemHeight);
        this.setRenderBackground(false);
        this.setRenderHorizontalShadows(false);

        for (ChaosCommandRegistry.CommandDef def : ChaosCommandRegistry.COMMANDS) {
            this.addEntry(new CommandListEntry(this, def));
        }
    }

    public void updateState(ChaosCommandStatePacket state) {
        this.state = state;
    }

    public boolean isToggleEnabled(ChaosCommandRegistry.ToggleKey key) {
        if (state == null) return false;
        return switch (key) {
            case WAVES -> state.wavesEnabled;
            case SPEED -> state.speedModeEnabled;
            case AUTODROP -> state.autoDropEnabled;
            case SCOREBOARD -> state.scoreboardEnabled;
        };
    }

    @Override
    protected int getScrollbarPositionX() {
        return this.right - 6;
    }

    @Override
    public int getRowWidth() {
        return this.width - 12;
    }

    public int getRowLeft() {
        return this.left + (this.width - this.getRowWidth()) / 2;
    }

    @Override
    protected void renderBackground(DrawContext context) {
        // Kein Standard-Hintergrund
    }

    @Override
    protected void renderList(DrawContext context, int mouseX, int mouseY, float delta) {
        context.enableScissor(this.left, this.top, this.right, this.bottom);
        super.renderList(context, mouseX, mouseY, delta);
        context.disableScissor();
    }

    @Override
    protected void drawSelectionHighlight(DrawContext context, int y, int entryWidth, int entryHeight,
                                          int borderColor, int fillColor) {
        // Kein Selection-Highlight
    }
}
