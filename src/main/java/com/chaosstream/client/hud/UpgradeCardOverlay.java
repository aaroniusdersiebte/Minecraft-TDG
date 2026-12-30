package com.chaosstream.client.hud;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/** MG9: HUD-Panel der Kartenwahl (nur während Abstimmung und kurz danach). */
public final class UpgradeCardOverlay {
    private static final UpgradeCardOverlay INSTANCE = new UpgradeCardOverlay();
    private static final int WIDTH = 190;
    private static final int LINE = 10;
    /** Ohne neues Paket (Server weg) verschwindet das Panel. */
    private static final long STALE_MS = 5000;

    private JsonObject state;
    private long receivedAt;

    private UpgradeCardOverlay() {
    }

    public static UpgradeCardOverlay getInstance() {
        return INSTANCE;
    }

    public void update(String json) {
        try {
            state = JsonParser.parseString(json).getAsJsonObject();
            receivedAt = System.currentTimeMillis();
        } catch (RuntimeException e) {
            state = null;
        }
    }

    public void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (state == null || client.options.hudHidden || System.currentTimeMillis() - receivedAt > STALE_MS) return;
        boolean open = state.get("open").getAsBoolean();
        if (!open && !state.get("show_result").getAsBoolean()) return;

        TextRenderer text = client.textRenderer;
        JsonArray options = state.getAsJsonArray("options");
        JsonArray active = state.getAsJsonArray("active");
        int x = client.getWindow().getScaledWidth() - WIDTH - 6;
        int y = client.getWindow().getScaledHeight() / 4;
        int height = 16 + options.size() * (3 * LINE + 3) + (active.size() > 0 ? LINE : 0);
        context.fill(x, y, x + WIDTH, y + height, 0xC0101018);

        String header = open
            ? "§6§lUpgrade-Karten §r§7!karte 1-3 §f" + state.get("remaining_seconds").getAsInt() + "s"
            : "§6§lKarte gewählt";
        context.drawTextWithShadow(text, header, x + 4, y + 4, 0xFFFFFF);

        int row = y + 16;
        for (int i = 0; i < options.size(); i++) {
            JsonObject option = options.get(i).getAsJsonObject();
            boolean winner = option.get("winner").getAsBoolean();
            if (winner) context.fill(x, row - 1, x + WIDTH, row + 3 * LINE, 0x60FFC107);
            context.drawTextWithShadow(text, "§e" + option.get("choice").getAsInt() + ". §f"
                + option.get("title").getAsString() + " §7(" + option.get("votes").getAsInt() + ")",
                x + 4, row, 0xFFFFFF);
            context.drawTextWithShadow(text, "§a" + option.get("bonus").getAsString(), x + 10, row + LINE, 0xFFFFFF);
            context.drawTextWithShadow(text, "§c" + option.get("malus").getAsString(), x + 10, row + 2 * LINE, 0xFFFFFF);
            row += 3 * LINE + 3;
        }

        if (active.size() > 0) {
            StringBuilder line = new StringBuilder("§7Aktiv: ");
            for (int i = 0; i < active.size(); i++) {
                JsonObject entry = active.get(i).getAsJsonObject();
                if (i > 0) line.append(", ");
                line.append(entry.get("title").getAsString()).append(" x").append(entry.get("count").getAsInt());
            }
            context.drawTextWithShadow(text, text.trimToWidth(line.toString(), WIDTH - 8), x + 4, row, 0xFFFFFF);
        }
    }
}
