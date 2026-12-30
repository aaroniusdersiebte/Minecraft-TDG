package com.chaosstream.client.widget;

import com.chaosstream.economy.ResourceType;
import com.chaosstream.network.EconomyDataPacket;
import com.chaosstream.npc.NPCClass;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.*;

/**
 * Rendert Tooltips für Ressourcen-Cards beim Hover
 * Zeigt Worker die diese Ressource produzieren
 */
@Environment(EnvType.CLIENT)
public class ResourceTooltipRenderer {

    // Tooltip-Farben
    private static final int BG_COLOR = 0xF0181818;
    private static final int BORDER_COLOR = 0xFF4A90D9;
    private static final int HEADER_COLOR = 0xFFFFD700;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int WORKER_COLOR = 0xFF00CC00;
    private static final int NO_WORKER_COLOR = 0xFFAAAAAA;

    // Tooltip-Größen
    private static final int PADDING = 8;
    private static final int LINE_HEIGHT = 12;

    /**
     * Mapping: ResourceType → Liste von NPCClasses die diese Ressource produzieren
     */
    private static final Map<ResourceType, List<NPCClass>> RESOURCE_PRODUCERS = new EnumMap<>(ResourceType.class);

    static {
        List<NPCClass> gatherers = List.of(NPCClass.GATHERER, NPCClass.MINER, NPCClass.FARMER);
        RESOURCE_PRODUCERS.put(ResourceType.MATERIAL, gatherers);
        RESOURCE_PRODUCERS.put(ResourceType.METAL, List.of(NPCClass.GATHERER, NPCClass.MINER));
        RESOURCE_PRODUCERS.put(ResourceType.FOOD, List.of(NPCClass.GATHERER, NPCClass.FARMER));
        RESOURCE_PRODUCERS.put(ResourceType.AMMO, List.of(NPCClass.CRAFTER, NPCClass.SMITH));
    }

    /**
     * Findet alle Worker die eine bestimmte Ressource produzieren
     */
    public static List<String> getWorkersForResource(ResourceType type, List<EconomyDataPacket.WorkerData> workers) {
        if (workers == null || type == null) return Collections.emptyList();

        List<NPCClass> producerClasses = RESOURCE_PRODUCERS.get(type);
        if (producerClasses == null || producerClasses.isEmpty()) return Collections.emptyList();

        List<String> result = new ArrayList<>();
        for (EconomyDataPacket.WorkerData worker : workers) {
            for (NPCClass npcClass : producerClasses) {
                if (npcClass.getDisplayName().equals(worker.jobClass)) {
                    result.add(worker.name);
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Gibt die Anzahl der Worker für eine Ressource zurück
     */
    public static int getWorkerCountForResource(ResourceType type, List<EconomyDataPacket.WorkerData> workers) {
        return getWorkersForResource(type, workers).size();
    }

    /**
     * Gibt die Aktivitäts-Farbe basierend auf Worker-Count zurück
     */
    public static int getActivityColor(int workerCount) {
        if (workerCount >= 3) return 0xFF00CC00;  // Grün - hohe Aktivität
        if (workerCount >= 1) return 0xFFFFAA00;  // Orange - mittel
        return 0xFF404040;  // Grau - keine Worker
    }

    /**
     * Rendert einen Tooltip für die Ressource
     */
    public static void render(DrawContext context, TextRenderer textRenderer,
                              ResourceType type, List<EconomyDataPacket.WorkerData> workers,
                              int mouseX, int mouseY,
                              int screenWidth, int screenHeight) {
        List<String> workerNames = getWorkersForResource(type, workers);

        // Berechne Tooltip-Größe
        int maxNameWidth = 0;
        for (String name : workerNames) {
            maxNameWidth = Math.max(maxNameWidth, textRenderer.getWidth(name));
        }

        String header = type.getDisplayName() + " Worker";
        int headerWidth = textRenderer.getWidth(header);
        int tooltipWidth = Math.max(headerWidth, maxNameWidth) + PADDING * 2 + 20;
        tooltipWidth = Math.max(tooltipWidth, 120); // Minimum width

        int lineCount = Math.max(workerNames.size(), 1); // Mindestens 1 Zeile für "Keine Worker"
        int tooltipHeight = PADDING * 2 + LINE_HEIGHT + 6 + (lineCount * LINE_HEIGHT);

        // Position berechnen (mit Edge-Detection)
        int tooltipX = mouseX + 12;
        int tooltipY = mouseY - 8;

        if (tooltipX + tooltipWidth > screenWidth - 10) {
            tooltipX = mouseX - tooltipWidth - 12;
        }
        if (tooltipY + tooltipHeight > screenHeight - 10) {
            tooltipY = screenHeight - tooltipHeight - 10;
        }
        if (tooltipY < 10) {
            tooltipY = 10;
        }

        // Hintergrund
        context.fill(tooltipX, tooltipY, tooltipX + tooltipWidth, tooltipY + tooltipHeight, BG_COLOR);

        // Border mit Ressourcen-Farbe
        int borderColor = getResourceBorderColor(type);
        context.fill(tooltipX, tooltipY, tooltipX + tooltipWidth, tooltipY + 1, borderColor);
        context.fill(tooltipX, tooltipY + tooltipHeight - 1, tooltipX + tooltipWidth, tooltipY + tooltipHeight, borderColor);
        context.fill(tooltipX, tooltipY, tooltipX + 1, tooltipY + tooltipHeight, borderColor);
        context.fill(tooltipX + tooltipWidth - 1, tooltipY, tooltipX + tooltipWidth, tooltipY + tooltipHeight, borderColor);

        int contentX = tooltipX + PADDING;
        int contentY = tooltipY + PADDING;

        // Header
        context.drawText(textRenderer, header, contentX, contentY, HEADER_COLOR, true);
        contentY += LINE_HEIGHT;

        // Separator
        context.fill(contentX, contentY, tooltipX + tooltipWidth - PADDING, contentY + 1, 0xFF404040);
        contentY += 6;

        // Worker-Namen
        if (workerNames.isEmpty()) {
            context.drawText(textRenderer, "Keine Worker", contentX, contentY, NO_WORKER_COLOR, false);
        } else {
            for (String name : workerNames) {
                context.drawText(textRenderer, "• " + name, contentX, contentY, WORKER_COLOR, false);
                contentY += LINE_HEIGHT;
            }
        }
    }

    /**
     * Gibt Border-Farbe basierend auf ResourceType zurück
     */
    private static int getResourceBorderColor(ResourceType type) {
        return switch (type) {
            case MATERIAL -> 0xFF808080;
            case METAL -> 0xFFC0C0C0;
            case FOOD -> 0xFF32CD32;
            case AMMO -> 0xFFFFFF00;
        };
    }
}
