package com.chaosstream.client.hud;

import com.chaosstream.network.BaseUpgradeDataPacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

/**
 * Cached zuletzt empfangenes BaseUpgradeDataPacket für den B-Keybind
 * (Base-Upgrade-Status wird proaktiv gebroadcastet, nicht per Request/Response).
 */
@Environment(EnvType.CLIENT)
public class BaseUpgradeDataCache {
    private static BaseUpgradeDataCache instance;

    private BaseUpgradeDataPacket cachedPacket = null;

    public static BaseUpgradeDataCache getInstance() {
        if (instance == null) instance = new BaseUpgradeDataCache();
        return instance;
    }

    public void update(BaseUpgradeDataPacket packet) {
        this.cachedPacket = packet;
    }

    public BaseUpgradeDataPacket getCachedPacket() {
        return cachedPacket;
    }
}
