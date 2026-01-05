package com.chaosstream.npc;

import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.stats.XPManager;
import com.chaosstream.util.GlowingTeamManager;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.CommandBossBar;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager für das Follower-System
 *
 * Worker-NPCs können Spielern als Follower zugewiesen werden:
 * - Folgen dem Spieler überall hin
 * - Kämpfen gegen Mobs in der Nähe
 * - Sammeln zufällige Ressourcen (25% Chance alle 2 Min)
 * - Zeigen HP + XP via BossBar an
 * - Tragen Diamantrüstung und haben HP/Regen-Buffs
 */
public class FollowerManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosStreamMod");
    private static FollowerManager instance;

    // Player UUID → Set<Worker UUID> (ein Spieler kann mehrere Follower haben)
    private final Map<UUID, Set<UUID>> playerFollowers = new ConcurrentHashMap<>();

    // Worker UUID → BossBar (HP + XP kombiniert)
    private final Map<UUID, CommandBossBar> followerBossBars = new ConcurrentHashMap<>();

    // Ressourcen-Generation
    private int generationTicks = 0;
    private static final int GENERATION_INTERVAL = 2400;  // 2 Minuten (120 Sekunden)
    private static final double RESOURCE_CHANCE = 0.25;    // 25% Chance (User-Vorgabe)

    // Max Follower pro Spieler
    private static final int MAX_FOLLOWERS_PER_PLAYER = 3;  // User-Vorgabe

    private final Random random = new Random();

    private FollowerManager() {
        // Singleton
    }

    public static FollowerManager getInstance() {
        if (instance == null) {
            instance = new FollowerManager();
        }
        return instance;
    }

    // ===========================
    // SERVER LIFECYCLE
    // ===========================

    /**
     * Wird beim Server-Start aufgerufen - cleant alle BossBars und Follower-Zuweisungen
     */
    public void onServerStart(MinecraftServer server) {
        LOGGER.info("Server-Start: Cleanup von BossBars und Follower-Zuweisungen...");

        // 1. Entferne ALLE BossBars die von dieser Mod stammen (auch persistente "Ghosts")
        removeAllBossBars(server);
        
        // 2. Clear interne Map
        followerBossBars.clear();

        // 3. Entferne alle Follower-Zuweisungen
        playerFollowers.clear();

        // 4. Reset Worker States
        NPCManager npcManager = NPCManager.getInstance();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.isFollowing()) {
                worker.setFollowerOf(null);
                worker.clearInventory();
            }
        }

        LOGGER.info("Server-Start Cleanup abgeschlossen");
    }

    /**
     * Entfernt alle BossBars der Mod (Namespace: chaosstream)
     */
    public void removeAllBossBars(MinecraftServer server) {
        if (server == null) return;
        
        List<CommandBossBar> toRemove = new ArrayList<>();
        
        // Suche alle BossBars mit unserem Namespace
        for (CommandBossBar bossBar : server.getBossBarManager().getAll()) {
            if (bossBar.getId().getNamespace().equals("chaosstream")) {
                toRemove.add(bossBar);
            }
        }
        
        // Entferne sie
        for (CommandBossBar bossBar : toRemove) {
            bossBar.clearPlayers(); // Wichtig: Erst Spieler entfernen!
            server.getBossBarManager().remove(bossBar);
        }
        
        LOGGER.info("removeAllBossBars: {} BossBars entfernt", toRemove.size());
    }

    // ===========================
    // FOLLOWER-ZUWEISUNG
    // ===========================

    /**
     * Weist einen Worker einem Spieler als Follower zu
     *
     * @param player Der Spieler dem gefolgt wird
     * @param workerUUID UUID des Workers
     * @return true wenn erfolgreich, false bei Fehler
     */
    public boolean assignFollower(ServerPlayerEntity player, UUID workerUUID) {
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC worker = npcManager.getWorkerByUUID(workerUUID);

        // 1. Validierung
        if (worker == null) {
            LOGGER.warn("assignFollower: Worker {} nicht gefunden", workerUUID);
            return false;
        }

        if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
            LOGGER.warn("assignFollower: Worker {} ist nicht ACTIVE (State: {})",
                worker.getViewerName(), worker.getState());
            return false;
        }

        if (worker.isFollowing()) {
            LOGGER.warn("assignFollower: Worker {} ist bereits ein Follower", worker.getViewerName());
            return false;
        }

        // 2. Check Max-Follower-Limit
        Set<UUID> existingFollowers = playerFollowers.computeIfAbsent(player.getUuid(), k -> ConcurrentHashMap.newKeySet());
        if (existingFollowers.size() >= MAX_FOLLOWERS_PER_PLAYER) {
            LOGGER.warn("assignFollower: Spieler {} hat bereits {} Follower (Max: {})",
                player.getName().getString(), existingFollowers.size(), MAX_FOLLOWERS_PER_PLAYER);
            return false;
        }

        // 3. Hole Entity
        CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
        if (entity == null || !entity.isAlive()) {
            LOGGER.warn("assignFollower: Worker {} hat keine Entity oder ist tot", worker.getViewerName());
            return false;
        }

        LOGGER.info("Weise Worker {} Spieler {} als Follower zu", worker.getViewerName(), player.getName().getString());

        // 4. Setze Follower-State
        worker.setFollowerOf(player.getUuid());
        existingFollowers.add(workerUUID);

        // 5. Spawne BossBar
        createBossBar(player, worker, entity);

        // 6. Wende Follower-AI an
        npcManager.applyFollowerAI(entity);

        // 7. Aktiviere goldenen Glowing-Effekt (dezent)
        GlowingTeamManager.getInstance().enableFollowerGlow(player.getServer(), entity);

        // 8. Wende HP-Buff an (+10 Max HP)
        applyHPBuff(entity);

        // 9. Heile auf volle HP (nach HP-Buff)
        entity.setHealth(entity.getMaxHealth());

        // 10. Speichere NPCs
        npcManager.saveNPCs();

        player.sendMessage(Text.literal("§a[Follower] §f" + worker.getViewerName() + " §7folgt dir jetzt!"));
        LOGGER.info("Worker {} ist jetzt Follower von {}", worker.getViewerName(), player.getName().getString());

        return true;
    }

    /**
     * Entlässt einen Follower
     *
     * @param workerUUID UUID des Workers
     * @param transferResources Sollen Ressourcen übertragen werden?
     */
    public void unassignFollower(UUID workerUUID, boolean transferResources) {
        NPCManager npcManager = NPCManager.getInstance();
        WorkerNPC worker = npcManager.getWorkerByUUID(workerUUID);

        if (worker == null || !worker.isFollowing()) {
            LOGGER.warn("unassignFollower: Worker {} ist kein Follower", workerUUID);
            return;
        }

        UUID playerUUID = worker.getFollowerOf();
        ServerPlayerEntity player = null;

        // Hole Spieler (kann null sein bei Disconnect)
        MinecraftServer server = npcManager.getEntity(worker.getEntityUUID()).getServer();
        if (server != null) {
            player = server.getPlayerManager().getPlayer(playerUUID);
        }

        LOGGER.info("Entlasse Follower {} (Transfer Ressourcen: {})", worker.getViewerName(), transferResources);

        // 1. Transfer Inventar (wenn gewünscht und Spieler online)
        if (transferResources && player != null) {
            transferInventoryToPlayer(player, workerUUID);
        }

        // 2. Teleport zu Workplace (falls Entity existiert)
        CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
        if (entity != null && entity.isAlive()) {
            // TODO: Teleport zur Workplace implementieren (benötigt WorkplaceManager)
            LOGGER.info("Teleport zu Workplace für {} (noch nicht implementiert)", worker.getViewerName());
        }

        // 3. Entferne BossBar
        CommandBossBar bossBar = followerBossBars.remove(workerUUID);
        if (bossBar != null) {
            LOGGER.info("Entferne BossBar für {} (Spieler: {})", worker.getViewerName(), bossBar.getPlayers().size());
            // Entferne BossBar von allen Spielern (wichtig!)
            bossBar.clearPlayers();
            if (server != null) {
                server.getBossBarManager().remove(bossBar);
                LOGGER.info("BossBar erfolgreich entfernt");
            } else {
                LOGGER.warn("Server ist null, kann BossBar nicht vollständig entfernen");
            }
        } else {
            LOGGER.warn("Keine BossBar gefunden für {} (UUID: {})", worker.getViewerName(), workerUUID);
        }

        // 4. Setze followerOf auf null, clear Inventar
        worker.setFollowerOf(null);
        worker.clearInventory();

        // 5. Remove Follower-Glowing + HP-Buff
        if (entity != null) {
            GlowingTeamManager.getInstance().disableFollowerGlow(server, entity);
            removeHPBuff(entity);
        }

        // 6. Wende normale AI an (Work/Combat je nach Tageszeit)
        if (entity != null && server != null) {
            long timeOfDay = server.getOverworld().getTimeOfDay() % 24000;
            boolean isDay = timeOfDay < 13000 || timeOfDay > 23000;

            if (isDay) {
                npcManager.applyWorkModeAI(entity, worker.getNpcClass());
                LOGGER.info("Tag-AI angewandt für {}", worker.getViewerName());
            } else {
                npcManager.applyCombatModeAI(entity, worker.getNpcClass());
                LOGGER.info("Nacht-AI angewandt für {}", worker.getViewerName());
            }
        }

        // 7. Entferne aus playerFollowers Map
        Set<UUID> followers = playerFollowers.get(playerUUID);
        if (followers != null) {
            followers.remove(workerUUID);
            if (followers.isEmpty()) {
                playerFollowers.remove(playerUUID);
            }
        }

        // 8. Speichere NPCs
        npcManager.saveNPCs();

        if (player != null) {
            player.sendMessage(Text.literal("§a[Follower] §f" + worker.getViewerName() + " §7wurde entlassen!"));
        }

        LOGGER.info("Follower {} entlassen", worker.getViewerName());
    }

    // ===========================
    // BUFFS (Glowing wird via GlowingTeamManager gehandhabt)
    // ===========================

    /**
     * Wendet HP-Buff an (+10 Max HP)
     */
    private void applyHPBuff(CustomWorkerEntity entity) {
        EntityAttributeInstance healthAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (healthAttr != null) {
            UUID modifierUUID = UUID.nameUUIDFromBytes("follower_hp_buff".getBytes());
            EntityAttributeModifier hpMod = new EntityAttributeModifier(
                modifierUUID,
                "follower_hp_buff",
                10.0,  // +10 HP (User-Vorgabe)
                EntityAttributeModifier.Operation.ADDITION
            );

            // Remove old if exists
            healthAttr.removeModifier(modifierUUID);
            healthAttr.addPersistentModifier(hpMod);

            LOGGER.debug("HP-Buff (+10) angewandt für {}", entity.getCustomName());
        }
    }

    /**
     * Entfernt HP-Buff
     */
    private void removeHPBuff(CustomWorkerEntity entity) {
        EntityAttributeInstance healthAttr = entity.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (healthAttr != null) {
            UUID modifierUUID = UUID.nameUUIDFromBytes("follower_hp_buff".getBytes());
            healthAttr.removeModifier(modifierUUID);
        }
    }

    // ===========================
    // BOSS BAR MANAGEMENT
    // ===========================

    /**
     * Erstellt BossBar für Follower
     * Format: "[Lv. X] ViewerName - HP: 25/30 | XP: 450/559"
     */
    private void createBossBar(ServerPlayerEntity player, WorkerNPC worker, CustomWorkerEntity entity) {
        String barId = "follower_" + worker.getUuid();
        CommandBossBar bossBar = player.getServer().getBossBarManager().add(
            net.minecraft.util.Identifier.of("chaosstream", barId),
            Text.literal(formatBossBarTitle(worker, entity))
        );

        bossBar.setColor(BossBar.Color.BLUE);  // XP-Fokus
        bossBar.setStyle(BossBar.Style.PROGRESS);
        bossBar.addPlayer(player);  // Nur Owner sieht BossBar

        // Setze Prozent basierend auf XP
        float xpPercent = (float) worker.getXP() / worker.getXPForNextLevel();
        bossBar.setPercent(Math.min(xpPercent, 1.0f));

        followerBossBars.put(worker.getUuid(), bossBar);
        LOGGER.debug("BossBar erstellt für {}", worker.getViewerName());
    }

    /**
     * Formatiert BossBar-Title
     */
    private String formatBossBarTitle(WorkerNPC worker, CustomWorkerEntity entity) {
        int currentHP = (int) entity.getHealth();
        int maxHP = (int) entity.getMaxHealth();
        int currentXP = worker.getXP();
        int nextXP = worker.getXPForNextLevel();
        int xpPercent = (int) ((float) currentXP / nextXP * 100);

        return String.format("§b[Lv. %d] §f%s §c- HP: %d/%d §7| §eXP: %d/%d §7(§a%d%%§7)",
            worker.getLevel(),
            worker.getViewerName(),
            currentHP, maxHP,
            currentXP, nextXP,
            xpPercent
        );
    }

    /**
     * Update alle BossBars (wird jede Sekunde aufgerufen)
     */
    public void updateBossBars(MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();

        for (Map.Entry<UUID, CommandBossBar> entry : followerBossBars.entrySet()) {
            UUID workerUUID = entry.getKey();
            CommandBossBar bossBar = entry.getValue();

            WorkerNPC worker = npcManager.getWorkerByUUID(workerUUID);
            if (worker == null || !worker.isFollowing()) {
                // Cleanup: Worker existiert nicht mehr oder ist kein Follower mehr
                server.getBossBarManager().remove(bossBar);
                followerBossBars.remove(workerUUID);
                continue;
            }

            CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity == null || !entity.isAlive()) {
                // Entity tot → cleanup via onFollowerDeath
                continue;
            }

            // Update Title
            bossBar.setName(Text.literal(formatBossBarTitle(worker, entity)));

            // Update Prozent (XP-Progress)
            float xpPercent = (float) worker.getXP() / worker.getXPForNextLevel();
            bossBar.setPercent(Math.min(xpPercent, 1.0f));
        }
    }

    // ===========================
    // RESSOURCEN-GENERATION
    // ===========================

    /**
     * Tick-Methode für Ressourcen-Generation (wird jedes Tick aufgerufen)
     */
    public void tickResourceGeneration(MinecraftServer server) {
        generationTicks++;

        if (generationTicks >= GENERATION_INTERVAL) {
            generateFollowerResources(server);
            generationTicks = 0;
        }
    }

    /**
     * Direkte Navigation für Follower (umgeht Brain-System)
     * Wird jedes Tick aufgerufen - steuert Follower direkt zum Spieler
     */
    public void tickFollowerMovement(MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();

        for (Map.Entry<UUID, Set<UUID>> entry : playerFollowers.entrySet()) {
            UUID playerUUID = entry.getKey();
            Set<UUID> followerUUIDs = entry.getValue();

            // Hole Spieler
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(playerUUID);
            if (player == null) continue;  // Spieler offline

            // Bewege jeden Follower zum Spieler
            for (UUID followerUUID : followerUUIDs) {
                WorkerNPC worker = npcManager.getWorkerByUUID(followerUUID);
                if (worker == null || worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                    continue;
                }

                CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
                if (entity == null || !entity.isAlive()) {
                    continue;
                }

                // WICHTIG: Überspringe Movement-Logic wenn NPC im Kampf ist!
                // Das FollowerCombatGoal soll die Kontrolle übernehmen.
                if (worker.isInCombat()) {
                    continue;
                }

                // Distanz zum Spieler checken
                double distance = entity.squaredDistanceTo(player);

                // Wenn zu weit entfernt (>10 Blöcke): Teleport
                if (distance > 100.0) {  // 10^2 = 100
                    entity.teleport(player.getX(), player.getY(), player.getZ());
                    LOGGER.debug("Teleported follower {} to player (distance was {})", worker.getViewerName(), Math.sqrt(distance));
                    continue;
                }

                // Wenn nah genug (>3 Blöcke, <10 Blöcke): Navigate zum Spieler
                if (distance > 9.0) {  // 3^2 = 9
                    entity.getNavigation().startMovingTo(player, 1.0);  // Speed 1.0
                } else {
                    // Sehr nah: Stoppe Navigation
                    entity.getNavigation().stop();
                }
            }
        }
    }

    /**
     * Generiert Ressourcen für alle Follower (25% Chance)
     */
    private void generateFollowerResources(MinecraftServer server) {
        NPCManager npcManager = NPCManager.getInstance();

        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (!worker.isFollowing() || worker.getState() != WorkerNPC.WorkerState.ACTIVE) {
                continue;
            }

            // 25% Chance
            if (random.nextDouble() < RESOURCE_CHANCE) {
                ResourceType resource = getRandomResourceForClass(worker.getNpcClass());
                int amount = 1 + random.nextInt(3);  // 1-3 Einheiten

                worker.addToInventory(resource, amount);

                // XP Award (2 XP pro Ressource)
                XPManager.getInstance().awardXP(worker.getUuid(), amount * 2, "follower_resources");

                // Chat-Message an Owner
                ServerPlayerEntity owner = server.getPlayerManager().getPlayer(worker.getFollowerOf());
                if (owner != null) {
                    sendResourceFoundMessage(owner, worker, resource, amount);
                }

                LOGGER.debug("Follower {} hat {}x {} gefunden", worker.getViewerName(), amount, resource);
            }
        }
    }

    /**
     * Gibt zufällige Ressource basierend auf Klasse zurück
     */
    private ResourceType getRandomResourceForClass(NPCClass npcClass) {
        return switch (npcClass) {
            case STONE_MINER -> random.nextBoolean() ? ResourceType.STONE : ResourceType.IRON;
            case IRON_MINER -> random.nextBoolean() ? ResourceType.IRON : ResourceType.GOLD;
            case GOLD_MINER -> random.nextBoolean() ? ResourceType.GOLD : ResourceType.STONE;
            case FARMER -> ResourceType.RAW_FOOD;
            // Verarbeiter/Supporter: Random Rohstoff
            default -> ResourceType.values()[random.nextInt(4)];  // STONE, IRON, GOLD, RAW_FOOD
        };
    }

    /**
     * Sendet Chat-Message für gefundene Ressource
     */
    private void sendResourceFoundMessage(ServerPlayerEntity owner, WorkerNPC worker, ResourceType resource, int amount) {
        String message = String.format("§a[Follower] §f%s §7hat §f%dx %s%s §7gefunden!",
            worker.getViewerName(),
            amount,
            resource.getColorCode(),
            resource.getDisplayName()
        );

        owner.sendMessage(Text.literal(message));
    }

    // ===========================
    // INVENTAR-TRANSFER
    // ===========================

    /**
     * Transferiert Follower-Inventar zu Spieler
     */
    public void transferInventoryToPlayer(ServerPlayerEntity player, UUID workerUUID) {
        WorkerNPC worker = NPCManager.getInstance().getWorkerByUUID(workerUUID);
        if (worker == null) return;

        Map<ResourceType, Integer> inventory = worker.getFollowerInventory();
        if (inventory.isEmpty()) {
            player.sendMessage(Text.literal("§7Inventar von " + worker.getViewerName() + " ist leer"));
            return;
        }

        // Füge Ressourcen zu ResourceManager hinzu
        ResourceManager rm = ResourceManager.getInstance();
        for (Map.Entry<ResourceType, Integer> entry : inventory.entrySet()) {
            rm.addResource(entry.getKey(), entry.getValue());
        }

        // Chat-Nachricht
        player.sendMessage(Text.literal("§a[Follower] " + worker.getViewerName() +
            " hat Ressourcen übertragen: " + formatInventory(inventory)));

        LOGGER.info("Inventar von {} zu {} transferiert: {}", worker.getViewerName(), player.getName().getString(), inventory);
    }

    /**
     * Formatiert Inventar für Chat-Ausgabe
     */
    private String formatInventory(Map<ResourceType, Integer> inventory) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Map.Entry<ResourceType, Integer> entry : inventory.entrySet()) {
            if (count > 0) sb.append(", ");
            sb.append(entry.getValue()).append("x ").append(entry.getKey().getDisplayName());
            count++;
        }
        return sb.toString();
    }

    // ===========================
    // DEATH & CLEANUP
    // ===========================

    /**
     * Cleanup bei Follower-Tod
     */
    public void onFollowerDeath(UUID workerUUID) {
        WorkerNPC worker = NPCManager.getInstance().getWorkerByUUID(workerUUID);
        if (worker == null) return;

        LOGGER.info("Follower {} ist gestorben - Inventar verloren!", worker.getViewerName());

        // 1. Inventar löschen (Ressourcen verloren!)
        worker.clearInventory();

        // 2. BossBar entfernen
        CommandBossBar bossBar = followerBossBars.remove(workerUUID);
        if (bossBar != null) {
            CustomWorkerEntity entity = NPCManager.getInstance().getEntity(worker.getEntityUUID());
            if (entity != null && entity.getServer() != null) {
                entity.getServer().getBossBarManager().remove(bossBar);
            }
        }

        // 3. Aus playerFollowers Map entfernen
        UUID playerUUID = worker.getFollowerOf();
        if (playerUUID != null) {
            Set<UUID> followers = playerFollowers.get(playerUUID);
            if (followers != null) {
                followers.remove(workerUUID);
                if (followers.isEmpty()) {
                    playerFollowers.remove(playerUUID);
                }
            }
        }

        // 4. followerOf auf null setzen
        worker.setFollowerOf(null);
    }

    /**
     * Cleanup bei Player-Disconnect
     */
    public void onPlayerDisconnect(UUID playerUUID) {
        Set<UUID> followers = playerFollowers.get(playerUUID);
        if (followers == null || followers.isEmpty()) return;

        LOGGER.info("Spieler {} disconnected - entlasse {} Follower", playerUUID, followers.size());

        // Entlasse alle Follower (OHNE Ressourcen-Transfer - Server-Restart-Safe)
        for (UUID workerUUID : new HashSet<>(followers)) {
            unassignFollower(workerUUID, false);  // transferResources = false
        }
    }

    // ===========================
    // UTILITY
    // ===========================

    /**
     * Gibt alle Follower eines Spielers zurück
     */
    public Set<UUID> getFollowersOf(UUID playerUUID) {
        return playerFollowers.getOrDefault(playerUUID, Collections.emptySet());
    }

    /**
     * Prüft ob ein Spieler bereits Max-Follower hat
     */
    public boolean hasMaxFollowers(UUID playerUUID) {
        Set<UUID> followers = playerFollowers.get(playerUUID);
        return followers != null && followers.size() >= MAX_FOLLOWERS_PER_PLAYER;
    }

    /**
     * Gibt eine Sammlung aller aktiven Follower-Worker zurück
     */
    public Collection<WorkerNPC> getAllFollowers() {
        Set<WorkerNPC> allFollowers = new HashSet<>();
        NPCManager npcManager = NPCManager.getInstance();
        for (Set<UUID> followerUUIDs : playerFollowers.values()) {
            for (UUID workerUUID : followerUUIDs) {
                WorkerNPC worker = npcManager.getWorkerByUUID(workerUUID);
                if (worker != null && worker.isFollowing()) {
                    allFollowers.add(worker);
                }
            }
        }
        return allFollowers;
    }
}
