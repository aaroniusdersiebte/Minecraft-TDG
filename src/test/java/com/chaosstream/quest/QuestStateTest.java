package com.chaosstream.quest;

import com.chaosstream.WallBlueprintManager;
import com.chaosstream.config.BalanceConfig;
import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestStateTest {

    @Test
    void progressQuestCompletesOnlyOnce() {
        QuestState state = new QuestState();
        state.start(QuestType.KILLS, 2);
        assertFalse(state.progress(1));
        assertTrue(state.progress(2));
        assertFalse(state.progress(3));
        assertNull(state.resolveAtDawn(true));
        assertEquals(QuestType.KILLS, state.type);
    }

    @Test
    void survivalQuestSucceedsAtDawnUnlessFailed() {
        QuestState state = new QuestState();
        state.start(QuestType.NO_NPC_DEATH, 0);
        assertFalse(state.progress(5));
        assertEquals(Boolean.TRUE, state.resolveAtDawn(true));

        state.start(QuestType.CORE_UNTOUCHED, 0);
        assertTrue(state.fail());
        assertFalse(state.fail());
        assertNull(state.resolveAtDawn(true));

        state.start(QuestType.CORE_UNTOUCHED, 0);
        assertEquals(Boolean.FALSE, state.resolveAtDawn(false));
    }

    @Test
    void unfinishedProgressQuestFailsAtDawnAndSurvivesReload() {
        QuestState state = new QuestState();
        state.start(QuestType.STOCK, 100);
        state.resource = "MATERIAL";
        state.progress(40);
        Gson gson = new Gson();
        QuestState loaded = gson.fromJson(gson.toJson(state), QuestState.class);
        assertTrue(loaded.isActive(QuestType.STOCK));
        assertEquals(40, loaded.progress);
        assertEquals(Boolean.FALSE, loaded.resolveAtDawn(true));
        loaded.clear();
        assertNull(loaded.type);
        assertEquals(QuestType.STOCK, loaded.lastType);
    }

    @Test
    void sidesFollowCompassDirections() {
        assertEquals(0, WallBlueprintManager.sideOf(8, 3));   // Ost
        assertEquals(1, WallBlueprintManager.sideOf(-3, 8));  // Süd (+Z)
        assertEquals(2, WallBlueprintManager.sideOf(-8, -3)); // West
        assertEquals(3, WallBlueprintManager.sideOf(3, -8));  // Nord
    }

    @Test
    void everyQuestTypeHasReward() {
        BalanceConfig config = BalanceConfig.get();
        for (QuestType type : QuestType.values()) {
            assertTrue(config.getInt("quests." + type.id() + ".reward_resources") >= 0);
            assertTrue(config.getInt("quests." + type.id() + ".reward_xp") >= 0);
        }
    }
}
