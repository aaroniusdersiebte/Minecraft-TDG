package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;

/**
 * Daten-Holder für den Follower-Modus.
 * Rendering übernimmt PlayerXPOverlay (kombiniertes Bottom-Left-Panel).
 */
@Environment(EnvType.CLIENT)
public class FollowerModeIndicator {
    private static FollowerModeIndicator instance;

    private boolean isAggressive = true;
    private int followerCount = 0;

    public static FollowerModeIndicator getInstance() {
        if (instance == null) instance = new FollowerModeIndicator();
        return instance;
    }

    public void setMode(boolean aggressive, int count) {
        this.isAggressive = aggressive;
        this.followerCount = count;
    }

    public boolean isAggressive() { return isAggressive; }
    public int getFollowerCount() { return followerCount; }

    /** Rendering deaktiviert – PlayerXPOverlay übernimmt. */
    public void render(DrawContext context, float tickDelta) {}
}
