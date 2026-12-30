package com.chaosstream.baseupgrade;

import com.chaosstream.GameContext;
import com.chaosstream.ChaosMod;
import com.chaosstream.WallBlueprintManager;
import com.chaosstream.network.NetworkHandler;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Singleton für das Base-Upgrade-System (Core-Level).
 *
 * Eigene XP-Progression für die Base (nicht für einzelne NPCs/Spieler).
 * Level-Ups werden ausschließlich vom Streamer/Host über den BaseUpgradeScreen gewählt.
 */
public class BaseUpgradeManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("BaseUpgradeManager");
    private static final String SAVE_FILE = "base-upgrade.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final double COMMON_CHANCE = 0.60;
    private static final double RARE_CHANCE = 0.30;

    private static final int MAX_TOWER_SLOTS_CAP = 12;
    private static final int WALL_REGEN_INTERVAL_TICKS = 200; // 10 Sekunden

    private static final UUID MOD_DAMAGE_BOOST = UUID.fromString("c3d4e5f6-0001-0000-0000-000000000001");


    private int level = 1;
    private int xp = 0;
    private int wallTierIndex = WallTier.STONE.getIndex();
    private int maxTowerSlots = 3;
    private int wallHPBonus = 0;
    private int damageBoostPercent = 0;
    private int resourceYieldBonusPercent = 0;
    private int wallRegenPerInterval = 0;
    private int highestMilestoneAwarded = 0;
    private PendingBaseUpgrade pendingUpgrade = null;

    private int regenTickCounter = 0;
    private final Random random = new Random();

    private BaseUpgradeManager() {
        load();
    }

    public static BaseUpgradeManager getInstance() {
        return GameContext.get(BaseUpgradeManager.class, BaseUpgradeManager::new);
    }

    // ==================== SAISON-RESET ====================

    /** MG8: Base-Level und alle Upgrades auf Anfang (neue Saison). */
    public void resetProgress(MinecraftServer server) {
        level = 1;
        xp = 0;
        wallTierIndex = WallTier.STONE.getIndex();
        maxTowerSlots = 3;
        wallHPBonus = 0;
        damageBoostPercent = 0;
        resourceYieldBonusPercent = 0;
        wallRegenPerInterval = 0;
        highestMilestoneAwarded = 0;
        pendingUpgrade = null;
        syncVillageManagerBonus();
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            applyGeneralBuffsToEntity(player);
        }
        save();
        NetworkHandler.sendBaseUpgradeDataToAllClients(server);
    }

    // ==================== XP-VERGABE ====================

    public void awardNightSurvivedXP(int chaosLevel) {
        int amount;
        if (chaosLevel <= 25) amount = 20;
        else if (chaosLevel <= 50) amount = 35;
        else if (chaosLevel <= 100) amount = 55;
        else if (chaosLevel <= 150) amount = 80;
        else amount = 110;
        awardXP(amount, "night_survived");
    }

    public void awardResourceDeliveredXP(int totalUnitsDelivered) {
        if (totalUnitsDelivered <= 0) return;
        awardXP(totalUnitsDelivered / 5, "resource_delivered");
    }

    public void awardWallRepairXP() {
        awardXP(5, "wall_repair");
    }

    /**
     * Benannter Hook für Meilenstein-Events. Aktuell nur intern über Chaos-Breakpoints
     * genutzt, bleibt aber für einen späteren Boss-Kill direkt aufrufbar.
     */
    public void awardMilestoneXP(int milestoneValue) {
        awardXP(50, "milestone_" + milestoneValue);
    }

    public void checkAndAwardMilestoneXP(int chaosLevel) {
        int[] breakpoints = {50, 100,150, 200, 250, 300, 350, 400, 450, 500};
        for (int bp : breakpoints) {
            if (chaosLevel >= bp && highestMilestoneAwarded < bp) {
                highestMilestoneAwarded = bp;
                awardMilestoneXP(bp);
            }
        }
    }

    private void awardXP(int amount, String source) {
        if (amount <= 0) return;
        xp += amount;
        LOGGER.debug("Base erhielt {} XP von {} (Total: {}/{})", amount, source, xp, xpForNextLevel(level));

        while (xp >= xpForNextLevel(level)) {
            triggerLevelUp();
        }
        save();
    }

    private int xpForNextLevel(int lvl) {
        return (int) (150 * Math.pow(lvl, 1.5));
    }

    // ==================== LEVEL-UP ====================

    private void triggerLevelUp() {
        int xpNeeded = xpForNextLevel(level);
        xp -= xpNeeded;
        level++;

        List<BaseUpgradeOption> options = generateOptions();
        pendingUpgrade = new PendingBaseUpgrade(level, options);

        LOGGER.info("Base-Level-Up! Neues Level: {} (Überschuss-XP: {})", level, xp);

        MinecraftServer server = ChaosMod.getServer();
        if (server != null) {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                player.sendMessage(Text.literal(
                    "§6§lBASE LEVEL UP! §r§6Level " + level + " erreicht! Drücke §e[B]§6 um ein Upgrade zu wählen."), false);
            }
            NetworkHandler.sendBaseUpgradeDataToAllClients(server);
        }
    }

    private List<BaseUpgradeOption> generateOptions() {
        List<BaseUpgradeOption> options = new ArrayList<>();

        List<BaseUpgradeType> eligible = new ArrayList<>();
        eligible.add(BaseUpgradeType.WALL_HP_BONUS);
        eligible.add(BaseUpgradeType.GENERAL_BUFF);
        if (maxTowerSlots < MAX_TOWER_SLOTS_CAP) eligible.add(BaseUpgradeType.TOWER_SLOT);
        if (WallTier.fromIndex(wallTierIndex).next() != null) eligible.add(BaseUpgradeType.WALL_TIER);

        for (int i = 1; i <= 3; i++) {
            double roll = random.nextDouble();
            BaseUpgradeOption.Rarity rarity;
            if (roll < COMMON_CHANCE) {
                rarity = BaseUpgradeOption.Rarity.COMMON;
            } else if (roll < COMMON_CHANCE + RARE_CHANCE) {
                rarity = BaseUpgradeOption.Rarity.RARE;
            } else {
                rarity = BaseUpgradeOption.Rarity.EPIC;
            }

            BaseUpgradeType type = eligible.get(random.nextInt(eligible.size()));
            GeneralBuffType generalBuffType = null;
            int magnitude = rarity.rollValue(random);

            if (type == BaseUpgradeType.GENERAL_BUFF) {
                GeneralBuffType[] buffs = GeneralBuffType.values();
                generalBuffType = buffs[random.nextInt(buffs.length)];
            }

            options.add(new BaseUpgradeOption(i, type, generalBuffType, rarity, magnitude));
        }

        return options;
    }

    // ==================== CHOICE-VERARBEITUNG ====================

    public boolean processChoice(int choiceId) {
        if (pendingUpgrade == null) return false;

        if (pendingUpgrade.isExpired()) {
            pendingUpgrade = null;
            save();
            return false;
        }

        if (choiceId < 1 || choiceId > 3) return false;

        BaseUpgradeOption selected = pendingUpgrade.getOption(choiceId);
        if (selected == null) return false;

        applyOption(selected);
        pendingUpgrade = null;
        save();

        MinecraftServer server = ChaosMod.getServer();
        if (server != null) {
            NetworkHandler.sendBaseUpgradeDataToAllClients(server);
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                player.sendMessage(Text.literal("§a" + selected.getDisplayString() + " §agewählt!"), false);
            }
        }

        LOGGER.info("Base-Upgrade gewählt: {} (Level {})", selected.getDisplayString(), level);
        return true;
    }

    private void applyOption(BaseUpgradeOption opt) {
        switch (opt.getType()) {
            case WALL_TIER -> applyWallTierUpgrade();
            case TOWER_SLOT -> {
                int gain = opt.getRarity() == BaseUpgradeOption.Rarity.EPIC ? 2 : 1;
                maxTowerSlots = Math.min(MAX_TOWER_SLOTS_CAP, maxTowerSlots + gain);
            }
            case WALL_HP_BONUS -> {
                int bonus = opt.getMagnitude() * 10;
                wallHPBonus += bonus;
                ChaosMod.getVillageManager().addBonusMaxHP(bonus);
            }
            case GENERAL_BUFF -> applyGeneralBuffOption(opt);
        }
    }

    private void applyWallTierUpgrade() {
        WallTier current = WallTier.fromIndex(wallTierIndex);
        WallTier next = current.next();
        if (next == null) return;

        wallTierIndex = next.getIndex();

        MinecraftServer server = ChaosMod.getServer();
        ServerWorld world = server != null ? server.getOverworld() : null;
        WallBlueprintManager.getInstance().upgradeBlueprintTier(world, next.getBlockId());
    }

    private void applyGeneralBuffOption(BaseUpgradeOption opt) {
        int percent = opt.getMagnitude() * 3;
        switch (opt.getGeneralBuffType()) {
            case DAMAGE_BOOST -> {
                damageBoostPercent += percent;
                reapplyDamageBuffToAll();
            }
            case RESOURCE_YIELD -> resourceYieldBonusPercent += percent;
            case WALL_REGEN -> wallRegenPerInterval += opt.getMagnitude();
        }
    }

    private void reapplyDamageBuffToAll() {
        MinecraftServer server = ChaosMod.getServer();
        if (server == null) return;

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            applyGeneralBuffsToEntity(player);
        }

        NPCManager npcManager = NPCManager.getInstance();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            LivingEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity != null) {
                applyGeneralBuffsToEntity(entity);
            }
        }
    }

    /**
     * Wendet den aktuellen Damage-Boost-Bonus persistent (idempotent) auf eine Entity an.
     * Wird zusätzlich beim NPC-Spawn/Respawn/Klassenwechsel und beim Spieler-Join aufgerufen.
     */
    public void applyGeneralBuffsToEntity(LivingEntity entity) {
        if (entity == null) return;

        var attr = entity.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (attr == null) return;

        if (attr.getModifier(MOD_DAMAGE_BOOST) != null) {
            attr.removeModifier(MOD_DAMAGE_BOOST);
        }

        if (damageBoostPercent > 0) {
            attr.addPersistentModifier(new EntityAttributeModifier(
                MOD_DAMAGE_BOOST, "chaosstream.base.damage_boost", damageBoostPercent / 100.0,
                EntityAttributeModifier.Operation.MULTIPLY_BASE));
        }
    }

    // ==================== TICK ====================

    public void tick(MinecraftServer server) {
        regenTickCounter++;
        if (regenTickCounter >= WALL_REGEN_INTERVAL_TICKS) {
            regenTickCounter = 0;
            if (wallRegenPerInterval > 0
                && ChaosMod.getVillageManager().hasVillageCore()
                && !ChaosMod.getVillageManager().isGameOver()) {
                ChaosMod.getVillageManager().repairCore(wallRegenPerInterval, null);
            }
        }

        if (pendingUpgrade != null && pendingUpgrade.isExpired()) {
            pendingUpgrade = null;
            save();
        }
    }

    /**
     * Synchronisiert den erspielten HP-Bonus mit VillageManager beim Start
     * (der Bonus lebt nur hier, nicht in village-data.json).
     */
    public void syncVillageManagerBonus() {
        ChaosMod.getVillageManager().setBonusMaxHP(wallHPBonus);
    }

    // ==================== GETTER ====================

    public int getLevel() {
        return level;
    }

    public int getXP() {
        return xp;
    }

    public int getXpForNextLevel() {
        return xpForNextLevel(level);
    }

    public int getWallTierIndex() {
        return wallTierIndex;
    }

    public int getMaxTowerSlots() {
        return maxTowerSlots;
    }

    public int getWallHPBonus() {
        return wallHPBonus;
    }

    public int getDamageBoostPercent() {
        return damageBoostPercent;
    }

    public int getResourceYieldBonusPercent() {
        return resourceYieldBonusPercent;
    }

    public int getWallRegenPerInterval() {
        return wallRegenPerInterval;
    }

    public PendingBaseUpgrade getPendingUpgrade() {
        if (pendingUpgrade != null && pendingUpgrade.isExpired()) {
            pendingUpgrade = null;
        }
        return pendingUpgrade;
    }

    public boolean hasPendingUpgrade() {
        return getPendingUpgrade() != null;
    }

    // ==================== PERSISTENZ ====================

    public void save() {
        try {
            JsonObject root = new JsonObject();
            root.addProperty("level", level);
            root.addProperty("xp", xp);
            root.addProperty("wall_tier_index", wallTierIndex);
            root.addProperty("max_tower_slots", maxTowerSlots);
            root.addProperty("wall_hp_bonus", wallHPBonus);
            root.addProperty("damage_boost_percent", damageBoostPercent);
            root.addProperty("resource_yield_percent", resourceYieldBonusPercent);
            root.addProperty("wall_regen_per_interval", wallRegenPerInterval);
            root.addProperty("highest_milestone_awarded", highestMilestoneAwarded);
            if (pendingUpgrade != null) {
                root.add("pending_upgrade", pendingUpgrade.toJson());
            }

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(SAVE_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOGGER.error("Fehler beim Speichern von base-upgrade.json", e);
        }
    }

    private void load() {
        File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
        if (!file.exists()) return;

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null) return;

            level = root.has("level") ? root.get("level").getAsInt() : 1;
            xp = root.has("xp") ? root.get("xp").getAsInt() : 0;
            wallTierIndex = root.has("wall_tier_index") ? root.get("wall_tier_index").getAsInt() : WallTier.STONE.getIndex();
            maxTowerSlots = root.has("max_tower_slots") ? root.get("max_tower_slots").getAsInt() : 3;
            wallHPBonus = root.has("wall_hp_bonus") ? root.get("wall_hp_bonus").getAsInt() : 0;
            damageBoostPercent = root.has("damage_boost_percent") ? root.get("damage_boost_percent").getAsInt() : 0;
            resourceYieldBonusPercent = root.has("resource_yield_percent") ? root.get("resource_yield_percent").getAsInt() : 0;
            wallRegenPerInterval = root.has("wall_regen_per_interval") ? root.get("wall_regen_per_interval").getAsInt() : 0;
            highestMilestoneAwarded = root.has("highest_milestone_awarded") ? root.get("highest_milestone_awarded").getAsInt() : 0;

            if (root.has("pending_upgrade")) {
                PendingBaseUpgrade pending = PendingBaseUpgrade.fromJson(root.getAsJsonObject("pending_upgrade"));
                if (!pending.isExpired()) {
                    pendingUpgrade = pending;
                }
            }

            LOGGER.info("Base-Upgrade geladen: Level {}, XP {}, WallTier {}, TowerSlots {}",
                level, xp, wallTierIndex, maxTowerSlots);
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden von base-upgrade.json", e);
        }
    }
}
