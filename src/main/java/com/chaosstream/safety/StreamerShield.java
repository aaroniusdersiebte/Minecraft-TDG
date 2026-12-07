package com.chaosstream.safety;

import com.chaosstream.boss.BossFightManager;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MS3: Schutzschild für den Streamer gegen Troll-Commands.
 * <ul>
 *   <li>Nach Teleport sofort, nach dem ersten Treffer von Zuschauer-TNT: {@code shield_ticks}
 *       Unverwundbarkeit (verhindert Kettentode durch weitere TNT, Fallschaden, Mobs am Ziel).</li>
 *   <li>Teleport nur auf sicheren Boden (kein Lava/Wasser/Ozean, keine Luft, kein Netherdach).</li>
 *   <li>TNT gesperrt bei aktivem Bosskampf oder wenn der Spieler unter {@code tnt_min_health_percent} HP hat.</li>
 * </ul>
 */
public final class StreamerShield {
    /** Command-Tag an TNT, die von Zuschauern stammt. */
    public static final String VIEWER_TNT_TAG = "chaos_viewer_tnt";

    private static final Map<UUID, Integer> SHIELD_UNTIL_TICK = new ConcurrentHashMap<>();
    private static final Random RANDOM = new Random();
    private static final int TELEPORT_ATTEMPTS = 12;

    private StreamerShield() {
    }

    /** Aktiviert den Schild für {@code shield_ticks} ab jetzt. */
    public static void activate(ServerPlayerEntity player) {
        int ticks = StreamSafetyConfig.get().shieldTicks;
        if (ticks <= 0 || player.getServer() == null) return;
        SHIELD_UNTIL_TICK.put(player.getUuid(), player.getServer().getTicks() + ticks);
    }

    /** @return true wenn der Spieler gerade geschützt ist */
    public static boolean isShielded(ServerPlayerEntity player) {
        Integer until = SHIELD_UNTIL_TICK.get(player.getUuid());
        if (until == null || player.getServer() == null) return false;
        if (player.getServer().getTicks() >= until) {
            SHIELD_UNTIL_TICK.remove(player.getUuid());
            return false;
        }
        return true;
    }

    /**
     * Hook für ServerLivingEntityEvents.ALLOW_DAMAGE.
     *
     * @return false = Schaden verhindern
     */
    public static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
        if (!(entity instanceof ServerPlayerEntity player)) return true;
        if (isShielded(player)) return false;
        Entity direct = source.getSource();
        if (direct instanceof TntEntity tnt && tnt.getCommandTags().contains(VIEWER_TNT_TAG)) {
            // Erster TNT-Treffer geht durch (das ist der Troll), danach Schild gegen Kettenschaden
            activate(player);
        }
        return true;
    }

    /**
     * Prüft, ob Zuschauer-TNT auf diesen Spieler gerade erlaubt ist.
     *
     * @return null = erlaubt, sonst Grund als Chat-Text
     */
    public static String tntBlockReason(ServerPlayerEntity player) {
        if (player == null) return null;
        if (!BossFightManager.getInstance().isFightOver()) {
            return "TNT ist waehrend des Bosskampfs gesperrt.";
        }
        float ratio = player.getHealth() / Math.max(1f, player.getMaxHealth());
        if (ratio < StreamSafetyConfig.get().tntMinHealthPercent) {
            return "Der Streamer ist schon angeschlagen - TNT gerade gesperrt.";
        }
        return null;
    }

    /** Ziel-Spieler wie in SpawnHandler.getPlayer: Name oder erster Spieler. */
    public static ServerPlayerEntity resolvePlayer(MinecraftServer server, String name) {
        if (server == null) return null;
        if (name != null && !name.isEmpty()) {
            return server.getPlayerManager().getPlayer(name);
        }
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        return players.isEmpty() ? null : players.get(0);
    }

    /**
     * Sucht ein sicheres Teleport-Ziel im Ring [minDist, radius] um {@code center}.
     *
     * @return Fußposition (Luftblock über festem Boden) oder null, wenn nichts Sicheres gefunden wurde
     */
    public static BlockPos findSafeTeleportTarget(ServerWorld world, BlockPos center, int radius) {
        if (world.getDimension().hasCeiling()) return null; // Nether: Heightmap liefert das Dach
        int minDist = Math.max(10, Math.min(50, radius / 2));
        int span = Math.max(1, radius - minDist);
        for (int attempt = 0; attempt < TELEPORT_ATTEMPTS; attempt++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2;
            int distance = minDist + RANDOM.nextInt(span);
            int x = center.getX() + (int) (Math.cos(angle) * distance);
            int z = center.getZ() + (int) (Math.sin(angle) * distance);
            if (!world.getWorldBorder().contains(x, z)) continue;
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos feet = new BlockPos(x, y, z);
            if (isSafeStand(world, feet)) return feet;
        }
        return null;
    }

    static boolean isSafeStand(ServerWorld world, BlockPos feet) {
        if (feet.getY() <= world.getBottomY() + 1 || feet.getY() >= world.getTopY() - 2) return false;
        BlockState ground = world.getBlockState(feet.down());
        if (ground.isAir() || !ground.getFluidState().isEmpty()) return false;
        if (!ground.isSideSolidFullSquare(world, feet.down(), net.minecraft.util.math.Direction.UP)) return false;
        if (ground.isIn(BlockTags.FIRE) || ground.isIn(BlockTags.CAMPFIRES)
                || ground.isOf(net.minecraft.block.Blocks.MAGMA_BLOCK)
                || ground.isOf(net.minecraft.block.Blocks.CACTUS)
                || ground.isOf(net.minecraft.block.Blocks.POWDER_SNOW)) {
            return false;
        }
        for (BlockPos p : new BlockPos[]{feet, feet.up()}) {
            BlockState s = world.getBlockState(p);
            if (!s.getFluidState().isEmpty()) return false;
            if (!s.getCollisionShape(world, p).isEmpty()) return false;
            if (s.isIn(BlockTags.FIRE)) return false;
        }
        return true;
    }

    /** Für Server-Stop/Tests. */
    public static void clear() {
        SHIELD_UNTIL_TICK.clear();
    }
}
