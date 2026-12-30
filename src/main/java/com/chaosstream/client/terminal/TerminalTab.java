package com.chaosstream.client.terminal;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/** Inhalt eines Tabs im Village Terminal; der Zustand lebt so lange wie der Screen. */
public abstract class TerminalTab extends TerminalDraw {
    protected final TerminalData data;
    protected MinecraftClient client;
    protected TextRenderer textRenderer;
    private long openTime;

    TerminalTab(TerminalData data) {
        this.data = data;
    }

    /** Aus {@code Screen.init()}. */
    public void attach(MinecraftClient client, TextRenderer textRenderer, long openTime) {
        this.client = client;
        this.textRenderer = textRenderer;
        this.openTime = openTime;
    }

    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                       int mouseX, int mouseY, float delta) {
    }

    /** @return true, wenn der Klick verarbeitet wurde */
    public boolean mouseClicked(double mouseX, double mouseY) {
        return false;
    }

    public boolean mouseScrolled(double amount) {
        return false;
    }

    /** Jeden Frame, solange der Tab offen ist: Daten im Intervall neu anfordern. */
    public void refresh(long now) {
    }

    public void renderTooltip(DrawContext context, int mouseX, int mouseY, int width, int height) {
    }

    /** Decrypt-Animation seit dem Öffnen; der Fortschrittswert wird nicht gebraucht. */
    protected String decrypt(String text, float progress, int delayMs) {
        return TerminalDraw.decrypt(text, openTime, delayMs);
    }
}
