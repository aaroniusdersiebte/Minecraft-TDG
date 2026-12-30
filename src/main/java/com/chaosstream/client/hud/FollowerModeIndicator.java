package com.chaosstream.client.hud;

import com.chaosstream.network.FollowerModePacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Daten-Holder für den Follower-Modus inkl. Follower-Liste.
 * Rendering übernimmt PlayerXPOverlay (kombiniertes Bottom-Left-Panel).
 */
@Environment(EnvType.CLIENT)
public class FollowerModeIndicator {
    private static FollowerModeIndicator instance;

    private boolean isAggressive = true;
    private int followerCount = 0;
    private List<FollowerModePacket.FollowerInfo> followers = new ArrayList<>();

    public static FollowerModeIndicator getInstance() {
        if (instance == null) instance = new FollowerModeIndicator();
        return instance;
    }

    public void setMode(boolean aggressive, int count) {
        this.isAggressive = aggressive;
        this.followerCount = count;
    }

    public void setMode(boolean aggressive, List<FollowerModePacket.FollowerInfo> followers) {
        this.isAggressive = aggressive;
        this.followers = followers;
        this.followerCount = followers.size();
    }

    public boolean isAggressive() { return isAggressive; }
    public int getFollowerCount() { return followerCount; }
    public List<FollowerModePacket.FollowerInfo> getFollowers() { return followers; }

    /** Rendering deaktiviert – PlayerXPOverlay übernimmt. */
    public void render(DrawContext context, float tickDelta) {}
}
