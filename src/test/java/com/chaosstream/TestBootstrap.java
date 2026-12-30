package com.chaosstream;

import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;

/**
 * MP4: Vanilla-Registries für Tests initialisieren (nötig für alles, was Items/Blocks referenziert,
 * z. B. NPCClass). Läuft dank fabric-loader-junit im Knot-Classloader inkl. Access-Widener.
 */
public final class TestBootstrap {
    private TestBootstrap() {
    }

    /** Idempotent. */
    public static void init() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
    }
}
