package com.chaosstream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.util.math.BlockPos;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class VillageManager {
    private static final String SAVE_FILE = "village-data.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final int MAX_CORE_HP = 100;
    public static final int CHAOS_PER_DAY = 10;

    private BlockPos villageCorePos = null;
    private int coreHP = MAX_CORE_HP;
    private boolean gameOver = false;
    private int daysSurvived = 0;

    // Laufzeit-Bonus aus BaseUpgradeManager (nicht in village-data.json persistiert;
    // lebt in base-upgrade.json, wird über setBonusMaxHP/syncVillageManagerBonus synchronisiert)
    private int bonusMaxHP = 0;
    private int seasonBonusHP = 0;

    public VillageManager() {
        load();
    }

    /**
     * Set village core position
     */
    public void setVillageCore(BlockPos pos) {
        this.villageCorePos = pos;
        this.coreHP = getMaxCoreHP();
        this.gameOver = false;
        this.daysSurvived = 0;
        save();
        ChaosMod.LOGGER.info("Village core set at: {}", pos);
    }

    /**
     * Check if village core is set
     */
    public boolean hasVillageCore() {
        return villageCorePos != null;
    }

    /**
     * Get village core position
     */
    public BlockPos getVillageCorePos() {
        return villageCorePos;
    }

    /**
     * Damage the core
     */
    public void damageCore(int damage) {
        if (!hasVillageCore() || gameOver) return;

        if (damage > 0) {
            damage = Math.max(1, (int) Math.round(damage
                * com.chaosstream.cards.CardEffects.factor(com.chaosstream.cards.CardEffect.CORE_DAMAGE_TAKEN))); // MG9
        }
        coreHP = Math.max(0, coreHP - damage);
        if (damage > 0) com.chaosstream.quest.DailyQuestManager.getInstance().onCoreDamaged(); // MG12
        ChaosMod.LOGGER.info("Village core damaged! HP: {}/{}", coreHP, MAX_CORE_HP);

        if (coreHP <= 0) {
            gameOver = true;
            ChaosMod.LOGGER.info("GAME OVER - Village core destroyed!");
        }

        save();
    }

    /**
     * Repair the core (für Builder-Villagers)
     */
    public void repairCore(int amount, java.util.UUID builderUUID) {
        if (!hasVillageCore() || gameOver) return;

        int oldHP = coreHP;
        coreHP = Math.min(getMaxCoreHP(), coreHP + amount);

        if (coreHP > oldHP) {
            ChaosMod.LOGGER.debug("Village core repaired by {} HP (Builder: {}). HP: {}/{}",
                amount, builderUUID, coreHP, getMaxCoreHP());
            save();
        }
    }

    /**
     * Get current core HP
     */
    public int getCoreHP() {
        return coreHP;
    }

    /**
     * Get max core HP (inkl. erspieltem Base-Upgrade-Bonus)
     */
    public int getMaxCoreHP() {
        return MAX_CORE_HP + bonusMaxHP + seasonBonusHP
            + com.chaosstream.cards.CardEffects.flat(com.chaosstream.cards.CardEffect.CORE_MAX_HP);
    }

    /** MG8: Core-HP-Bonus aus Saison-Freischaltungen (nicht gespeichert, SeasonManager setzt ihn). */
    public void setSeasonBonusHP(int amount) {
        this.seasonBonusHP = amount;
        if (coreHP > getMaxCoreHP()) {
            coreHP = getMaxCoreHP();
        }
    }

    /** MG9: Karten-Bonus hat sich geändert; neue Kern-HP sind sofort gefüllt, wegfallende gekappt. */
    public void onCardCoreBonus(int added) {
        coreHP = Math.min(getMaxCoreHP(), coreHP + Math.max(0, added));
        save();
    }

    /**
     * Get max HP (Alias für GUI-Konsistenz)
     */
    public int getMaxHP() {
        return getMaxCoreHP();
    }

    /**
     * Setzt den Base-Upgrade-HP-Bonus (Sync beim Start, nicht additiv).
     */
    public void setBonusMaxHP(int amount) {
        this.bonusMaxHP = amount;
        if (coreHP > getMaxCoreHP()) {
            coreHP = getMaxCoreHP();
        }
        save();
    }

    /**
     * Erhöht den Base-Upgrade-HP-Bonus (additiv, bei einem gewählten Upgrade).
     */
    public void addBonusMaxHP(int amount) {
        this.bonusMaxHP += amount;
        coreHP = Math.min(getMaxCoreHP(), coreHP + amount);
        save();
    }

    /**
     * Get core position (Alias für GUI-Konsistenz)
     */
    public BlockPos getCorePosition() {
        return villageCorePos;
    }

    /**
     * Check if game is over
     */
    public boolean isGameOver() {
        return gameOver;
    }

    /**
     * Reset village (remove core)
     */
    public void resetVillage() {
        villageCorePos = null;
        coreHP = getMaxCoreHP();
        gameOver = false;
        daysSurvived = 0;
        save();
        ChaosMod.LOGGER.info("Village reset");
    }

    /**
     * Reset only HP (for new round)
     */
    public void resetHP() {
        coreHP = getMaxCoreHP();
        gameOver = false;
        save();
        ChaosMod.LOGGER.info("Village core HP reset to {}", getMaxCoreHP());
    }

    /**
     * Weicher Neustart nach Game-Over (MG4, /chaos newvillage): Kern bleibt an seiner Position,
     * HP voll, Game-Over aufgehoben, Tageszähler zurück auf 0.
     */
    public void startNewVillage() {
        coreHP = getMaxCoreHP();
        gameOver = false;
        daysSurvived = 0;
        save();
        ChaosMod.LOGGER.info("Neues Dorf gestartet - Core-HP {}/{}, Tage 0", coreHP, getMaxCoreHP());
    }

    /**
     * Increment days survived counter (called at dawn)
     */
    public void incrementDaysSurvived() {
        if (!hasVillageCore() || gameOver) return;
        daysSurvived++;
        save();
        ChaosMod.LOGGER.info("Day survived! Total days: {}", daysSurvived);
    }

    /**
     * Get number of days survived
     */
    public int getDaysSurvived() {
        return daysSurvived;
    }

    /**
     * Get chaos bonus from survived days
     */
    public int getDayChaosBonus() {
        return daysSurvived * CHAOS_PER_DAY;
    }

    /**
     * Save village data to file
     */
    public void save() {
        try {
            File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
            VillageData data = new VillageData(villageCorePos, coreHP, gameOver, daysSurvived);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(file)) {
                GSON.toJson(data, writer);
                ChaosMod.LOGGER.debug("Village data saved");
            }
        } catch (IOException e) {
            ChaosMod.LOGGER.error("Failed to save village data", e);
        }
    }

    /**
     * Load village data from file
     */
    private void load() {
        try {
            File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
            if (!file.exists()) {
                ChaosMod.LOGGER.info("No village data file found, starting fresh");
                return;
            }

            try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
                VillageData data = GSON.fromJson(reader, VillageData.class);
                if (data != null) {
                    this.villageCorePos = data.villageCorePos;
                    this.coreHP = data.coreHP;
                    this.gameOver = data.gameOver;
                    this.daysSurvived = data.daysSurvived;
                    ChaosMod.LOGGER.info("Village data loaded - Core: {}, HP: {}, Days: {}", villageCorePos, coreHP, daysSurvived);
                }
            }
        } catch (IOException e) {
            ChaosMod.LOGGER.error("Failed to load village data", e);
        }
    }

    /**
     * Data class for JSON serialization
     */
    private static class VillageData {
        BlockPos villageCorePos;
        int coreHP;
        boolean gameOver;
        int daysSurvived;

        VillageData(BlockPos villageCorePos, int coreHP, boolean gameOver, int daysSurvived) {
            this.villageCorePos = villageCorePos;
            this.coreHP = coreHP;
            this.gameOver = gameOver;
            this.daysSurvived = daysSurvived;
        }
    }
}
