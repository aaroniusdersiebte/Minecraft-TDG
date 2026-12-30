package com.chaosstream.player;

import com.chaosstream.GameContext;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Singleton Manager für das Spieler-Level-System.
 *
 * Verantwortlich für XP-Vergabe, Level-Ups, Tod-Reset,
 * Attribute-Anwendung und Persistenz.
 */
public class PlayerStatsManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream-player-stats");

    private static final String SAVE_FILE = "player-stats.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // Rarity-Wahrscheinlichkeiten (wie NPC-System)
    private static final double COMMON_CHANCE = 0.60;
    private static final double RARE_CHANCE = 0.30;

    // Attribut-Modifier UUIDs (eindeutig pro Stat)
    private static final UUID MOD_STR   = UUID.fromString("a1b2c3d4-0001-0000-0000-000000000001");
    private static final UUID MOD_DEF   = UUID.fromString("a1b2c3d4-0002-0000-0000-000000000001");
    private static final UUID MOD_VIT   = UUID.fromString("a1b2c3d4-0003-0000-0000-000000000001");
    private static final UUID MOD_SPD   = UUID.fromString("a1b2c3d4-0004-0000-0000-000000000001");
    private static final UUID MOD_HASTE = UUID.fromString("a1b2c3d4-0005-0000-0000-000000000001");
    private static final UUID MOD_LUCK  = UUID.fromString("a1b2c3d4-0007-0000-0000-000000000001");
    private static final UUID MOD_TOUGH = UUID.fromString("a1b2c3d4-0008-0000-0000-000000000001");

    // Spieler-Daten (UUID → Daten)
    private final Map<UUID, PlayerData> playerData = new ConcurrentHashMap<>();
    private final Map<UUID, PendingPlayerLevelUp> pendingLevelUps = new ConcurrentHashMap<>();
    private final Random random = new Random();

    // Regen-Tick-Counter (20 * 5 = 100 Ticks = 5 Sekunden)
    private int regenTickCounter = 0;

    private PlayerStatsManager() {}

    public static PlayerStatsManager getInstance() {
        return GameContext.get(PlayerStatsManager.class, PlayerStatsManager::new);
    }

    // ==================== INIT ====================

    public void init() {
        loadStats();
        LOGGER.info("PlayerStatsManager initialisiert ({} Spieler geladen)", playerData.size());
    }

    // ==================== XP-VERGABE ====================

    /**
     * Vergibt XP an Spieler aus Monster-Kill.
     * XP = max(10, min(50, (int)(mob.maxHealth / 2)))
     */
    public void awardXP(ServerPlayerEntity player, int xp) {
        UUID uuid = player.getUuid();
        PlayerData data = getOrCreate(uuid, player.getName().getString());

        data.xp += xp;
        LOGGER.debug("Spieler {} erhielt {} XP (Total: {}/{})",
            player.getName().getString(), xp, data.xp, getXPForNextLevel(data.level));

        // Level-Up prüfen
        while (data.xp >= getXPForNextLevel(data.level)) {
            triggerLevelUp(player, data);
        }

        saveStats();
    }

    public static int calcXPFromMaxHealth(float maxHealth) {
        return Math.max(10, Math.min(50, (int)(maxHealth / 2)));
    }

    // ==================== LEVEL-UP ====================

    private void triggerLevelUp(ServerPlayerEntity player, PlayerData data) {
        int xpNeeded = getXPForNextLevel(data.level);
        data.xp -= xpNeeded;
        data.level++;

        LOGGER.info("Spieler {} ist jetzt Level {} (Überschuss-XP: {})",
            player.getName().getString(), data.level, data.xp);

        // Pending Level-Up erstellen
        List<PlayerLevelUpOption> options = generateOptions();
        PendingPlayerLevelUp pending = new PendingPlayerLevelUp(
            player.getUuid(), player.getName().getString(), data.level, options
        );
        pendingLevelUps.put(player.getUuid(), pending);

        // Chat-Nachricht
        player.sendMessage(net.minecraft.text.Text.literal(
            "§a§lLEVEL UP! §r§aLevel " + data.level + " erreicht! Drücke §e[L]§a um ein Upgrade zu wählen."), false);
    }

    private List<PlayerLevelUpOption> generateOptions() {
        List<PlayerLevelUpOption> options = new ArrayList<>();
        PlayerStat[] allStats = PlayerStat.values();

        for (int i = 1; i <= 3; i++) {
            double roll = random.nextDouble();
            PlayerLevelUpOption.Rarity rarity;
            if (roll < COMMON_CHANCE) {
                rarity = PlayerLevelUpOption.Rarity.COMMON;
            } else if (roll < COMMON_CHANCE + RARE_CHANCE) {
                rarity = PlayerLevelUpOption.Rarity.RARE;
            } else {
                rarity = PlayerLevelUpOption.Rarity.EPIC;
            }

            PlayerStat stat = allStats[random.nextInt(allStats.length)];
            int value = rarity.rollValue(random);
            options.add(new PlayerLevelUpOption(i, stat, rarity, value));
        }

        return options;
    }

    // ==================== CHOICE-VERARBEITUNG ====================

    /**
     * Verarbeitet Level-Up-Wahl des Spielers
     * @return true wenn erfolgreich
     */
    public boolean processLevelUpChoice(ServerPlayerEntity player, int choiceId) {
        UUID uuid = player.getUuid();
        PendingPlayerLevelUp pending = pendingLevelUps.get(uuid);

        if (pending == null) {
            player.sendMessage(net.minecraft.text.Text.literal("§cKein ausstehender Level-Up!"), false);
            return false;
        }
        if (pending.isExpired()) {
            pendingLevelUps.remove(uuid);
            player.sendMessage(net.minecraft.text.Text.literal("§cLevel-Up ist abgelaufen!"), false);
            return false;
        }
        if (choiceId < 1 || choiceId > 3) {
            return false;
        }

        PlayerLevelUpOption selected = pending.getOption(choiceId);
        if (selected == null) return false;

        PlayerData data = getOrCreate(uuid, player.getName().getString());
        data.stats.addStat(selected.getStat(), selected.getValue());

        pendingLevelUps.remove(uuid);
        applyAttributes(player, data);
        saveStats();

        player.sendMessage(net.minecraft.text.Text.literal(
            "§a" + selected.getDisplayString() + " §agewählt!"), false);

        LOGGER.info("Spieler {} wählte Option {} - {} +{} (Level {})",
            player.getName().getString(), choiceId,
            selected.getStat().getDisplayName(), selected.getValue(), data.level);
        return true;
    }

    // ==================== TOD-RESET ====================

    /**
     * Setzt Spieler-Stats bei Tod auf Level 1 zurück
     */
    public void resetOnDeath(ServerPlayerEntity player) {
        UUID uuid = player.getUuid();
        PlayerData data = getOrCreate(uuid, player.getName().getString());

        LOGGER.info("Spieler {} gestorben - Reset auf Level 1", player.getName().getString());

        // Modifier vor Reset entfernen
        removeAllModifiers(player);

        data.level = 1;
        data.xp = 0;
        data.stats.clear();
        pendingLevelUps.remove(uuid);

        saveStats();

        player.sendMessage(net.minecraft.text.Text.literal(
            "§c§lTOD! §r§cLevel und Stats zurückgesetzt."), false);
    }

    // ==================== ATTRIBUTE-ANWENDUNG ====================

    /**
     * Wendet alle Stat-Boni auf den Spieler an.
     * Entfernt zuerst alte Modifier, dann fügt neue hinzu.
     */
    public void applyAttributes(ServerPlayerEntity player, PlayerData data) {
        if (player == null || data == null) return;

        removeAllModifiers(player);

        PlayerStatContainer stats = data.stats;

        // STRENGTH: GENERIC_ATTACK_DAMAGE +0.5/Punkt
        int str = stats.getStat(PlayerStat.STRENGTH);
        if (str > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_STR, "chaosstream.player.str", str * 0.5,
                    EntityAttributeModifier.Operation.ADDITION));
            }
        }

        // DEFENSE: GENERIC_ARMOR +1/Punkt (cap 20)
        int def = stats.getStat(PlayerStat.DEFENSE);
        if (def > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_ARMOR);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_DEF, "chaosstream.player.def", def,
                    EntityAttributeModifier.Operation.ADDITION));
            }
        }

        // VITALITY: GENERIC_MAX_HEALTH +2 HP/Punkt
        int vit = stats.getStat(PlayerStat.VITALITY);
        if (vit > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_VIT, "chaosstream.player.vit", vit * 2.0,
                    EntityAttributeModifier.Operation.ADDITION));
            }
        }

        // SPEED: GENERIC_MOVEMENT_SPEED +3%/Punkt
        int spd = stats.getStat(PlayerStat.SPEED);
        if (spd > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_SPD, "chaosstream.player.spd", spd * 0.03,
                    EntityAttributeModifier.Operation.MULTIPLY_BASE));
            }
        }

        // HASTE: GENERIC_ATTACK_SPEED +5%/Punkt
        int haste = stats.getStat(PlayerStat.HASTE);
        if (haste > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_HASTE, "chaosstream.player.haste", haste * 0.05,
                    EntityAttributeModifier.Operation.MULTIPLY_BASE));
            }
        }

        // LUCK: GENERIC_LUCK +0.5/Punkt
        int luck = stats.getStat(PlayerStat.LUCK);
        if (luck > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_LUCK);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_LUCK, "chaosstream.player.luck", luck * 0.5,
                    EntityAttributeModifier.Operation.ADDITION));
            }
        }

        // TOUGHNESS: KNOCKBACK_RESISTANCE +5%/Punkt
        int tough = stats.getStat(PlayerStat.TOUGHNESS);
        if (tough > 0) {
            var attr = player.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE);
            if (attr != null) {
                attr.addPersistentModifier(new EntityAttributeModifier(
                    MOD_TOUGH, "chaosstream.player.tough", tough * 0.05,
                    EntityAttributeModifier.Operation.ADDITION));
            }
        }

        LOGGER.debug("Attribute angewendet für {}: STR={} DEF={} VIT={} SPD={} HASTE={} LUCK={} TOUGH={}",
            player.getName().getString(), str, def, vit, spd, haste, luck, tough);
    }

    /**
     * Entfernt alle chaosstream Modifier vom Spieler
     */
    public void removeAllModifiers(ServerPlayerEntity player) {
        UUID[] modifiers = {MOD_STR, MOD_DEF, MOD_VIT, MOD_SPD, MOD_HASTE, MOD_LUCK, MOD_TOUGH};

        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE), MOD_STR);
        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_ARMOR), MOD_DEF);
        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH), MOD_VIT);
        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED), MOD_SPD);
        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED), MOD_HASTE);
        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_LUCK), MOD_LUCK);
        tryRemove(player.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE), MOD_TOUGH);
    }

    private void tryRemove(net.minecraft.entity.attribute.EntityAttributeInstance attr, UUID modUUID) {
        if (attr != null && attr.getModifier(modUUID) != null) {
            attr.removeModifier(modUUID);
        }
    }

    // ==================== TICK ====================

    /**
     * Server-Tick: REGEN-Stat anwenden (alle 5 Sekunden = 100 Ticks)
     */
    public void tick(MinecraftServer server) {
        regenTickCounter++;
        if (regenTickCounter < 100) return;
        regenTickCounter = 0;

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PlayerData data = playerData.get(player.getUuid());
            if (data == null) continue;

            int regen = data.stats.getStat(PlayerStat.REGEN);
            if (regen <= 0) continue;

            float regenAmount = regen * 0.1f;
            float newHealth = Math.min(player.getHealth() + regenAmount, player.getMaxHealth());
            player.setHealth(newHealth);
        }

        // Abgelaufene Level-Ups bereinigen
        pendingLevelUps.entrySet().removeIf(entry -> entry.getValue().isExpired());
    }

    /**
     * Wendet gespeicherte Attribute beim Login/Server-Start an
     */
    public void onPlayerJoin(ServerPlayerEntity player) {
        PlayerData data = playerData.get(player.getUuid());
        if (data != null && data.level > 1) {
            applyAttributes(player, data);
            LOGGER.info("Attribute wiederhergestellt für {} (Level {})",
                player.getName().getString(), data.level);
        }
    }

    // ==================== GETTER ====================

    public PlayerData getPlayerData(UUID uuid) {
        return playerData.get(uuid);
    }

    public PendingPlayerLevelUp getPendingLevelUp(UUID uuid) {
        PendingPlayerLevelUp pending = pendingLevelUps.get(uuid);
        if (pending != null && pending.isExpired()) {
            pendingLevelUps.remove(uuid);
            return null;
        }
        return pending;
    }

    public boolean hasPendingLevelUp(UUID uuid) {
        return getPendingLevelUp(uuid) != null;
    }

    public static int getXPForNextLevel(int level) {
        return (int) (100 * Math.pow(level, 1.5));
    }

    // ==================== PERSISTENZ ====================

    public void saveStats() {
        try {
            JsonObject root = new JsonObject();
            JsonObject players = new JsonObject();

            for (Map.Entry<UUID, PlayerData> entry : playerData.entrySet()) {
                JsonObject pData = new JsonObject();
                pData.addProperty("xp", entry.getValue().xp);
                pData.addProperty("level", entry.getValue().level);
                pData.add("stats", entry.getValue().stats.toJson());
                players.add(entry.getKey().toString(), pData);
            }

            root.add("players", players);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(com.chaosstream.util.DataFiles.world(SAVE_FILE))) {
                GSON.toJson(root, writer);
            }
        } catch (IOException e) {
            LOGGER.error("Fehler beim Speichern von player-stats.json", e);
        }
    }

    private void loadStats() {
        File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
        if (!file.exists()) return;

        try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null || !root.has("players")) return;

            JsonObject players = root.getAsJsonObject("players");
            for (String uuidStr : players.keySet()) {
                JsonObject pData = players.getAsJsonObject(uuidStr);
                UUID uuid = UUID.fromString(uuidStr);

                PlayerData data = new PlayerData();
                data.xp = pData.has("xp") ? pData.get("xp").getAsInt() : 0;
                data.level = pData.has("level") ? pData.get("level").getAsInt() : 1;
                if (pData.has("stats")) {
                    data.stats = PlayerStatContainer.fromJson(pData.getAsJsonObject("stats"));
                }
                playerData.put(uuid, data);
            }
            LOGGER.info("{} Spieler-Stats geladen", playerData.size());
        } catch (Exception e) {
            LOGGER.error("Fehler beim Laden von player-stats.json", e);
        }
    }

    // ==================== INNER CLASS ====================

    private PlayerData getOrCreate(UUID uuid, String name) {
        return playerData.computeIfAbsent(uuid, k -> new PlayerData());
    }

    /**
     * Spieler-Datensatz
     */
    public static class PlayerData {
        public int xp = 0;
        public int level = 1;
        public PlayerStatContainer stats = new PlayerStatContainer();
    }
}
