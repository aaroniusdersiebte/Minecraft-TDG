package com.chaosstream.trap;

import com.chaosstream.ChaosMod;
import com.chaosstream.GameContext;
import com.chaosstream.VillageManager;
import com.chaosstream.WallBlueprintManager;
import com.chaosstream.WaveDirector;
import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceFlowTracker;
import com.chaosstream.economy.ResourceManager;
import com.chaosstream.economy.ResourceType;
import com.chaosstream.npc.HostileCache;
import com.chaosstream.overlay.EventTicker;
import com.chaosstream.util.DataFiles;
import com.chaosstream.util.SoundMix;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * MG11: Fallen vor der Mauer. Der Chat wählt die Himmelsrichtung ({@code !falle nord}), die Baumeister
 * setzen dort tagsüber Block für Block Stacheln, Barrikaden und Teerfelder (Kosten aus
 * {@code chaos-balance.json → traps}). Fallen nutzen sich ab und wirken nur auf Gegner.
 * Stand: {@code <welt>/chaosstream/traps.json}. Nur vom Server-Thread aufrufen.
 */
public final class TrapManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosMod");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String FILE = "traps.json";
    /** So lange gehört ein Bauplatz dem Baumeister, der ihn angefragt hat. */
    private static final long CLAIM_TICKS = 600;
    private static final int MAX_HEIGHT_DIFF = 5;

    /** Gespeicherte Falle (ein Block). */
    private static final class Trap {
        int x, y, z;
        TrapType type;
        int uses;

        BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    private static final class State {
        TrapSector sector;
        List<Trap> traps = new ArrayList<>();
    }

    /** Nächster Bauplatz. */
    public record BuildSite(BlockPos pos, TrapType type) {
    }

    private record Claim(UUID builder, long until) {
    }

    private final TrapVotes votes = new TrapVotes();
    private final Map<BlockPos, Claim> claims = new HashMap<>();
    private State state = new State();

    private TrapManager() {
        load();
    }

    public static TrapManager getInstance() {
        return GameContext.get(TrapManager.class, TrapManager::new);
    }

    // ===== Chat-Wahl =====

    /** Zählt eine Stimme; die Führung wird erst in {@link #applyVotes} übernommen. */
    public void vote(String viewer, TrapSector sector) {
        votes.vote(viewer, sector);
    }

    /** Übernimmt die führende Richtung und sagt einen Wechsel an. */
    public void applyVotes(MinecraftServer server) {
        TrapSector leader = votes.leader(state.sector);
        if (leader != null && leader != state.sector) setSector(server, leader);
    }

    public void setSector(MinecraftServer server, TrapSector sector) {
        state.sector = sector;
        claims.clear();
        save();
        EventTicker.add("traps", "🪤", "Baumeister sichern den " + sector.title());
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal("§6🪤 Fallenbau: §f" + sector.title() + " §7(Chat: !falle <richtung>)"), false);
        }
    }

    /** Tagesanbruch: neue Wahl, die bisherige Richtung bleibt bis zur ersten Stimme. */
    public void onDawn() {
        votes.clear();
    }

    /** Ohne Stimmen: dort bauen, wo die Verteidigung am schwächsten ist. */
    private TrapSector sectorOrDefault(BlockPos core) {
        if (state.sector == null) {
            WaveDirector.WeakestSector weakest = WaveDirector.findWeakestSector(core);
            state.sector = TrapSector.ofAngle((weakest.angleMinRad() + weakest.angleMaxRad()) / 2);
        }
        return state.sector;
    }

    // ===== Bauen =====

    /** @return nächster freie, bezahlbare Bauplatz für diesen Baumeister oder null */
    public BuildSite nextSite(ServerWorld world, UUID builder) {
        BlockPos core = corePos();
        if (core == null) return null;
        long now = world.getTime();
        claims.values().removeIf(c -> c.until() < now || c.builder().equals(builder));

        BalanceConfig config = BalanceConfig.get();
        if (state.traps.size() >= config.getInt("traps.max_total") && oldestOutside(core) == null) return null;

        for (BuildSite site : openSites(world, core)) {
            if (claims.containsKey(site.pos()) || !canAfford(config, site.type())) continue;
            claims.put(site.pos(), new Claim(builder, now + CLAIM_TICKS));
            return site;
        }
        return null;
    }

    /** Bezahlt und setzt die Falle. @return false, wenn der Platz oder die Ressourcen weg sind */
    public boolean build(ServerWorld world, BuildSite site) {
        claims.remove(site.pos());
        BlockPos core = corePos();
        BalanceConfig config = BalanceConfig.get();
        if (core == null || !canPlace(world, core, site.pos()) || !canAfford(config, site.type())) return false;
        ResourceManager resources = ResourceManager.getInstance();
        config.getResourceCost(costPath(site.type())).forEach((type, amount) -> {
            if (amount > 0 && resources.consumeResource(type, amount)) {
                ResourceFlowTracker.getInstance().recordConsumption(type, amount, "TRAP");
            }
        });
        place(world, core, site);
        return true;
    }

    /** Admin-Befehl zum Testen: ganzen Sektor sofort und kostenlos bauen. @return Anzahl gesetzter Blöcke */
    public int buildAll(ServerWorld world) {
        BlockPos core = corePos();
        if (core == null) return 0;
        List<BuildSite> sites = openSites(world, core);
        sites.forEach(site -> place(world, core, site));
        return sites.size();
    }

    private List<BuildSite> openSites(ServerWorld world, BlockPos core) {
        TrapSector sector = sectorOrDefault(core);
        List<BuildSite> sites = new ArrayList<>();
        for (TrapPlan.Unit unit : TrapPlan.units(sector, radius(world, core, sector))) {
            int x = core.getX() + unit.dx();
            int z = core.getZ() + unit.dz();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            BlockPos pos = new BlockPos(x, world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            if (canPlace(world, core, pos)) sites.add(new BuildSite(pos, unit.type()));
        }
        return sites;
    }

    /** Knapp vor der Mauer dieser Richtung, ohne Mauer im festen Abstand. */
    private double radius(ServerWorld world, BlockPos core, TrapSector sector) {
        BalanceConfig config = BalanceConfig.get();
        WallBlueprintManager.WallSector[] walls = WallBlueprintManager.getInstance().getSectorAnalysis(world, core);
        double wall = 0;
        if (walls != null) {
            for (int step = -2; step <= 2; step++) {
                double angle = sector.angle() + step * Math.PI / 16;
                wall = Math.max(wall, walls[WallBlueprintManager.sectorOf(Math.sin(angle), -Math.cos(angle))].maxRadius());
            }
        }
        return wall > 0 ? wall + config.getInt("traps.wall_offset") : config.getInt("traps.distance");
    }

    private boolean canPlace(ServerWorld world, BlockPos core, BlockPos pos) {
        if (Math.abs(pos.getY() - core.getY()) > MAX_HEIGHT_DIFF) return false;
        BlockState current = world.getBlockState(pos);
        if (!current.isReplaceable() || !current.getFluidState().isEmpty()) return false;
        return world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP);
    }

    private static boolean canAfford(BalanceConfig config, TrapType type) {
        ResourceManager resources = ResourceManager.getInstance();
        for (Map.Entry<ResourceType, Integer> cost : config.getResourceCost(costPath(type)).entrySet()) {
            if (resources.getResourceCount(cost.getKey()) < cost.getValue()) return false;
        }
        return true;
    }

    private static String costPath(TrapType type) {
        return "traps." + type.key() + ".cost";
    }

    private static Block blockOf(TrapType type) {
        return switch (type) {
            case SPIKES -> Blocks.POINTED_DRIPSTONE;
            case BARRICADE -> Blocks.SPRUCE_FENCE;
            case TAR -> Blocks.BLACK_CARPET;
        };
    }

    private void place(ServerWorld world, BlockPos core, BuildSite site) {
        BalanceConfig config = BalanceConfig.get();
        if (state.traps.size() >= config.getInt("traps.max_total")) {
            Trap old = oldestOutside(core);
            if (old == null) old = state.traps.get(0);
            state.traps.remove(old);
            removeBlock(world, old);
        }
        BlockPos pos = site.pos();
        // postProcessState: Zäune verbinden sich mit ihren Nachbarn
        world.setBlockState(pos, Block.postProcessState(blockOf(site.type()).getDefaultState(), world, pos));
        Trap trap = new Trap();
        trap.x = pos.getX();
        trap.y = pos.getY();
        trap.z = pos.getZ();
        trap.type = site.type();
        trap.uses = config.getInt("traps." + site.type().key() + ".uses");
        state.traps.add(trap);
        save();

        world.spawnParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
            8, 0.3, 0.3, 0.3, 0.02);
        world.playSound(null, pos, SoundEvents.BLOCK_WOOD_PLACE, SoundCategory.BLOCKS, SoundMix.v(0.7f), 0.9f);
    }

    /** @return älteste Falle außerhalb der gewählten Richtung (wird bei vollem Kontingent abgebaut) */
    private Trap oldestOutside(BlockPos core) {
        for (Trap trap : state.traps) {
            TrapSector sector = TrapSector.ofAngle(Math.atan2(trap.x - core.getX(), core.getZ() - trap.z));
            if (sector != state.sector) return trap;
        }
        return null;
    }

    // ===== Wirkung =====

    /** Alle 10 Ticks: Gegner an Fallen treffen, abgenutzte oder zerstörte Fallen entfernen. */
    public void tick(MinecraftServer server) {
        if (state.traps.isEmpty()) return;
        ServerWorld world = server.getOverworld();
        BlockPos core = corePos();
        if (world == null || core == null) return;

        double reach = 8;
        for (Trap trap : state.traps) {
            reach = Math.max(reach, Math.max(Math.abs(trap.x - core.getX()), Math.abs(trap.z - core.getZ())) + 4);
        }
        List<HostileEntity> mobs = HostileCache.query(world, new Box(core).expand(reach, 24, reach), null);

        BalanceConfig config = BalanceConfig.get();
        boolean removed = false;
        for (Iterator<Trap> it = state.traps.iterator(); it.hasNext(); ) {
            Trap trap = it.next();
            if (!world.isChunkLoaded(trap.x >> 4, trap.z >> 4)) continue;
            BlockPos pos = trap.pos();
            if (!world.getBlockState(pos).isOf(blockOf(trap.type))) { // von Hand/Explosion zerstört
                it.remove();
                removed = true;
                continue;
            }
            if (mobs.isEmpty() || !trigger(world, config, trap, mobs)) continue;
            if (--trap.uses <= 0) {
                it.remove();
                removed = true;
                world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, world.getBlockState(pos)),
                    trap.x + 0.5, trap.y + 0.5, trap.z + 0.5, 20, 0.3, 0.3, 0.3, 0.05);
                world.playSound(null, pos, SoundEvents.ENTITY_ITEM_BREAK, SoundCategory.BLOCKS, SoundMix.v(0.8f), 0.8f);
                removeBlock(world, trap);
            }
        }
        if (removed) save();
    }

    /** @return true, wenn mindestens ein Gegner die Falle berührt */
    private boolean trigger(ServerWorld world, BalanceConfig config, Trap trap, List<HostileEntity> mobs) {
        // Stacheln und Zäune haben Kollision, Gegner stehen daneben → Reichweite größer als der Block
        double range = switch (trap.type) {
            case SPIKES -> 1.1;
            case BARRICADE -> 1.3;
            case TAR -> 0.9;
        };
        boolean hit = false;
        for (HostileEntity mob : mobs) {
            double dx = mob.getX() - (trap.x + 0.5);
            double dz = mob.getZ() - (trap.z + 0.5);
            double reach = range + mob.getWidth() / 2 - 0.3;
            if (!mob.isAlive() || dx * dx + dz * dz > reach * reach || Math.abs(mob.getY() - trap.y) > 1.5) continue;
            hit = true;
            switch (trap.type) {
                case SPIKES -> {
                    if (mob.damage(world.getDamageSources().cactus(), (float) config.getDouble("traps.spikes.damage"))) {
                        world.spawnParticles(ParticleTypes.CRIT, mob.getX(), mob.getY() + 0.3, mob.getZ(),
                            6, 0.2, 0.2, 0.2, 0.1);
                    }
                }
                case TAR -> {
                    mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 30,
                        config.getInt("traps.tar.slowness") - 1));
                    world.spawnParticles(ParticleTypes.SQUID_INK, mob.getX(), mob.getY() + 0.1, mob.getZ(),
                        2, 0.2, 0.0, 0.2, 0.01);
                }
                case BARRICADE -> {
                    // hält nur auf und nutzt sich dabei ab
                }
            }
        }
        return hit;
    }

    // ===== Verwaltung / Anzeige =====

    /** Neues Dorf oder Admin-Befehl: alle Fallen abbauen, Wahl zurücksetzen. */
    public void clear(MinecraftServer server) {
        ServerWorld world = server.getOverworld();
        if (world != null) state.traps.forEach(trap -> removeBlock(world, trap));
        state = new State();
        votes.clear();
        claims.clear();
        save();
    }

    private static void removeBlock(ServerWorld world, Trap trap) {
        if (world.getBlockState(trap.pos()).isOf(blockOf(trap.type))) {
            world.setBlockState(trap.pos(), Blocks.AIR.getDefaultState());
        }
    }

    /** @return Abschnitt "traps" für overlay-state.json */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("sector", state.sector == null ? null : state.sector.title());
        json.addProperty("votes", state.sector == null ? 0 : votes.count(state.sector));
        json.addProperty("count", state.traps.size());
        json.addProperty("max", BalanceConfig.get().getInt("traps.max_total"));
        return json;
    }

    private static BlockPos corePos() {
        VillageManager vm = ChaosMod.getVillageManager();
        return vm != null && vm.hasVillageCore() && !vm.isGameOver() ? vm.getVillageCorePos() : null;
    }

    // ===== Persistenz =====

    public void save() {
        try (Writer writer = DataFiles.atomicWriter(DataFiles.world(FILE))) {
            GSON.toJson(state, writer);
        } catch (IOException e) {
            LOGGER.error("{} konnte nicht gespeichert werden", FILE, e);
        }
    }

    private void load() {
        state = new State();
        File file = DataFiles.world(FILE);
        if (!file.exists()) return;
        try (Reader reader = DataFiles.reader(file)) {
            State loaded = GSON.fromJson(reader, State.class);
            if (loaded != null && loaded.traps != null) {
                loaded.traps.removeIf(t -> t == null || t.type == null);
                state = loaded;
            }
        } catch (Exception e) {
            LOGGER.error("{} konnte nicht gelesen werden", FILE, e);
        }
    }
}
