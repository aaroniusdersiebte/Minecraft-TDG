package com.chaosstream.player;

import java.util.List;
import java.util.UUID;

/**
 * Ausstehender Level-Up für einen Spieler
 * Kein Streamerbot-Export nötig — direkte In-Game-Auswahl via L-Taste
 */
public class PendingPlayerLevelUp {
    private final UUID playerUUID;
    private final String playerName;
    private final int newLevel;
    private final long expiresAt;
    private final List<PlayerLevelUpOption> options;

    private static final int TIMEOUT_SECONDS = 300;  // 5 Minuten

    public PendingPlayerLevelUp(UUID playerUUID, String playerName, int newLevel, List<PlayerLevelUpOption> options) {
        this.playerUUID = playerUUID;
        this.playerName = playerName;
        this.newLevel = newLevel;
        this.expiresAt = System.currentTimeMillis() + (TIMEOUT_SECONDS * 1000L);
        this.options = options;
    }

    public UUID getPlayerUUID() { return playerUUID; }
    public String getPlayerName() { return playerName; }
    public int getNewLevel() { return newLevel; }
    public List<PlayerLevelUpOption> getOptions() { return options; }

    public boolean isExpired() {
        return System.currentTimeMillis() > expiresAt;
    }

    public long getRemainingSeconds() {
        return Math.max(0, (expiresAt - System.currentTimeMillis()) / 1000);
    }

    public PlayerLevelUpOption getOption(int optionId) {
        for (PlayerLevelUpOption option : options) {
            if (option.getOptionId() == optionId) return option;
        }
        return null;
    }
}
