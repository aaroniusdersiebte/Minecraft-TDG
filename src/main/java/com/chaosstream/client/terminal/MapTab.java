package com.chaosstream.client.terminal;

import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.network.MapDataPacket;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.math.BlockPos;
import java.util.UUID;

/** MAP-Tab: Karte und Patrol-Ziele. */
public final class MapTab extends TerminalTab {
    public MapTab(TerminalData data) {
        super(data);
    }

    private UUID selectedPatrolWorker = null;
    private long lastMapRequestTime = 0;
    private static final long MAP_REFRESH_INTERVAL_MS = 500;
    // Geometrie des zuletzt gerenderten Map-Frames (für Klick-Umrechnung Screen -> Welt)
    private int mapBoxX, mapBoxY, mapBoxWidth, mapBoxHeight;
    private double mapScale = 1.0;
    private int mapCenterScreenX, mapCenterScreenY;
    private int mapCoreX, mapCoreZ;

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        renderMapTab(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY) {
        return handleMapClick(mouseX, mouseY);
    }

    @Override
    public void refresh(long now) {
        if (now - lastMapRequestTime >= MAP_REFRESH_INTERVAL_MS) {
            ClientNetworkHandler.requestMapData();
            lastMapRequestTime = now;
        }
    }

    /** init() hat gerade angefragt: nächste Aktualisierung erst nach dem Intervall. */
    public void markRequested() {
        lastMapRequestTime = System.currentTimeMillis();
    }

    private void renderMapTab(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int boxY = contentY;
        int helpHeight = 12;
        int boxHeight = (panelTop + PANEL_HEIGHT - 14) - boxY - helpHeight - 4;

        // Geometrie für Klick-Umrechnung merken
        mapBoxX = boxX;
        mapBoxY = boxY;
        mapBoxWidth = boxWidth;
        mapBoxHeight = boxHeight;
        mapCenterScreenX = boxX + boxWidth / 2;
        mapCenterScreenY = boxY + boxHeight / 2;

        drawBox(context, boxX, boxY, boxWidth, boxHeight);

        if (data.mapData == null || !data.mapData.hasCore) {
            context.drawText(textRenderer, decrypt("Kein Village Core gesetzt", decryptProgress, 100),
                boxX + 8, boxY + 8, TEXT_DIM, false);
            return;
        }

        mapCoreX = data.mapData.corePos.getX();
        mapCoreZ = data.mapData.corePos.getZ();

        // Auto-Zoom: alle Entities sollen ins Quadrat passen (min. 16 Blöcke Radius, max. Skalierung 4px/Block)
        double maxDist = 16.0;
        for (MapDataPacket.PlayerEntry p : data.mapData.players) {
            maxDist = Math.max(maxDist, Math.max(Math.abs(p.pos.getX() - mapCoreX), Math.abs(p.pos.getZ() - mapCoreZ)));
        }
        for (MapDataPacket.NpcEntry n : data.mapData.npcs) {
            maxDist = Math.max(maxDist, Math.max(Math.abs(n.pos.getX() - mapCoreX), Math.abs(n.pos.getZ() - mapCoreZ)));
        }
        int margin = 10;
        double halfSize = Math.min(boxWidth, boxHeight) / 2.0 - margin;
        mapScale = Math.min(4.0, halfSize / maxDist);

        // Core-Marker (Mittelpunkt)
        context.fill(mapCenterScreenX - 3, mapCenterScreenY - 3, mapCenterScreenX + 4, mapCenterScreenY + 4, 0xFFFFD700);
        drawBorder(context, mapCenterScreenX - 4, mapCenterScreenY - 4, 9, 9, 0xFFAA8800);

        // Spieler
        for (MapDataPacket.PlayerEntry p : data.mapData.players) {
            int sx = worldToScreenX(p.pos.getX());
            int sy = worldToScreenZ(p.pos.getZ());
            boolean self = client != null && client.player != null && p.uuid.equals(client.player.getUuid());
            int color = self ? TEXT_CYAN : TEXT_WHITE;
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, color);
            if (isHovering(mouseX, mouseY, sx, sy, 4)) {
                context.drawText(textRenderer, p.name, sx + 6, sy - 4, TEXT_WHITE, true);
            }
        }

        // NPCs
        for (MapDataPacket.NpcEntry n : data.mapData.npcs) {
            int sx = worldToScreenX(n.pos.getX());
            int sy = worldToScreenZ(n.pos.getZ());
            boolean selected = n.workerUUID.equals(selectedPatrolWorker);
            int color = selected ? WARNING_COLOR : POSITIVE_COLOR;
            context.fill(sx - 2, sy - 2, sx + 2, sy + 2, color);
            if (selected) {
                drawBorder(context, sx - 3, sy - 3, 7, 7, WARNING_COLOR);
            }
            if (isHovering(mouseX, mouseY, sx, sy, 4)) {
                String label = n.viewerName + " (" + n.jobClass + ")";
                context.drawText(textRenderer, label, sx + 6, sy - 4, TEXT_WHITE, true);
            }
        }

        // Hilfetext
        String help = selectedPatrolWorker != null
            ? "Ziel anklicken zum Patrouillieren (nochmal NPC klicken = abwaehlen)"
            : "NPC anklicken um Patrol-Ziel zu setzen";
        context.drawText(textRenderer, decrypt(help, decryptProgress, 200),
            boxX + 4, boxY + boxHeight + 2, TEXT_DIM, false);
    }

    private int worldToScreenX(int worldX) {
        return mapCenterScreenX + (int) Math.round((worldX - mapCoreX) * mapScale);
    }

    private int worldToScreenZ(int worldZ) {
        return mapCenterScreenY + (int) Math.round((worldZ - mapCoreZ) * mapScale);
    }

    private boolean isHovering(int mouseX, int mouseY, int sx, int sy, int radius) {
        return Math.abs(mouseX - sx) <= radius && Math.abs(mouseY - sy) <= radius;
    }

    /**
     * Klick-Handling für den MAP-Tab. Gibt true zurück wenn der Klick verarbeitet wurde.
     */
    private boolean handleMapClick(double mouseX, double mouseY) {
        if (data.mapData == null || !data.mapData.hasCore) {
            return false;
        }
        if (mouseX < mapBoxX || mouseX > mapBoxX + mapBoxWidth || mouseY < mapBoxY || mouseY > mapBoxY + mapBoxHeight) {
            return false;
        }

        // Erst prüfen ob ein NPC-Punkt getroffen wurde
        for (MapDataPacket.NpcEntry n : data.mapData.npcs) {
            int sx = worldToScreenX(n.pos.getX());
            int sy = worldToScreenZ(n.pos.getZ());
            if (isHovering((int) mouseX, (int) mouseY, sx, sy, 4)) {
                selectedPatrolWorker = n.workerUUID.equals(selectedPatrolWorker) ? null : n.workerUUID;
                return true;
            }
        }

        // Kein NPC getroffen -> falls einer ausgewählt ist, Ziel setzen
        if (selectedPatrolWorker != null) {
            int worldX = mapCoreX + (int) Math.round((mouseX - mapCenterScreenX) / mapScale);
            int worldZ = mapCoreZ + (int) Math.round((mouseY - mapCenterScreenY) / mapScale);
            BlockPos target = new BlockPos(worldX, data.mapData.corePos.getY(), worldZ);
            ClientNetworkHandler.sendPatrolCommand(selectedPatrolWorker, target);
            selectedPatrolWorker = null;
        }

        return true;
    }
}
