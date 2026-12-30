package com.chaosstream.command;

import com.chaosstream.ChaosCheckManager;
import com.chaosstream.ChaosManager;
import com.chaosstream.ChaosMod;

/** Chaos-Meter und Chaos-Check. */
final class ChaosCommands {
    private ChaosCommands() {
    }

    static void register(ViewerCommandRegistry registry) {
        registry.register("add_chaos", call -> {
            int amount = call.integer("amount", 10);
            String source = call.str("source", "unknown");
            ChaosMod.getChaosManager().addChaos(amount);
            ChaosMod.LOGGER.debug("Added {} chaos from source: {}", amount, source);
        });

        registry.register("reset_chaos", call -> {
            ChaosMod.getChaosManager().reset();
            ChaosMod.LOGGER.info("Chaos level reset");
        });

        registry.register("get_chaos", call -> {
            ChaosManager chaos = ChaosMod.getChaosManager();
            ChaosMod.LOGGER.info("Current chaos level: {} (Total: {})", chaos.getChaosLevel(), chaos.getTotalChaos());
        });

        // Manueller Chaos-Check Trigger (für Testing)
        registry.register("trigger_chaos_check", call -> {
            String testMode = call.str("mode", "normal");
            if (ChaosMod.getServer() != null) {
                ChaosCheckManager.getInstance().forceCheckWithTestStats(ChaosMod.getServer(), testMode);
                ChaosMod.LOGGER.debug("Chaos-Check manuell getriggert (Modus: {})", testMode);
            } else {
                ChaosMod.LOGGER.warn("Server nicht verfügbar für Chaos-Check!");
            }
        });
    }
}
