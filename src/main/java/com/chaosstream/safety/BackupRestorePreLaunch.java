package com.chaosstream.safety;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * MS7: Spielt eine per {@code /chaos rollback <n>} vorgemerkte Wiederherstellung ein, bevor
 * Minecraft und die Mod-Manager irgendetwas laden (Fabric-PreLaunch).
 */
public class BackupRestorePreLaunch implements PreLaunchEntrypoint {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");

    @Override
    public void onPreLaunch() {
        try {
            String result = BackupArchiver.restorePending(Path.of(BackupManager.BACKUP_DIR), Path.of("."));
            if (result != null) {
                LOGGER.warn("[Chaos] ROLLBACK wiederhergestellt: {}", result);
            }
        } catch (Exception e) {
            // Nie den Start verhindern – Welt bleibt dann wie sie ist
            LOGGER.error("[Chaos] Rollback fehlgeschlagen: {}", e.getMessage(), e);
        }
    }
}
