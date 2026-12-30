package com.chaosstream.client.terminal;

import com.chaosstream.client.ClientNetworkHandler;
import com.chaosstream.network.ExpeditionDataPacket;
import com.chaosstream.npc.expedition.ExpeditionQuest;
import net.minecraft.client.gui.DrawContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** EXPEDITION-Tab: Freiwillige, Quests, laufende Expeditionen. */
public final class ExpeditionTab extends TerminalTab {
    public ExpeditionTab(TerminalData data) {
        super(data);
    }

    private long lastExpeditionRequestTime = 0;
    private static final long EXPEDITION_REFRESH_INTERVAL_MS = 2000;
    private final Set<UUID> selectedExpeditionVolunteers = new LinkedHashSet<>();
    private ExpeditionQuest selectedExpeditionQuest = null;
    private final List<VolunteerRowRect> volunteerRowRects = new ArrayList<>();
    private final List<QuestCardRect> questCardRects = new ArrayList<>();
    private SendButtonRect sendExpeditionButtonRect = null;

    private record VolunteerRowRect(int x, int y, int w, int h, UUID workerUuid) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record QuestCardRect(int x, int y, int w, int h, ExpeditionQuest quest) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record SendButtonRect(int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    @Override
    public void render(DrawContext context, int panelLeft, int panelTop, int contentY, float decryptProgress,
                int mouseX, int mouseY, float delta) {
        renderExpeditionTab(context, panelLeft, panelTop, contentY, decryptProgress, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY) {
        return handleExpeditionClick(mouseX, mouseY);
    }

    @Override
    public void refresh(long now) {
        if (now - lastExpeditionRequestTime >= EXPEDITION_REFRESH_INTERVAL_MS) {
            ClientNetworkHandler.requestExpeditionData();
            lastExpeditionRequestTime = now;
        }
    }

    public void markRequested() {
        lastExpeditionRequestTime = System.currentTimeMillis();
    }

    /** Nach neuen Server-Daten: Auswahl auf noch vorhandene Freiwillige begrenzen. */
    public void onData(ExpeditionDataPacket packet) {
        if (packet != null) {
            selectedExpeditionVolunteers.removeIf(uuid ->
                packet.volunteers.stream().noneMatch(v -> v.workerUuid.equals(uuid)));
        }
    }

    private void renderExpeditionTab(DrawContext context, int panelLeft, int panelTop, int contentY,
                                      float decryptProgress, int mouseX, int mouseY) {
        int boxX = panelLeft + PADDING;
        int boxWidth = PANEL_WIDTH - PADDING * 2;
        int y = contentY;

        volunteerRowRects.clear();
        questCardRects.clear();
        sendExpeditionButtonRect = null;

        if (data.expeditionData == null) {
            context.drawText(textRenderer, decrypt("Lade Daten...", decryptProgress, 100), boxX, y, TEXT_DIM, false);
            return;
        }

        // Freiwillige
        String volHeader = String.format("FREIWILLIGE (%d ausgewaehlt: %d/3)",
            data.expeditionData.volunteers.size(), selectedExpeditionVolunteers.size());
        context.drawText(textRenderer, decrypt(volHeader, decryptProgress, 100), boxX, y, TEXT_COLOR, false);
        y += 12;

        int rowHeight = 10;
        if (data.expeditionData.volunteers.isEmpty()) {
            context.drawText(textRenderer, decrypt("Keine Freiwilligen (!expedition im Chat)", decryptProgress, 150), boxX + 4, y, TEXT_DIM, false);
            y += rowHeight;
        } else {
            int shown = Math.min(data.expeditionData.volunteers.size(), 6);
            for (int i = 0; i < shown; i++) {
                ExpeditionDataPacket.VolunteerEntry v = data.expeditionData.volunteers.get(i);
                boolean selected = selectedExpeditionVolunteers.contains(v.workerUuid);
                boolean hovered = mouseX >= boxX && mouseX <= boxX + boxWidth && mouseY >= y && mouseY <= y + rowHeight;

                if (selected) {
                    context.fill(boxX, y, boxX + boxWidth, y + rowHeight, 0xFF2A3A5A);
                } else if (hovered) {
                    context.fill(boxX, y, boxX + boxWidth, y + rowHeight, 0xFF151525);
                }

                String box = selected ? "[x] " : "[ ] ";
                String line = box + v.viewerName + " (" + v.jobClass + ", Lv" + v.level + ") STR" + v.strStat + " DEF" + v.defStat + " HP" + v.hpStat;
                int color = selected ? TEXT_COLOR : TEXT_WHITE;
                context.drawText(textRenderer, line, boxX + 4, y + 1, color, false);

                volunteerRowRects.add(new VolunteerRowRect(boxX, y, boxWidth, rowHeight, v.workerUuid));
                y += rowHeight;
            }
            if (data.expeditionData.volunteers.size() > shown) {
                context.drawText(textRenderer, "... +" + (data.expeditionData.volunteers.size() - shown) + " mehr", boxX + 4, y, TEXT_DIM, false);
                y += rowHeight;
            }
        }

        y += 6;

        // Quest-Karten
        context.drawText(textRenderer, decrypt("QUEST", decryptProgress, 200), boxX, y, TEXT_COLOR, false);
        y += 12;

        ExpeditionQuest[] quests = ExpeditionQuest.values();
        int cardGap = 4;
        int cardWidth = (boxWidth - cardGap) / 2;
        int cardHeight = 30;
        for (int i = 0; i < quests.length; i++) {
            ExpeditionQuest quest = quests[i];
            int col = i % 2;
            int row = i / 2;
            int cardX = boxX + col * (cardWidth + cardGap);
            int cardY = y + row * (cardHeight + cardGap);
            boolean selected = quest == selectedExpeditionQuest;
            boolean hovered = mouseX >= cardX && mouseX <= cardX + cardWidth && mouseY >= cardY && mouseY <= cardY + cardHeight;

            context.fill(cardX, cardY, cardX + cardWidth, cardY + cardHeight, selected ? TAB_ACTIVE_COLOR : (hovered ? 0xFF151525 : BOX_BG_COLOR));
            drawBoxBorder(context, cardX, cardY, cardWidth, cardHeight);

            String title = quest.getDisplayName() + " (" + (quest.getDurationSeconds() / 60) + "m)";
            context.drawText(textRenderer, title, cardX + 4, cardY + 3, selected ? TEXT_COLOR : TEXT_WHITE, false);

            String chances = String.format("Erfolg %d%% / Tod %d%%",
                Math.round(quest.getBaseSuccessChance() * 100), Math.round(quest.getBaseDeathChance() * 100));
            context.drawText(textRenderer, chances, cardX + 4, cardY + 14, LABEL_COLOR, false);

            questCardRects.add(new QuestCardRect(cardX, cardY, cardWidth, cardHeight, quest));
        }
        int cardRows = (quests.length + 1) / 2;
        y += cardRows * (cardHeight + cardGap);

        y += 4;

        // Losschicken-Button
        boolean canSend = !selectedExpeditionVolunteers.isEmpty() && selectedExpeditionQuest != null;
        int btnWidth = 160;
        int btnHeight = 16;
        int btnBg = canSend ? TAB_ACTIVE_COLOR : TAB_INACTIVE_COLOR;
        context.fill(boxX, y, boxX + btnWidth, y + btnHeight, btnBg);
        drawBorder(context, boxX, y, btnWidth, btnHeight, BOX_BORDER_COLOR);
        String sendLabel = "> LOSSCHICKEN <";
        int sendTextX = boxX + (btnWidth - textRenderer.getWidth(sendLabel)) / 2;
        context.drawText(textRenderer, sendLabel, sendTextX, y + 4, canSend ? TEXT_COLOR : TEXT_DIM, false);
        if (canSend) {
            sendExpeditionButtonRect = new SendButtonRect(boxX, y, btnWidth, btnHeight);
        }
        y += btnHeight + 8;

        // Aktive Expeditionen
        context.drawText(textRenderer, decrypt("AKTIVE EXPEDITIONEN", decryptProgress, 300), boxX, y, TEXT_COLOR, false);
        y += 12;

        if (data.expeditionData.active.isEmpty()) {
            context.drawText(textRenderer, "Keine aktiven Expeditionen", boxX + 4, y, TEXT_DIM, false);
        } else {
            for (ExpeditionDataPacket.ActiveEntry entry : data.expeditionData.active) {
                String questDisplay = questDisplayName(entry.questName);
                String members = String.join(", ", entry.memberNames);
                String timer = String.format("%02d:%02d", entry.remainingSeconds / 60, entry.remainingSeconds % 60);
                String line = questDisplay + " [" + members + "] - " + timer;
                context.drawText(textRenderer, line, boxX + 4, y, TEXT_CYAN, false);
                y += rowHeight + 2;
            }
        }
    }

    private String questDisplayName(String questEnumName) {
        try {
            return ExpeditionQuest.valueOf(questEnumName).getDisplayName();
        } catch (IllegalArgumentException e) {
            return questEnumName;
        }
    }

    /**
     * Klick-Handling für den EXPEDITION-Tab. Gibt true zurück wenn der Klick verarbeitet wurde.
     */
    private boolean handleExpeditionClick(double mouseX, double mouseY) {
        for (VolunteerRowRect rect : volunteerRowRects) {
            if (rect.contains(mouseX, mouseY)) {
                if (selectedExpeditionVolunteers.contains(rect.workerUuid())) {
                    selectedExpeditionVolunteers.remove(rect.workerUuid());
                } else if (selectedExpeditionVolunteers.size() < 3) {
                    selectedExpeditionVolunteers.add(rect.workerUuid());
                }
                return true;
            }
        }

        for (QuestCardRect rect : questCardRects) {
            if (rect.contains(mouseX, mouseY)) {
                selectedExpeditionQuest = rect.quest() == selectedExpeditionQuest ? null : rect.quest();
                return true;
            }
        }

        if (sendExpeditionButtonRect != null && sendExpeditionButtonRect.contains(mouseX, mouseY)) {
            ClientNetworkHandler.sendExpedition(new ArrayList<>(selectedExpeditionVolunteers), selectedExpeditionQuest.name());
            selectedExpeditionVolunteers.clear();
            selectedExpeditionQuest = null;
            return true;
        }

        return false;
    }
}
