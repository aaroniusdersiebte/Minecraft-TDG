package com.chaosstream;

import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Comeback-Mechanik (MG3): Nach einer verheerenden Nacht (hoher Core-Verlust oder viele
 * NPC-Tode) bekommt das Dorf in der nächsten Nacht −1 Monster-Tier und sofort Bonus-Ressourcen.
 * Verhindert Todesspiralen, die den Stream abwürgen.
 *
 * Zustand ist flüchtig (Neustart = kein Comeback ausstehend) - stapelt sich nicht.
 */
public final class ComebackManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ComebackManager");

    // === Schwellen ===
    /** Core-Verlust (Start-HP − Min-HP) in Anteil der Max-HP, ab dem ein Comeback ausgelöst wird. */
    public static final double CORE_LOSS_THRESHOLD = 0.50;
    /** Absolute Anzahl NPC-Tode in einer Nacht, ab der ein Comeback ausgelöst wird. */
    public static final int NPC_DEATHS_THRESHOLD = 3;
    /** Anteil gestorbener NPCs (an allen NPCs zu Nachtbeginn), ab dem ein Comeback ausgelöst wird. */
    public static final double NPC_DEATH_RATIO_THRESHOLD = 0.40;
    /** Mindest-NPC-Zahl, damit die Quote überhaupt zählt (1 von 2 NPCs soll kein Comeback sein). */
    public static final int NPC_RATIO_MIN_DEATHS = 2;
    /** Tier-Abzug in der Comeback-Nacht. */
    public static final int TIER_REDUCTION = 1;

    // === Bonus-Ressourcen ===
    private static final int BONUS_STONE = 40;
    private static final int BONUS_WOOD = 40;
    private static final int BONUS_IRON = 15;
    private static final int BONUS_RAW_FOOD = 30;
    private static final int BONUS_REPAIR_KIT = 3;

    /** Comeback für die nächste Nacht vorgemerkt. */
    private boolean pendingForNextNight = false;
    /** Comeback wirkt in der aktuellen Nacht (−1 Tier). */
    private boolean activeTonight = false;

    private ComebackManager() {
    }

    public static ComebackManager getInstance() {
        return GameContext.get(ComebackManager.class, ComebackManager::new);
    }

    /**
     * Prüft die Werte der vergangenen Nacht und löst ggf. ein Comeback aus.
     *
     * @param server        Server
     * @param coreLost      verlorene Core-HP (Start − Minimum)
     * @param coreMax       maximale Core-HP
     * @param npcDeaths     NPC-Tode in der Nacht
     * @param npcCountStart NPC-Anzahl zu Nachtbeginn
     * @return true wenn ein Comeback ausgelöst wurde
     */
    public boolean evaluateNight(MinecraftServer server, int coreLost, int coreMax, int npcDeaths, int npcCountStart) {
        boolean coreCritical = coreMax > 0 && coreLost >= coreMax * CORE_LOSS_THRESHOLD;
        boolean npcCritical = npcDeaths >= NPC_DEATHS_THRESHOLD
            || (npcCountStart > 0 && npcDeaths >= NPC_RATIO_MIN_DEATHS
                && npcDeaths >= npcCountStart * NPC_DEATH_RATIO_THRESHOLD);

        if (!coreCritical && !npcCritical) {
            return false;
        }

        LOGGER.info("Comeback ausgelöst: Core-Verlust {}/{} HP, NPC-Tode {}/{}",
            coreLost, coreMax, npcDeaths, npcCountStart);
        triggerComeback(server);
        return true;
    }

    /**
     * Löst ein Comeback aus: Bonus-Ressourcen sofort, −1 Tier in der nächsten Nacht, Chat-Ansage.
     * Öffentlich, damit z. B. ein Neustart nach Game-Over ebenfalls ein Comeback geben kann.
     *
     * @param server Server (für Chat-Ansage, darf null sein)
     */
    public void triggerComeback(MinecraftServer server) {
        pendingForNextNight = true;

        try {
            ResourceManager rm = ResourceManager.getInstance();
            rm.addResource(ResourceType.STONE, BONUS_STONE);
            rm.addResource(ResourceType.WOOD, BONUS_WOOD);
            rm.addResource(ResourceType.IRON, BONUS_IRON);
            rm.addResource(ResourceType.RAW_FOOD, BONUS_RAW_FOOD);
            rm.addResource(ResourceType.REPAIR_KIT, BONUS_REPAIR_KIT);
            rm.saveResources();
        } catch (Exception e) {
            LOGGER.error("Comeback: Bonus-Ressourcen konnten nicht vergeben werden", e);
        }

        if (server == null) return;
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§6§l✦ Das Dorf rafft sich auf! ✦"), false);
            player.sendMessage(Text.literal("§eBonus: §7+" + BONUS_STONE + " Stein, +" + BONUS_WOOD + " Holz, +"
                + BONUS_IRON + " Eisen, +" + BONUS_RAW_FOOD + " Nahrung, +" + BONUS_REPAIR_KIT + " Repair Kits"), false);
            player.sendMessage(Text.literal("§eNächste Nacht: Monster §a−" + TIER_REDUCTION + " Tier"), false);
            player.playSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.PLAYERS, com.chaosstream.util.SoundMix.v(0.8f), 1.0f);
        }
    }

    /** Wird bei Nachtbeginn aufgerufen: vorgemerktes Comeback wird für diese Nacht aktiv. */
    public void onNightStart() {
        activeTonight = pendingForNextNight;
        pendingForNextNight = false;
    }

    /** Wird bei Tagesbeginn aufgerufen: Comeback-Nacht ist vorbei. */
    public void onDayStart() {
        activeTonight = false;
    }

    public boolean isActiveTonight() {
        return activeTonight;
    }

    public boolean isPendingForNextNight() {
        return pendingForNextNight;
    }

    /** Setzt den flüchtigen Zustand zurück (neue Server-Session). */
    public void reset() {
        pendingForNextNight = false;
        activeTonight = false;
    }
}
