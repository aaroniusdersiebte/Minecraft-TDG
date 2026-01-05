package com.chaosstream.client.widget;

import com.chaosstream.network.EconomyDataPacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.AlwaysSelectedEntryListWidget;

import java.util.List;
import java.util.UUID;

/**
 * Scrollbare NPC-Liste für das Command Center
 * Zeigt alle Worker-NPCs mit interaktiven Elementen
 */
@Environment(EnvType.CLIENT)
public class NPCListWidget extends AlwaysSelectedEntryListWidget<NPCListEntry> {
    private final MinecraftClient client;
    private UUID playerUUID;
    private int followerCount = 0;

    // Referenz auf den hovered Entry für Tooltip
    private NPCListEntry hoveredEntry = null;

    public NPCListWidget(MinecraftClient client, int width, int height, int top, int bottom, int itemHeight) {
        super(client, width, height, top, bottom, itemHeight);
        this.client = client;
        this.playerUUID = client.player != null ? client.player.getUuid() : null;

        // Scroll-Einstellungen
        this.setRenderBackground(false);
        this.setRenderHorizontalShadows(false);
    }

    /**
     * Aktualisiert die Liste mit neuen Worker-Daten
     */
    public void updateEntries(List<EconomyDataPacket.WorkerData> workers) {
        this.clearEntries();
        this.followerCount = 0;

        if (workers == null) return;

        for (EconomyDataPacket.WorkerData worker : workers) {
            this.addEntry(new NPCListEntry(this, worker));

            // Zähle Follower des aktuellen Spielers
            if (worker.isFollowing && worker.followingPlayerUUID != null
                && worker.followingPlayerUUID.equals(playerUUID)) {
                followerCount++;
            }
        }
    }

    @Override
    protected int getScrollbarPositionX() {
        return this.right - 6;
    }

    @Override
    public int getRowWidth() {
        return this.width - 12;
    }

    /**
     * Gibt die Anzahl der eigenen Follower zurück
     */
    public int getFollowerCount() {
        return followerCount;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Finde hovered entry für Tooltip
        hoveredEntry = null;

        super.render(context, mouseX, mouseY, delta);

        // Prüfe ob Maus über einem Entry ist
        if (this.isMouseOver(mouseX, mouseY)) {
            NPCListEntry entry = this.getEntryAtPosition(mouseX, mouseY);
            if (entry != null) {
                hoveredEntry = entry;
            }
        }
    }

    /**
     * Gibt den aktuell gehoverten Entry zurück (für Tooltip-Rendering)
     */
    public NPCListEntry getHoveredEntry() {
        return hoveredEntry;
    }

    @Override
    protected void renderBackground(DrawContext context) {
        // Kein Standard-Hintergrund
    }

    @Override
    protected void renderList(DrawContext context, int mouseX, int mouseY, float delta) {
        // Scissor für Clipping
        context.enableScissor(this.left, this.top, this.right, this.bottom);
        super.renderList(context, mouseX, mouseY, delta);
        context.disableScissor();
    }

    /**
     * Scrollbar-Rendering
     */
    @Override
    protected void drawSelectionHighlight(DrawContext context, int y, int entryWidth, int entryHeight,
                                          int borderColor, int fillColor) {
        // Kein Selection-Highlight (wir haben unsere eigene Hover-Logik)
    }

    /**
     * Gibt die linke Position einer Zeile zurück
     */
    public int getRowLeft() {
        return this.left + (this.width - this.getRowWidth()) / 2;
    }

    /**
     * Aktualisiert die Spieler-UUID (falls sich der Spieler ändert)
     */
    public void refreshPlayerUUID() {
        this.playerUUID = client.player != null ? client.player.getUuid() : null;
    }
}
