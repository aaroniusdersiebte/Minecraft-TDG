package com.chaosstream;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.npc.NPCManager;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Nacht-Regie: bündelt die Nacht-übergreifenden Spielmechaniken.
 * <ul>
 *   <li>MG1 Balancing-Telemetrie (über {@link BalancingTelemetry})</li>
 *   <li>MG2 Sanfter Einstieg: erste Nächte nach Serverstart max. Tier 3</li>
 *   <li>MG3 Comeback (über {@link ComebackManager}): −1 Tier nach verheerender Nacht</li>
 *   <li>MG6 Nacht-Themen (Untote/Spinnen/Blutmond)</li>
 *   <li>MG7 Boss-Ankündigung mit Countdown-Bossbar</li>
 * </ul>
 * Wird einmal pro Server-Tick aus ChaosMod getickt; erkennt Tageszeit-Übergänge selbst.
 * Nur Server-Thread.
 */
public final class NightDirector {
    private static final Logger LOGGER = LoggerFactory.getLogger("NightDirector");
    private static final Random RANDOM = new Random();

    // === Tageszeit (identisch zu DayNightManager/WaveManager) ===
    private static final long SUNSET_TICK = 12000;
    private static final long NIGHT_START_TICK = 13000;
    private static final long DAY_START_TICK = 23000;

    // === MG2/MG6: Aufwärmnächte + Themen-Chance: chaos-balance.json ("themes") ===
    /** Partikel-Intervall des Blutmonds (Ticks). */
    private static final int BLOOD_MOON_PARTICLE_INTERVAL = 10;
    private static final DustParticleEffect BLOOD_DUST = new DustParticleEffect(new Vector3f(0.75f, 0.0f, 0.0f), 2.0f);

    // === MG7: Boss-Ankündigung (Schwellen: chaos-balance.json "waves") ===
    private static final int BOSS_BAR_UPDATE_INTERVAL = 20;

    // === Sitzungs-Zustand (flüchtig, Reset bei neuem Server) ===
    private MinecraftServer lastServer = null;
    private boolean initialized = false;
    private boolean wasNight = false;
    private boolean sunsetHandled = false;
    private boolean wasCheckInProgress = false;
    private int nightsThisSession = 0;

    // Aktuelle / kommende Nacht
    private boolean warmupTonight = false;
    private NightTheme upcomingTheme = NightTheme.NONE;
    private NightTheme currentTheme = NightTheme.NONE;
    private NightTheme lastTheme = NightTheme.NONE;
    private BalanceConfig nightBalance = BalanceConfig.get(); // MP8: Stand beim Nachtbeginn

    // Boss-Ankündigung
    private ServerBossBar bossAnnounceBar = null;
    private boolean bossAnnounced = false;
    private long bossBarTotalTicks = 1;

    // Telemetrie
    private final BalancingTelemetry telemetry = new BalancingTelemetry();
    private int lastSeenWave = 0;
    private long tickCounter = 0;

    private NightDirector() {
    }

    public static NightDirector getInstance() {
        return GameContext.get(NightDirector.class, NightDirector::new);
    }

    // =====================================================================
    // Tick
    // =====================================================================

    /**
     * Haupt-Tick (Server-Thread, einmal pro Server-Tick).
     */
    public void tick(MinecraftServer server) {
        try {
            doTick(server);
        } catch (Exception e) {
            // Graceful Degradation: Nacht-Regie darf nie den Server-Tick crashen
            LOGGER.error("NightDirector-Tick fehlgeschlagen", e);
        }
    }

    private void doTick(MinecraftServer server) {
        if (server != lastServer) {
            resetSession(server);
        }

        ServerWorld world = server.getOverworld();
        if (world == null) return;
        tickCounter++;

        long timeOfDay = world.getTimeOfDay() % 24000;
        boolean isNight = timeOfDay >= NIGHT_START_TICK && timeOfDay <= DAY_START_TICK;
        boolean checkInProgress = ChaosCheckManager.getInstance().isCheckInProgress();

        if (!initialized) {
            initialized = true;
            wasNight = isNight;
            wasCheckInProgress = checkInProgress;
            if (isNight) {
                onNightStart(server, world);
            } else {
                sunsetHandled = timeOfDay >= SUNSET_TICK;
                checkBossAnnouncement(server, timeOfDay);
            }
            return;
        }

        // Tag beginnt
        if (wasNight && !isNight) {
            onDayStart(server, world, timeOfDay);
        }

        // Sonnenuntergang (Chaos-Check startet parallel im DayNightManager)
        if (!isNight && timeOfDay >= SUNSET_TICK && !sunsetHandled) {
            sunsetHandled = true;
            onSunset(server);
        }

        // Chaos-Check abgeschlossen → Boss-Ankündigung bestätigen/entwarnen
        if (wasCheckInProgress && !checkInProgress) {
            onChaosCheckFinished(server);
        }

        // Nacht beginnt
        if (!wasNight && isNight) {
            onNightStart(server, world);
        }

        if (isNight) {
            tickNight(server, world);
        } else if (bossAnnounceBar != null && tickCounter % BOSS_BAR_UPDATE_INTERVAL == 0) {
            updateBossBar(server, timeOfDay);
        }

        wasNight = isNight;
        wasCheckInProgress = checkInProgress;
    }

    private void resetSession(MinecraftServer server) {
        lastServer = server;
        initialized = false;
        nightsThisSession = 0;
        warmupTonight = false;
        upcomingTheme = NightTheme.NONE;
        currentTheme = NightTheme.NONE;
        lastTheme = NightTheme.NONE;
        bossAnnounced = false;
        removeBossBar();
        ComebackManager.getInstance().reset();
        LOGGER.info("NightDirector: neue Server-Session - {} Aufwärmnächte aktiv", warmupNights());
    }

    // =====================================================================
    // Übergänge
    // =====================================================================

    private void onDayStart(MinecraftServer server, ServerWorld world, long timeOfDay) {
        VillageManager vm = ChaosMod.getVillageManager();

        // MG1: spätestens jetzt die Nacht protokollieren
        if (telemetry.isRecording() && !telemetry.isWritten()) {
            writeTelemetry(world, false);
        }

        // MG3: Bilanz der Nacht (inkl. Schäden nach Wellenende)
        ComebackManager comeback = ComebackManager.getInstance();
        comeback.onDayStart();
        if (telemetry.isRecording() && vm != null) {
            telemetry.trackCoreHp(vm.getCoreHP());
            comeback.evaluateNight(server, telemetry.getCoreLost(), telemetry.getCoreMax(),
                NightLogSummary.getNightNpcDeaths(), telemetry.getNpcCountStart());
        }
        telemetry.stopRecording();

        // Thema endet
        lastTheme = currentTheme;
        currentTheme = NightTheme.NONE;
        upcomingTheme = NightTheme.NONE;
        warmupTonight = false;
        sunsetHandled = false;
        lastSeenWave = 0;

        // MG7: Bossnacht voraussichtlich?
        checkBossAnnouncement(server, timeOfDay);
    }

    private void onSunset(MinecraftServer server) {
        int upcomingNight = nightsThisSession + 1;
        boolean finale = com.chaosstream.season.SeasonManager.getInstance().isFinaleNight();
        boolean warmup = !finale && upcomingNight <= warmupNights();

        // MG6: Thema der kommenden Nacht würfeln (nie in Aufwärmnächten, nie zweimal dasselbe)
        upcomingTheme = NightTheme.NONE;
        if (!warmup && RANDOM.nextDouble() < BalanceConfig.get().getDouble("themes.chance")) {
            List<NightTheme> candidates = new ArrayList<>();
            for (NightTheme theme : NightTheme.values()) {
                if (theme != NightTheme.NONE && theme != lastTheme) candidates.add(theme);
            }
            if (!candidates.isEmpty()) {
                upcomingTheme = candidates.get(RANDOM.nextInt(candidates.size()));
            }
        }

        if (upcomingTheme != NightTheme.NONE) {
            LOGGER.info("Nacht-Thema für Nacht {}: {}", upcomingNight, upcomingTheme);
            sendTitle(server, upcomingTheme.getColor() + "§l" + upcomingTheme.getDisplayName(),
                "§7" + upcomingTheme.getFlavorText());
            broadcast(server, upcomingTheme.getColor() + "§l☾ Heute Nacht: " + upcomingTheme.getDisplayName() + "! §r§7"
                + upcomingTheme.getFlavorText());
            playSound(server, SoundEvents.ENTITY_WITHER_AMBIENT, 0.6f, 0.6f);
        }
    }

    private void onChaosCheckFinished(MinecraftServer server) {
        int chaos = currentChaos() + com.chaosstream.season.SeasonManager.getInstance().chaosBonus();
        boolean bossNight = chaos >= bossChaos() || com.chaosstream.season.SeasonManager.getInstance().isFinaleNight();

        if (bossAnnounced) {
            if (bossNight) {
                broadcast(server, "§4§l☠ Bestätigt: Heute Nacht kommt der Boss! §7(Chaos " + chaos + ")");
                sendTitle(server, "§4§lBOSSNACHT", "§cBestätigt - bereitet euch vor!");
            } else {
                broadcast(server, "§a§l✔ Entwarnung: §7Das Chaos reicht heute nicht für den Boss (" + chaos + "/"
                    + bossChaos() + ").");
                bossAnnounced = false;
                removeBossBar();
            }
        } else if (bossNight) {
            // Überraschende Bossnacht durch den Chaos-Check
            broadcast(server, "§4§l☠ Der Chaos-Check ruft den Boss! §7Heute Nacht kommt Welle 5.");
            sendTitle(server, "§4§lBoss in Sicht!", "§cDas Chaos hat ihn gerufen");
        }
    }

    private void onNightStart(MinecraftServer server, ServerWorld world) {
        nightsThisSession++;
        nightBalance = BalanceConfig.get();
        boolean finale = com.chaosstream.season.SeasonManager.getInstance().isFinaleNight();
        warmupTonight = !finale && nightsThisSession <= warmupNights();
        currentTheme = warmupTonight ? NightTheme.NONE : upcomingTheme;
        upcomingTheme = NightTheme.NONE;
        lastSeenWave = 0;

        ComebackManager comeback = ComebackManager.getInstance();
        comeback.onNightStart();

        if (finale) {
            sendTitle(server, "§4§lFINALE", "§cÜbersteht diese Nacht und die Saison ist gewonnen!");
            broadcast(server, "§4§l⚔ FINALE! §r§cDer Boss kommt garantiert.");
        }

        // MG7: Countdown-Bossbar endet mit Nachtbeginn
        removeBossBar();
        bossAnnounced = false;

        // MG2: Aufwärm-Info
        if (warmupTonight) {
            broadcast(server, "§b§l❄ Aufwärmnacht " + nightsThisSession + "/" + warmupNights()
                + " §r§7– Monster gedeckelt (max. Tier " + nightBalance.getInt("themes.warmup_max_tier") + ")");
        }
        // MG3: Comeback-Info
        if (comeback.isActiveTonight()) {
            broadcast(server, "§6§l✦ Das Dorf hat sich aufgerafft: §r§eMonster heute −"
                + ComebackManager.TIER_REDUCTION + " Tier");
        }
        // MG6: Thema aktiv
        if (currentTheme != NightTheme.NONE) {
            sendTitle(server, currentTheme.getColor() + "§l" + currentTheme.getDisplayName(), "§7Die Nacht beginnt...");
        }

        // MG1: Aufzeichnung starten
        VillageManager vm = ChaosMod.getVillageManager();
        int coreHp = vm != null ? vm.getCoreHP() : 0;
        int coreMax = vm != null ? vm.getMaxCoreHP() : 0;
        int day = vm != null ? vm.getDaysSurvived() : 0;
        int npcCount = NPCManager.getInstance().getAllWorkers().size();
        telemetry.startNight(world.getTime(), day, nightsThisSession, currentTheme,
            warmupTonight, comeback.isActiveTonight(), npcCount, coreHp, coreMax);
        if (!ChaosCheckManager.getInstance().isCheckInProgress()) {
            telemetry.setChaos(currentChaos());
        }

        LOGGER.info("NightDirector: Nacht {} (Session) - Aufwärmen={}, Comeback={}, Thema={}",
            nightsThisSession, warmupTonight, comeback.isActiveTonight(), currentTheme);
    }

    private void tickNight(MinecraftServer server, ServerWorld world) {
        VillageManager vm = ChaosMod.getVillageManager();
        WaveManager wm = ChaosMod.getWaveManager();

        if (telemetry.isRecording() && !telemetry.isWritten() && vm != null) {
            int coreHp = vm.getCoreHP();
            telemetry.trackCoreHp(coreHp);

            if (wm != null) {
                int wave = wm.getCurrentWaveNumber();
                if (wave > lastSeenWave) {
                    lastSeenWave = wave;
                    if (wave == 1) telemetry.setChaos(currentChaos());
                    telemetry.onWaveReached(wave, coreHp);
                }
                if ("FINISHED".equals(wm.getCurrentPhase())) {
                    writeTelemetry(world, true);
                }
            }
            if (vm.isGameOver()) {
                writeTelemetry(world, false);
            }
        }

        // MG6: Blutmond-Atmosphäre (roter "Himmel" über Partikel)
        if (currentTheme == NightTheme.BLOOD_MOON && tickCounter % BLOOD_MOON_PARTICLE_INTERVAL == 0) {
            for (ServerPlayerEntity player : world.getPlayers()) {
                world.spawnParticles(BLOOD_DUST, player.getX(), player.getY() + 12, player.getZ(),
                    12, 14.0, 4.0, 14.0, 0.0);
            }
        }
    }

    private void writeTelemetry(ServerWorld world, boolean finished) {
        VillageManager vm = ChaosMod.getVillageManager();
        int coreHp = vm != null ? vm.getCoreHP() : 0;
        boolean gameOver = vm != null && vm.isGameOver();
        telemetry.writeNight(world.getTime(), finished, coreHp, gameOver, currentChaos());
    }

    // =====================================================================
    // MG7: Boss-Ankündigung
    // =====================================================================

    private void checkBossAnnouncement(MinecraftServer server, long timeOfDay) {
        int chaos = currentChaos() + com.chaosstream.season.SeasonManager.getInstance().chaosBonus();
        if (chaos < BalanceConfig.get().getInt("waves.boss_announce_chaos")
            && !com.chaosstream.season.SeasonManager.getInstance().isFinaleNight()) return;

        bossAnnounced = true;
        bossBarTotalTicks = Math.max(1, ticksUntilNight(timeOfDay));

        String hint = chaos >= bossChaos()
            ? "§7(Chaos " + chaos + " - der Chaos-Check bei Sonnenuntergang entscheidet)"
            : "§7(Chaos " + chaos + " - knapp unter " + bossChaos() + ", der Chaos-Check entscheidet)";
        sendTitle(server, "§4§lBoss in Sicht!", "§cHeute Nacht droht ein Boss");
        broadcast(server, "§4§l☠ Boss in Sicht! §r§cHeute Nacht droht eine Bossnacht. " + hint);
        broadcast(server, "§eTipp: Punkte für §6!support §esparen!");
        playSound(server, SoundEvents.ENTITY_ELDER_GUARDIAN_CURSE, 0.5f, 0.8f);

        if (bossAnnounceBar == null) {
            bossAnnounceBar = new ServerBossBar(Text.literal("§4Boss heute Nacht"),
                BossBar.Color.PURPLE, BossBar.Style.NOTCHED_10);
        }
        updateBossBar(server, timeOfDay);
        LOGGER.info("Boss-Ankündigung: Chaos {} (Schwelle {})", chaos, bossChaos());
    }

    private void updateBossBar(MinecraftServer server, long timeOfDay) {
        if (bossAnnounceBar == null) return;
        long remaining = ticksUntilNight(timeOfDay);
        long seconds = remaining / 20;
        bossAnnounceBar.setName(Text.literal(String.format("§4☠ Boss heute Nacht §7– noch §c%d:%02d",
            seconds / 60, seconds % 60)));
        bossAnnounceBar.setPercent(Math.max(0f, Math.min(1f, remaining / (float) bossBarTotalTicks)));
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            bossAnnounceBar.addPlayer(player);
        }
    }

    private void removeBossBar() {
        if (bossAnnounceBar != null) {
            bossAnnounceBar.clearPlayers();
            bossAnnounceBar = null;
        }
    }

    private static long ticksUntilNight(long timeOfDay) {
        return timeOfDay < NIGHT_START_TICK
            ? NIGHT_START_TICK - timeOfDay
            : (24000 - timeOfDay) + NIGHT_START_TICK;
    }

    // =====================================================================
    // Hooks für WaveManager
    // =====================================================================

    /**
     * MG2/MG3: Passt das berechnete Wellen-Tier (Basis + Wellenbonus) an.
     * Comeback: −1 Tier (min. 1); Aufwärmnacht: max. "themes.warmup_max_tier".
     *
     * @param tier berechnetes Tier (1-10)
     * @return angepasstes Tier
     */
    public int adjustTier(int tier) {
        int result = tier;
        if (ComebackManager.getInstance().isActiveTonight()) {
            result = Math.max(1, result - ComebackManager.TIER_REDUCTION);
        }
        if (warmupTonight) {
            result = Math.max(1, Math.min(nightBalance.getInt("themes.warmup_max_tier"), result));
        }
        return result;
    }

    /**
     * MG6: Mob-Pool des aktuellen Nacht-Themas.
     *
     * @return Mob-Typen oder null für die Standard-Auswahl
     */
    public EntityType<?>[] getThemedMobTypes(int waveNumber) {
        return currentTheme.getMobTypes(nightBalance, waveNumber);
    }

    /** MG6: Dürfen heute Nacht die kontrollierten Creeper gespawnt werden? */
    public boolean allowsCreepers() {
        return currentTheme.isCreepersAllowed();
    }

    /**
     * MG6: Nachbearbeitung eines frisch gespawnten Wellen-Mobs (Blutmond: garantiertes Affix).
     */
    public void onWaveMobSpawned(MobEntity mob) {
        if (mob == null || !currentTheme.isAffixForAll()) return;
        boolean hasAffix = mob.getCommandTags().stream().anyMatch(tag -> tag.startsWith("chaos_affix_"));
        if (hasAffix) return;
        MobAffix[] affixes = MobAffix.values();
        MobAffix.applyToMob(mob, affixes[RANDOM.nextInt(affixes.length)]);
    }

    // =====================================================================
    // Getter
    // =====================================================================

    public NightTheme getCurrentTheme() {
        return currentTheme;
    }

    public boolean isWarmupTonight() {
        return warmupTonight;
    }

    public int getNightsThisSession() {
        return nightsThisSession;
    }

    // =====================================================================
    // Hilfsfunktionen
    // =====================================================================

    private static int warmupNights() {
        return BalanceConfig.get().getInt("themes.warmup_nights");
    }

    private static int bossChaos() {
        return BalanceConfig.get().getInt("waves.boss_wave_chaos");
    }

    private static int currentChaos() {
        ChaosManager cm = ChaosMod.getChaosManager();
        return cm != null ? Math.max(0, cm.getChaosLevel()) : 0;
    }

    private static void broadcast(MinecraftServer server, String message) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.sendMessage(Text.literal(message), false);
        }
    }

    private static void sendTitle(MinecraftServer server, String title, String subtitle) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.networkHandler.sendPacket(new TitleFadeS2CPacket(10, 70, 20));
            player.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(subtitle)));
            player.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(title)));
        }
    }

    private static void playSound(MinecraftServer server, SoundEvent sound, float volume, float pitch) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            player.playSound(sound, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(volume), pitch);
        }
    }
}
