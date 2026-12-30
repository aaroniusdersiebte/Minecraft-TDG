package com.chaosstream.enemy;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import com.chaosstream.ChaosMod;
import com.chaosstream.ChaosSettingsManager;
import com.chaosstream.VillageManager;
import com.chaosstream.WallBlueprintManager;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.util.SoundMix;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Zentrale Gegner-Taktik für Wellen-Mobs ("Wellen-Regie"): Rollen, Sammeln an der Spawnstelle,
 * Kommandanten-Formation, Mauer-Schwachstellen und Anti-Stuck.
 *
 * Aufbau:
 * - Zustand pro Mob ({@link MobState}) in einer Map (nur Server-Thread).
 * - {@link #tick(MinecraftServer)} läuft jeden Server-Tick, arbeitet aber nur alle 20 Ticks
 *   (Gruppen-Freigabe, Gefolge-Zuweisung, Anti-Stuck, Aufräumen).
 * - Die Goals (AttackVillageCoreGoal, SapperBreachGoal, RammbockBreachGoal) lesen ihre Ziele
 *   lazy über {@link #resolveDestination}, {@link #findHuntTarget}, {@link #getBreachAim}.
 * - Nicht registrierte Mobs (Boss, Minions, Event-Mobs, Altbestand nach Neustart) → altes Verhalten.
 */
public final class WaveTactics {
    private static final Random RANDOM = new Random();

    private static final Map<UUID, MobState> STATES = new HashMap<>();
    private static final Map<Integer, Squad> SQUADS = new HashMap<>();
    private static int nextSquadId = 1;
    private static int tickCounter = 0;
    private static boolean wasPaused = false;
    private static final double SQUAD_JOIN_RANGE = 12.0;
    private static final long HUNT_BLOCK_TICKS = 600; // 30 s keine Jagd nach Umleitung/Teleport

    // Sammeln
    private static final double RALLY_RADIUS = 4.5;
    private static final long MUSTER_MAX_TICKS = 160;      // max. 8 s sammeln
    private static final double MUSTER_QUOTA = 0.7;        // 70 % der Gruppe am Sammelpunkt

    // Kommandant
    private static final int COMMANDER_MIN_TIER = 3;
    private static final double COMMANDER_RECRUIT_RANGE = 10.0;
    private static final double LEADER_MAX_DIST = 20.0;
    private static final int MAX_FOLLOWERS = 8;

    // Jäger
    private static final double HUNT_RANGE = 32.0;
    private static final long HUNT_SCAN_INTERVAL = 40;

    // Schwachstelle / Wegpunkte
    private static final long WEAK_POINT_REFRESH = 100;    // 5 s pro Mob
    private static final double WAYPOINT_REACHED_SQ = 4.0 * 4.0;
    private static final double WEAK_POINT_OUTSIDE = 3.0;  // Anlaufpunkt 3 Blöcke vor der Lücke

    // Anti-Stuck
    private static final long STUCK_TICKS = 400;           // 20 s ohne Fortschritt → Umleitung
    private static final long TELEPORT_TICKS = 300;        // weitere 15 s → Teleport
    private static final double PROGRESS_MIN = 2.0;
    private static final int MAX_REROUTES = 2;
    private static final long BUSY_TICKS = 60;

    private WaveTactics() {}

    /**
     * Bewegungsziel aus der Taktik für AttackVillageCoreGoal.
     *
     * @param pos        Zielposition
     * @param speed      Navigations-Tempo
     * @param allowSiege true = Mauer-Belagerung (Stuck → Wall-Block angreifen) auf dem Weg erlaubt
     * @param hold       true = Ziel erreicht, stehen bleiben (Sammeln/Formation)
     */
    public record Destination(Vec3d pos, double speed, boolean allowSiege, boolean hold) {}

    /** Zustand eines registrierten Wellen-Mobs. */
    public static final class MobState {
        final UUID uuid;
        final WaveRole role;
        final int tier;
        final int squadId;
        final int flankSide;

        Vec3d flankWaypoint;
        boolean flankDone;

        UUID leaderUuid;
        double slotSide;
        double slotBack;
        int followerCount;

        BlockPos weakPoint;
        Vec3d weakApproach;
        boolean weakReached;
        long weakPointTick = Long.MIN_VALUE / 2;

        UUID huntTarget;
        long huntScanTick = Long.MIN_VALUE / 2;

        Vec3d destination;
        Vec3d trackedDest;
        double bestDist = Double.MAX_VALUE;
        long lastProgressTick = Long.MIN_VALUE;
        int stage;
        int rerouteCount;
        Vec3d reroute;
        long busyUntil;
        long nextTeleportTry;
        long huntBlockedUntil;
        int epoch; // erhöht bei Umleitung/Teleport → Goals verwerfen ihren alten Zustand

        MobState(UUID uuid, WaveRole role, int tier, int squadId) {
            this.uuid = uuid;
            this.role = role;
            this.tier = tier;
            this.squadId = squadId;
            this.flankSide = RANDOM.nextBoolean() ? 1 : -1;
        }

        /** @return Rolle des Mobs */
        public WaveRole getRole() {
            return role;
        }
    }

    private static final class Squad {
        final BlockPos rally;
        long startTick;
        final Set<UUID> members = new HashSet<>();

        Squad(BlockPos rally, long startTick) {
            this.rally = rally;
            this.startTick = startTick;
        }
    }

    // ==================== REGISTRIERUNG ====================

    /**
     * Legt eine neue Gruppe (Spawnstelle) an, deren Mitglieder sich erst sammeln.
     *
     * @param rally Sammelpunkt (Spawn-Zentrum)
     * @param time  aktuelle Weltzeit
     * @return Gruppen-ID für {@link #register}
     */
    public static int newSquad(BlockPos rally, long time) {
        int id = nextSquadId++;
        SQUADS.put(id, new Squad(rally.toImmutable(), time));
        return id;
    }

    /**
     * Registriert einen frisch gespawnten Wellen-Mob und vergibt seine Rolle.
     * Creeper (Sapper), Hexen-Supporter, Brute, Rammbock → SPECIAL (eigene Logik bleibt).
     *
     * @param mob     gespawnter Mob
     * @param squadId Gruppe aus {@link #newSquad} (≤0 = keine Sammelphase)
     * @param tier    Mob-Tier
     * @return vergebene Rolle
     */
    public static WaveRole register(MobEntity mob, int squadId, int tier) {
        if (mob == null) return null;
        WaveRole role = isSpecial(mob) ? WaveRole.SPECIAL : WaveRole.roll(tier, RANDOM);
        put(mob, role, tier, squadId);
        return role;
    }

    /**
     * Registriert einen Sonder-Mob (Kommandant/Brute/Rammbock) ohne Sammelphase.
     *
     * @param mob  gespawnter Mob
     * @param tier Mob-Tier
     */
    public static void registerSpecial(MobEntity mob, int tier) {
        if (mob == null) return;
        WaveRole role = mob.getCommandTags().contains("chaos_commander") ? WaveRole.COMMANDER : WaveRole.SPECIAL;
        // Der Gruppe an derselben Spawnstelle anschließen (Kommandant sammelt mit seinem Trupp)
        int squadId = 0;
        double bestDistSq = SQUAD_JOIN_RANGE * SQUAD_JOIN_RANGE;
        for (Map.Entry<Integer, Squad> entry : SQUADS.entrySet()) {
            double d = horizontalDistSq(mob.getPos(), Vec3d.ofBottomCenter(entry.getValue().rally));
            if (d <= bestDistSq) {
                bestDistSq = d;
                squadId = entry.getKey();
            }
        }
        put(mob, role, tier, squadId);
    }

    /** MZ9: Zuschauer-Raider jagen Verteidiger, ohne Sammelphase. */
    public static void registerHunter(MobEntity mob, int tier) {
        if (mob != null) put(mob, WaveRole.HUNTER, tier, 0);
    }

    private static void put(MobEntity mob, WaveRole role, int tier, int squadId) {
        MobState st = new MobState(mob.getUuid(), role, tier, squadId);
        st.lastProgressTick = mob.getWorld().getTime();
        STATES.put(mob.getUuid(), st);
        mob.getCommandTags().add(role.getTag());
        Squad squad = SQUADS.get(squadId);
        if (squad != null) squad.members.add(mob.getUuid());
    }

    private static boolean isSpecial(MobEntity mob) {
        Set<String> tags = mob.getCommandTags();
        return mob instanceof CreeperEntity
            || tags.contains("chaos_support")
            || tags.contains("chaos_brute")
            || tags.contains("chaos_rammbock")
            || tags.contains("chaos_commander");
    }

    /**
     * @param mob Mob
     * @return Taktik-Zustand oder null (nicht registriert → altes Verhalten)
     */
    public static MobState get(MobEntity mob) {
        return mob == null ? null : STATES.get(mob.getUuid());
    }

    /**
     * @param mob Mob
     * @return true, wenn der Mob nicht (mehr) in einer Sammelphase steckt
     */
    public static boolean isReleased(MobEntity mob) {
        MobState st = get(mob);
        return st == null || !SQUADS.containsKey(st.squadId);
    }

    // ==================== HOOKS FÜR GOALS ====================

    /**
     * Merkt das aktuelle Bewegungsziel eines Mobs (Basis für die Fortschritts-Messung im Anti-Stuck).
     *
     * @param mob  Mob
     * @param dest Ziel
     */
    public static void noteDestination(MobEntity mob, Vec3d dest) {
        MobState st = get(mob);
        if (st != null) st.destination = dest;
    }

    /**
     * Markiert den Mob als beschäftigt (Kampf, Wandangriff) → Anti-Stuck greift ~3 s nicht.
     *
     * @param mob Mob
     */
    public static void markBusy(MobEntity mob) {
        MobState st = get(mob);
        if (st != null) st.busyUntil = mob.getWorld().getTime() + BUSY_TICKS;
    }

    /**
     * Taktik-Epoche: ändert sich bei Umleitung/Teleport. Goals vergleichen sie und verwerfen dann
     * ihren alten Zustand (Wandziel, Bedrohung, Stuck-Zähler).
     *
     * @param mob Mob
     * @return Epoche oder -1 (nicht registriert)
     */
    public static int getEpoch(MobEntity mob) {
        MobState st = get(mob);
        return st == null ? -1 : st.epoch;
    }

    /**
     * Navigations-Tempo zum Core: Kommandanten mit Gefolge gehen langsamer, damit die Formation hält.
     *
     * @param mob Mob
     * @return Tempo-Faktor für startMovingTo
     */
    public static double coreSpeed(MobEntity mob) {
        MobState st = get(mob);
        return (st != null && st.role == WaveRole.COMMANDER && st.followerCount > 0) ? 0.85 : 1.0;
    }

    /**
     * Taktisches Bewegungsziel (Sammeln → Umleitung → Formation → Flanke → Schwachstelle).
     * Wird von AttackVillageCoreGoal nur bei Pfad-Updates aufgerufen.
     *
     * @param mob  Mob
     * @param core Core-Position (null → kein taktisches Ziel)
     * @return Ziel oder null (= altes Verhalten: direkt zum Core/Wachturm)
     */
    public static Destination resolveDestination(MobEntity mob, BlockPos core) {
        MobState st = get(mob);
        if (st == null || core == null || !(mob.getWorld() instanceof ServerWorld world)) return null;
        long now = world.getTime();

        // 1) Sammeln an der Spawnstelle
        Squad squad = SQUADS.get(st.squadId);
        if (squad != null) {
            Vec3d rally = Vec3d.ofBottomCenter(squad.rally);
            return new Destination(rally, 1.0, false, horizontalDistSq(mob.getPos(), rally) <= RALLY_RADIUS * RALLY_RADIUS);
        }

        // 2) Umleitung (Anti-Stuck Stufe 1)
        if (st.reroute != null) {
            if (horizontalDistSq(mob.getPos(), st.reroute) < WAYPOINT_REACHED_SQ) {
                st.reroute = null;
            } else {
                return new Destination(st.reroute, 1.1, true, false);
            }
        }

        // 3) Formation hinter dem Kommandanten
        MobEntity leader = resolveLeader(world, st, mob);
        if (leader != null) {
            Vec3d slot = formationSlot(leader, st, core);
            double d = Math.sqrt(horizontalDistSq(mob.getPos(), slot));
            double speed = d > 5.0 ? 1.3 : (d > 2.5 ? 1.05 : 0.9);
            return new Destination(slot, speed, false, d <= 1.5);
        }

        // 4) Flankierer: erst seitlicher Wegpunkt
        if (st.role == WaveRole.FLANKER && !st.flankDone) {
            if (st.flankWaypoint == null) st.flankWaypoint = computeFlankWaypoint(world, mob, st, core);
            if (st.flankWaypoint == null || horizontalDistSq(mob.getPos(), st.flankWaypoint) < WAYPOINT_REACHED_SQ) {
                st.flankDone = true;
            } else {
                return new Destination(st.flankWaypoint, 1.1, true, false);
            }
        }

        // 5) CORE/Kommandant/Rammbock: schwächste Mauerstelle anlaufen
        if (st.role == WaveRole.CORE || st.role == WaveRole.COMMANDER
            || mob.getCommandTags().contains("chaos_rammbock")) {
            refreshWeakPoint(world, mob, st, core, now);
            if (st.weakApproach != null && !st.weakReached) {
                if (horizontalDistSq(mob.getPos(), st.weakApproach) < WAYPOINT_REACHED_SQ) {
                    st.weakReached = true;
                } else {
                    return new Destination(st.weakApproach, coreSpeed(mob), true, false);
                }
            }
        }
        return null;
    }

    /**
     * Jäger-Ziel: nächster Worker-NPC oder Spieler in {@value #HUNT_RANGE} Blöcken (Scan alle 2 s).
     *
     * @param mob Mob
     * @return Ziel oder null (keine Jäger-Rolle / niemand in Reichweite → Core)
     */
    public static LivingEntity findHuntTarget(MobEntity mob) {
        MobState st = get(mob);
        if (st == null || st.role != WaveRole.HUNTER || !isReleased(mob)) return null;
        if (!(mob.getWorld() instanceof ServerWorld world)) return null;
        long now = world.getTime();
        if (now < st.huntBlockedUntil) return null;

        if (now - st.huntScanTick < HUNT_SCAN_INTERVAL) {
            if (st.huntTarget == null) return null;
            Entity cached = world.getEntity(st.huntTarget);
            if (cached instanceof LivingEntity living && living.isAlive()
                && mob.squaredDistanceTo(living) < HUNT_RANGE * HUNT_RANGE * 2.25) {
                return living;
            }
            st.huntTarget = null;
            return null;
        }
        st.huntScanTick = now;

        List<LivingEntity> candidates = world.getEntitiesByClass(LivingEntity.class,
            mob.getBoundingBox().expand(HUNT_RANGE), WaveTactics::isHuntable);
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity candidate : candidates) {
            double d = mob.squaredDistanceTo(candidate);
            if (d < bestDist) {
                bestDist = d;
                best = candidate;
            }
        }
        st.huntTarget = best != null ? best.getUuid() : null;
        return best;
    }

    private static boolean isHuntable(LivingEntity entity) {
        if (!entity.isAlive()) return false;
        if (entity instanceof CustomWorkerEntity) return true;
        return entity instanceof PlayerEntity player && !player.isCreative() && !player.isSpectator();
    }

    /**
     * Zielpunkt für Sapper/Rammbock-Raycasts: die schwächste Mauerstelle (sofern vorhanden und
     * mehr als 5 Blöcke entfernt), sonst der Core.
     *
     * @param mob  Mob
     * @param core Core-Position
     * @return Ziel für den Raycast / die Navigation
     */
    public static BlockPos getBreachAim(MobEntity mob, BlockPos core) {
        if (core == null || !(mob.getWorld() instanceof ServerWorld world)) return core;
        MobState st = get(mob);
        BlockPos weak;
        if (st != null) {
            refreshWeakPoint(world, mob, st, core, world.getTime());
            weak = st.weakPoint;
        } else {
            weak = computeWeakPoint(world, mob, core);
        }
        if (weak == null || mob.getBlockPos().getSquaredDistance(weak) < 25.0) return core;
        return weak;
    }

    // ==================== ZENTRALER TICK ====================

    /**
     * Wellen-Regie-Tick (aus ChaosMod, jeden Server-Tick; Arbeit nur alle 20 Ticks):
     * Aufräumen, Gruppen-Freigabe, Gefolge-Zuweisung, Anti-Stuck.
     *
     * @param server Minecraft-Server
     */
    public static void tick(MinecraftServer server) {
        if (++tickCounter < 20) return;
        tickCounter = 0;
        if (STATES.isEmpty()) {
            SQUADS.clear();
            return;
        }
        ServerWorld world = server.getOverworld();
        if (world == null) return;
        long now = world.getTime();

        if (ChaosSettingsManager.getInstance().isPaused()) {
            wasPaused = true;
            return;
        }
        if (wasPaused) {
            // Nach der Pause: Timer neu starten, sonst würden alle Mobs sofort umgeleitet/freigegeben
            wasPaused = false;
            for (MobState st : STATES.values()) st.lastProgressTick = now;
            for (Squad squad : SQUADS.values()) squad.startTick = now;
        }

        // Aufräumen: tote/despawnte Mobs entfernen
        Map<UUID, MobEntity> living = new HashMap<>();
        Iterator<Map.Entry<UUID, MobState>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, MobState> entry = it.next();
            Entity entity = world.getEntity(entry.getKey());
            if (entity instanceof MobEntity mob && mob.isAlive()) {
                living.put(entry.getKey(), mob);
            } else {
                it.remove();
            }
        }

        tickSquads(living, now);

        VillageManager vm = ChaosMod.getVillageManager();
        BlockPos core = (vm != null && vm.hasVillageCore() && !vm.isGameOver()) ? vm.getVillageCorePos() : null;
        if (core == null) return;

        tickCommanders(world, living);

        for (Map.Entry<UUID, MobEntity> entry : living.entrySet()) {
            MobState st = STATES.get(entry.getKey());
            if (st != null) tickAntiStuck(world, entry.getValue(), st, core, now);
        }
    }

    /** Gibt Gruppen frei, sobald 70 % am Sammelpunkt sind oder 8 s vergangen sind. */
    private static void tickSquads(Map<UUID, MobEntity> living, long now) {
        Iterator<Map.Entry<Integer, Squad>> it = SQUADS.entrySet().iterator();
        while (it.hasNext()) {
            Squad squad = it.next().getValue();
            squad.members.removeIf(uuid -> !living.containsKey(uuid));
            if (squad.members.isEmpty() || now - squad.startTick >= MUSTER_MAX_TICKS) {
                it.remove();
                continue;
            }
            Vec3d rally = Vec3d.ofBottomCenter(squad.rally);
            int inside = 0;
            for (UUID uuid : squad.members) {
                if (horizontalDistSq(living.get(uuid).getPos(), rally) <= RALLY_RADIUS * RALLY_RADIUS) inside++;
            }
            if (inside >= Math.ceil(squad.members.size() * MUSTER_QUOTA)) {
                it.remove(); // freigegeben: Gruppe rückt gemeinsam vor
            }
        }
    }

    /** Ab Tier 3: Mobs um einen Kommandanten schließen sich seiner Formation an. */
    private static void tickCommanders(ServerWorld world, Map<UUID, MobEntity> living) {
        List<MobEntity> commanders = new ArrayList<>();
        for (Map.Entry<UUID, MobEntity> entry : living.entrySet()) {
            MobState st = STATES.get(entry.getKey());
            if (st != null && st.role == WaveRole.COMMANDER) {
                st.followerCount = 0;
                if (st.tier >= COMMANDER_MIN_TIER) commanders.add(entry.getValue());
            }
        }

        // Bestehendes Gefolge zählen / ungültige Anführer lösen
        for (Map.Entry<UUID, MobEntity> entry : living.entrySet()) {
            MobState st = STATES.get(entry.getKey());
            if (st == null || st.leaderUuid == null) continue;
            MobEntity leader = living.get(st.leaderUuid);
            MobState leaderState = leader != null ? STATES.get(st.leaderUuid) : null;
            if (leaderState == null || leader.squaredDistanceTo(entry.getValue()) > LEADER_MAX_DIST * LEADER_MAX_DIST) {
                st.leaderUuid = null;
            } else {
                leaderState.followerCount++;
            }
        }

        for (MobEntity commander : commanders) {
            MobState cst = STATES.get(commander.getUuid());
            if (cst.followerCount >= MAX_FOLLOWERS) continue;
            List<MobEntity> nearby = world.getEntitiesByClass(MobEntity.class,
                commander.getBoundingBox().expand(COMMANDER_RECRUIT_RANGE),
                m -> m != commander && m.isAlive());
            for (MobEntity candidate : nearby) {
                if (cst.followerCount >= MAX_FOLLOWERS) break;
                MobState st = STATES.get(candidate.getUuid());
                if (st == null || st.leaderUuid != null) continue;
                if (st.role != WaveRole.CORE && st.role != WaveRole.FLANKER) continue;
                if (SQUADS.containsKey(st.squadId)) continue; // noch in der Sammelphase
                int slot = cst.followerCount++;
                st.leaderUuid = commander.getUuid();
                st.slotSide = ((slot % 3) - 1) * 2.5;      // links / mitte / rechts
                st.slotBack = 2.0 + (slot / 3) * 1.5;      // 2 - 5 Blöcke hinter dem Kommandanten
                st.flankDone = true;                        // Formation ersetzt den Flankenlauf
            }
        }
    }

    private static MobEntity resolveLeader(ServerWorld world, MobState st, MobEntity mob) {
        if (st.leaderUuid == null) return null;
        Entity entity = world.getEntity(st.leaderUuid);
        if (entity instanceof MobEntity leader && leader.isAlive()
            && leader.squaredDistanceTo(mob) <= LEADER_MAX_DIST * LEADER_MAX_DIST) {
            return leader;
        }
        st.leaderUuid = null;
        return null;
    }

    /** Formationsplatz relativ zur Marschrichtung des Kommandanten (Richtung Core). */
    private static Vec3d formationSlot(MobEntity leader, MobState st, BlockPos core) {
        double dx = core.getX() + 0.5 - leader.getX();
        double dz = core.getZ() + 0.5 - leader.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.01) return leader.getPos();
        dx /= len;
        dz /= len;
        double px = -dz;
        double pz = dx;
        return new Vec3d(
            leader.getX() - dx * st.slotBack + px * st.slotSide,
            leader.getY(),
            leader.getZ() - dz * st.slotBack + pz * st.slotSide);
    }

    // ==================== SCHWACHSTELLE / WEGPUNKTE ====================

    private static void refreshWeakPoint(ServerWorld world, MobEntity mob, MobState st, BlockPos core, long now) {
        if (now - st.weakPointTick < WEAK_POINT_REFRESH) return;
        st.weakPointTick = now;
        BlockPos weak = computeWeakPoint(world, mob, core);
        if (weak == null) {
            st.weakPoint = null;
            st.weakApproach = null;
            st.weakReached = false;
            return;
        }
        if (st.weakPoint == null || st.weakPoint.getSquaredDistance(weak) > 16.0) {
            st.weakReached = false; // neue Schwachstelle → neu anlaufen
        }
        st.weakPoint = weak;
        st.weakApproach = approachPoint(world, weak, core);
    }

    /**
     * Schwächster Mauer-Sektor aus Sicht des Mobs: viele fehlende Blöcke, Abzug für weit entfernte
     * Sektoren (damit Mobs nicht immer um die ganze Basis laufen).
     */
    private static BlockPos computeWeakPoint(ServerWorld world, MobEntity mob, BlockPos core) {
        WallBlueprintManager.WallSector[] sectors = WallBlueprintManager.getInstance().getSectorAnalysis(world, core);
        if (sectors == null) return null;
        int count = WallBlueprintManager.SECTOR_COUNT;
        int mobSector = WallBlueprintManager.sectorOf(mob.getX() - (core.getX() + 0.5), mob.getZ() - (core.getZ() + 0.5));

        BlockPos best = null;
        double bestScore = 0;
        for (WallBlueprintManager.WallSector sector : sectors) {
            if (sector.missing() <= 0 || sector.nearestMissing() == null) continue;
            int diff = Math.abs(sector.index() - mobSector);
            diff = Math.min(diff, count - diff); // 0 .. count/2
            double score = sector.missing() * (1.0 - 0.6 * diff / (count / 2.0));
            if (score > bestScore) {
                bestScore = score;
                best = sector.nearestMissing();
            }
        }
        return best;
    }

    /** Anlaufpunkt einige Blöcke außerhalb der Lücke (vom Core weg). */
    private static Vec3d approachPoint(ServerWorld world, BlockPos weak, BlockPos core) {
        double dx = weak.getX() - core.getX();
        double dz = weak.getZ() - core.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.01) return Vec3d.ofBottomCenter(weak);
        int x = (int) Math.floor(weak.getX() + 0.5 + dx / len * WEAK_POINT_OUTSIDE);
        int z = (int) Math.floor(weak.getZ() + 0.5 + dz / len * WEAK_POINT_OUTSIDE);
        int y = world.isChunkLoaded(x >> 4, z >> 4)
            ? world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z)
            : weak.getY();
        return new Vec3d(x + 0.5, y, z + 0.5);
    }

    /** Seitlicher Wegpunkt: 90° versetzt auf einem Ring um den Core (außerhalb der Mauer). */
    private static Vec3d computeFlankWaypoint(ServerWorld world, MobEntity mob, MobState st, BlockPos core) {
        double dx = mob.getX() - (core.getX() + 0.5);
        double dz = mob.getZ() - (core.getZ() + 0.5);
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 12.0) return null;
        double radius = Math.min(dist, Math.max(dist * 0.6, maxWallRadius(world, core) + 6.0));
        double angle = Math.atan2(dz, dx) + st.flankSide * Math.PI / 2.0;
        return ringPoint(world, core, angle, radius);
    }

    private static Vec3d ringPoint(ServerWorld world, BlockPos core, double angle, double radius) {
        int x = (int) Math.floor(core.getX() + 0.5 + Math.cos(angle) * radius);
        int z = (int) Math.floor(core.getZ() + 0.5 + Math.sin(angle) * radius);
        int y = world.isChunkLoaded(x >> 4, z >> 4)
            ? world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z)
            : core.getY();
        return new Vec3d(x + 0.5, y, z + 0.5);
    }

    private static double maxWallRadius(ServerWorld world, BlockPos core) {
        WallBlueprintManager.WallSector[] sectors = WallBlueprintManager.getInstance().getSectorAnalysis(world, core);
        if (sectors == null) return 0;
        double max = 0;
        for (WallBlueprintManager.WallSector sector : sectors) max = Math.max(max, sector.maxRadius());
        return max;
    }

    /** Mauer-Radius in Richtung des Winkels (Sektor + Nachbarn, damit Ecken sicher außen liegen). */
    private static double wallRadiusAt(WallBlueprintManager.WallSector[] sectors, double dx, double dz) {
        if (sectors == null) return 0;
        int count = WallBlueprintManager.SECTOR_COUNT;
        int s = WallBlueprintManager.sectorOf(dx, dz);
        return Math.max(sectors[s].maxRadius(),
            Math.max(sectors[(s + 1) % count].maxRadius(), sectors[(s + count - 1) % count].maxRadius()));
    }

    // ==================== ANTI-STUCK ====================

    private static void tickAntiStuck(ServerWorld world, MobEntity mob, MobState st, BlockPos core, long now) {
        // Sammelphase / Formation: kein eigener Fortschritt nötig (Anführer wird selbst überwacht)
        if (SQUADS.containsKey(st.squadId) || st.leaderUuid != null) {
            resetProgress(st, now);
            return;
        }

        Vec3d dest = st.reroute != null ? st.reroute
            : (st.destination != null ? st.destination : core.toCenterPos());
        double d = mob.getPos().distanceTo(dest);
        if (st.trackedDest == null || st.trackedDest.squaredDistanceTo(dest) > 16.0) {
            // Ziel gewechselt: neue Basis, Timer läuft aber weiter (kein Endlos-Pendeln)
            st.trackedDest = dest;
            st.bestDist = d;
        }

        if (isBusy(mob, st, now)) {
            st.lastProgressTick = now;
            st.bestDist = Math.min(st.bestDist, d);
            return;
        }

        if (st.bestDist - d >= PROGRESS_MIN) {
            st.bestDist = d;
            st.lastProgressTick = now;
            if (st.reroute == null) st.stage = 0;
            return;
        }

        long idle = now - st.lastProgressTick;
        if (st.stage == 0 && idle >= STUCK_TICKS) {
            if (st.rerouteCount < MAX_REROUTES) {
                st.reroute = computeReroute(world, mob, core);
                st.rerouteCount++;
                st.stage = 1;
                st.lastProgressTick = now;
                st.trackedDest = null;
                st.epoch++;
                st.huntBlockedUntil = now + HUNT_BLOCK_TICKS;
                st.huntTarget = null;
                mob.getNavigation().stop();
                ChaosMod.LOGGER.debug("Anti-Stuck: {} umgeleitet nach {}", mob.getName().getString(), st.reroute);
            } else {
                tryTeleport(world, mob, st, core, now);
            }
        } else if (st.stage == 1 && idle >= TELEPORT_TICKS) {
            tryTeleport(world, mob, st, core, now);
        }
    }

    private static void resetProgress(MobState st, long now) {
        st.lastProgressTick = now;
        st.trackedDest = null;
        st.stage = 0;
    }

    private static boolean isBusy(MobEntity mob, MobState st, long now) {
        if (now < st.busyUntil) return true;
        LivingEntity target = mob.getTarget();
        if (target != null && target.isAlive()) {
            double distSq = mob.squaredDistanceTo(target);
            // Ziel hinter der Mauer zählt nicht als Kampf (sonst bleibt der Mob ewig hängen)
            if (distSq < 4.0 * 4.0 || (distSq < 16.0 * 16.0 && mob.canSee(target))) return true;
        }
        return mob.getAttacker() != null && mob.age - mob.getLastAttackedTime() < 100;
    }

    /** Umleitung: anderer Punkt auf dem Ring um den Core (60-90° seitlich versetzt). */
    private static Vec3d computeReroute(ServerWorld world, MobEntity mob, BlockPos core) {
        double dx = mob.getX() - (core.getX() + 0.5);
        double dz = mob.getZ() - (core.getZ() + 0.5);
        double dist = Math.sqrt(dx * dx + dz * dz);
        double wallR = wallRadiusAt(WallBlueprintManager.getInstance().getSectorAnalysis(world, core), dx, dz);
        double radius = Math.max(Math.min(dist * 0.85, dist), wallR > 0 ? wallR + 5.0 : 6.0);
        double offset = (Math.PI / 3.0 + RANDOM.nextDouble() * Math.PI / 6.0) * (RANDOM.nextBoolean() ? 1 : -1);
        return ringPoint(world, core, Math.atan2(dz, dx) + offset, radius);
    }

    /**
     * Teleportiert einen festsitzenden Mob auf einen sicheren Block näher am Core, aber außerhalb
     * der Mauer (fester Block darunter, 2 Luft, keine Flüssigkeit). Kein Treffer → neuer Versuch in 5 s.
     */
    private static void tryTeleport(ServerWorld world, MobEntity mob, MobState st, BlockPos core, long now) {
        if (now < st.nextTeleportTry) return;
        st.nextTeleportTry = now + 100;

        double cx = core.getX() + 0.5;
        double cz = core.getZ() + 0.5;
        double dx = mob.getX() - cx;
        double dz = mob.getZ() - cz;
        double dist = Math.sqrt(dx * dx + dz * dz);
        double baseAngle = Math.atan2(dz, dx);
        WallBlueprintManager.WallSector[] sectors = WallBlueprintManager.getInstance().getSectorAnalysis(world, core);

        double wallR = wallRadiusAt(sectors, dx, dz);
        double minR = wallR > 0 ? wallR + 3.0 : 4.0;
        double targetR = Math.max(minR, Math.min(dist - 6.0, dist * 0.7));
        boolean sideways = targetR >= dist - 1.0; // steht schon an der Mauer → seitlich versetzen

        double[] angleOffsets = sideways
            ? new double[] {Math.PI / 6, -Math.PI / 6, Math.PI / 3, -Math.PI / 3, Math.PI / 2, -Math.PI / 2}
            : new double[] {0, Math.PI / 18, -Math.PI / 18, Math.PI / 9, -Math.PI / 9, Math.PI / 5, -Math.PI / 5};

        for (double offset : angleOffsets) {
            double angle = baseAngle + offset;
            for (int step = 0; step < 3; step++) {
                double r = targetR + step * 2.0;
                if (!sideways && r >= dist - 1.0) break;
                // Mauer-Radius auch in der Zielrichtung respektieren
                double rWall = wallRadiusAt(sectors, Math.cos(angle), Math.sin(angle));
                if (rWall > 0 && r < rWall + 3.0) r = rWall + 3.0;

                int x = (int) Math.floor(cx + Math.cos(angle) * r);
                int z = (int) Math.floor(cz + Math.sin(angle) * r);
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos feet = new BlockPos(x, y, z);
                if (Math.abs(y - mob.getY()) > 24) continue;
                if (!isSafeStand(world, feet)) continue;

                teleport(world, mob, feet);
                st.stage = 0;
                st.rerouteCount = 0;
                st.reroute = null;
                st.trackedDest = null;
                st.lastProgressTick = now;
                st.flankDone = true;
                st.weakReached = false;
                st.weakPointTick = Long.MIN_VALUE / 2;
                st.epoch++;
                st.huntBlockedUntil = now + HUNT_BLOCK_TICKS;
                st.huntTarget = null;
                return;
            }
        }
        ChaosMod.LOGGER.debug("Anti-Stuck: kein sicherer Teleport-Platz für {} gefunden", mob.getName().getString());
    }

    private static boolean isSafeStand(ServerWorld world, BlockPos feet) {
        BlockPos below = feet.down();
        BlockState ground = world.getBlockState(below);
        if (!ground.isSideSolidFullSquare(world, below, Direction.UP)) return false;
        if (!ground.getFluidState().isEmpty()) return false;
        for (BlockPos pos : new BlockPos[] {feet, feet.up()}) {
            BlockState state = world.getBlockState(pos);
            if (!state.getCollisionShape(world, pos).isEmpty()) return false;
            if (!state.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    private static void teleport(ServerWorld world, MobEntity mob, BlockPos feet) {
        Vec3d from = mob.getPos();
        world.spawnParticles(ParticleTypes.PORTAL, from.x, from.y + 1.0, from.z, 40, 0.4, 0.8, 0.4, 0.5);
        world.playSound(null, mob.getBlockPos(), SoundEvents.ENTITY_ENDERMAN_TELEPORT,
            SoundCategory.HOSTILE, SoundMix.v(0.6f), 0.8f);

        mob.getNavigation().stop();
        mob.requestTeleport(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);

        world.spawnParticles(ParticleTypes.PORTAL, feet.getX() + 0.5, feet.getY() + 1.0, feet.getZ() + 0.5,
            40, 0.4, 0.8, 0.4, 0.5);
        world.playSound(null, feet, SoundEvents.ENTITY_ENDERMAN_TELEPORT,
            SoundCategory.HOSTILE, SoundMix.v(0.6f), 1.0f);
        ChaosMod.LOGGER.debug("Anti-Stuck: {} teleportiert nach {}", mob.getName().getString(), feet);
    }

    private static double horizontalDistSq(Vec3d a, Vec3d b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /** MP9: Zustand des letzten Serverlaufs verwerfen. */
    public static void reset() {
        STATES.clear();
        SQUADS.clear();
        nextSquadId = 1;
        tickCounter = 0;
        wasPaused = false;
    }
}
