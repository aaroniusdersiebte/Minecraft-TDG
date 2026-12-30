package com.chaosstream.recap;

import com.google.gson.Gson;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecapTest {

    private static RecapState.Night night(int number, String mvp, int kills) {
        RecapState.Night n = new RecapState.Night();
        n.night = number;
        n.survived = true;
        n.kills = kills;
        n.mvpName = mvp;
        n.mvpKills = kills;
        return n;
    }

    @Test
    void newStreamOnlyAfterSixHours() {
        RecapState state = new RecapState();
        state.touch(1_000);
        state.recordDeath("Bob", false);

        state.touch(1_000 + RecapState.NEW_STREAM_GAP_MS);
        assertEquals(1, state.fallen.size());
        assertEquals(1_000, state.startedAt);

        long later = state.lastActivity + RecapState.NEW_STREAM_GAP_MS + 1;
        state.touch(later);
        assertTrue(state.isEmpty());
        assertEquals(later, state.startedAt);
    }

    @Test
    void survivesGsonRoundtrip() {
        RecapState state = new RecapState();
        state.touch(5_000);
        state.addNight(night(1, "Bob", 4));
        state.recordDeath("Eve", true);
        state.addSeason(2, true, 7, List.of("Bob (Lv 3, 9 Kills)"));

        RecapState loaded = new Gson().fromJson(new Gson().toJson(state), RecapState.class);
        loaded.normalize();

        assertEquals(RecapRenderer.html(state), RecapRenderer.html(loaded));
        assertEquals(RecapRenderer.discord(state), RecapRenderer.discord(loaded));
    }

    @Test
    void mvpsRankedByNightsThenKills() {
        RecapState state = new RecapState();
        state.addNight(night(1, "Once", 50));
        state.addNight(night(2, "Twice", 1));
        state.addNight(night(3, "twice", 1));
        state.addNight(night(4, "Weak", 2));
        state.addNight(night(5, null, 0));

        assertEquals(List.of("twice", "Once", "Weak"), RecapRenderer.mvps(state).stream().map(m -> m.name).toList());
    }

    @Test
    void marksNewestOpenDeathAsPermanent() {
        RecapState state = new RecapState();
        state.recordDeath("Bob", false);
        state.recordDeath("Bob", false);
        state.markPermanent("bob");
        assertFalse(state.fallen.get(0).permanent);
        assertTrue(state.fallen.get(1).permanent);

        // Tod aus einem früheren Stream: neuer Eintrag
        state.markPermanent("Carl");
        assertEquals(3, state.fallen.size());
        assertTrue(state.fallen.get(2).permanent);
    }

    @Test
    void viewerNamesAreEscaped() {
        RecapState state = new RecapState();
        state.addNight(night(1, "</script><script>x", 1));
        state.recordDeath("@everyone **fett** §cRot", false);

        String html = RecapRenderer.html(state);
        assertFalse(html.contains("<script>x"));
        assertEquals(html.indexOf("</script>"), html.lastIndexOf("</script>"));

        String discord = RecapRenderer.discord(state);
        assertFalse(discord.contains("@everyone"));
        assertFalse(discord.contains("**fett**"));
        assertFalse(discord.contains("§"));
    }

    @Test
    void discordStaysWithinLimit() {
        RecapState state = new RecapState();
        for (int i = 0; i < 200; i++) {
            state.addNight(night(i, "*".repeat(100) + i, i));
            state.recordDeath("_".repeat(100) + i, false);
            state.addSeason(i, false, 1, List.of());
        }
        String discord = RecapRenderer.discord(state);
        assertTrue(discord.length() <= RecapRenderer.DISCORD_LIMIT);
        assertTrue(discord.contains("weitere"));
    }

    @Test
    void emptyStateRenders() {
        RecapState state = new RecapState();
        assertTrue(state.isEmpty());
        assertTrue(RecapRenderer.html(state).contains("Als PNG speichern"));
        assertTrue(RecapRenderer.discord(state).contains("Stream-Recap"));
    }

    @Test
    void nightWithoutMvp() {
        JsonObject json = new JsonObject();
        json.addProperty("night", 3);
        json.add("mvp_name", JsonNull.INSTANCE);
        json.add("mvp_class", JsonNull.INSTANCE);

        RecapState.Night night = RecapState.Night.fromSummary(json, false);
        assertNull(night.mvpName);
        assertEquals(3, night.night);

        RecapState state = new RecapState();
        state.addNight(night);
        assertTrue(RecapRenderer.mvps(state).isEmpty());
        assertTrue(RecapRenderer.discord(state).contains("MVP -"));
    }
}
