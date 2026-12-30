package com.chaosstream;

import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.chaosstream.network.ChaosFactorPacket;
import com.chaosstream.network.NetworkHandler;

import java.util.List;

/**
 * Animiert den 30-Sekunden Chaos-Check mit Sounds, Partikeln und Terminal-Animation.
 * Die Animation sendet Packets an alle Clients für das Shopping List HUD.
 *
 * Phasen-Ablauf:
 * - INTRO (3s): "CHAOS CHECK BEGINS..."
 * - DURATION (3s): Stream-Dauer reveal
 * - VIEWERS (3s): Zuschauer reveal
 * - CHAT (3s): Chat-Speed reveal
 * - LIKES_ROLL (2s): Würfel-Animation
 * - LIKES_REVEAL (3s): Ergebnis
 * - SUBS_ROLL (2s): Würfel-Animation
 * - SUBS_REVEAL (3s): Ergebnis
 * - DONATIONS_ROLL (2s): Würfel-Animation
 * - DONATIONS_REVEAL (3s): Ergebnis
 * - NPC_POWER (3s): NPC-Power-Faktor
 * - FINALE (4s): Finales Chaos
 */
public class ChaosCheckAnimator {
    private static final Logger LOGGER = LoggerFactory.getLogger("ChaosCheckAnimator");

    // Animation-Timing in Ticks (20 Ticks = 1 Sekunde)
    private static final int INTRO_DURATION = 60;          // 3 Sekunden
    private static final int FACTOR_DURATION = 60;         // 3 Sekunden pro Faktor
    private static final int DICE_ROLL_DURATION = 40;      // 2 Sekunden für Würfel
    private static final int FINALE_DURATION = 80;         // 4 Sekunden

    /**
     * Animations-Phasen
     */
    public enum AnimationPhase {
        INTRO,
        DAY_SURVIVAL,  // NEW: Tag-Faktor
        DURATION,
        VIEWERS,
        CHAT,
        LIKES_ROLL,
        LIKES_REVEAL,
        SUBS_ROLL,
        SUBS_REVEAL,
        DONATIONS_ROLL,
        DONATIONS_REVEAL,
        NPC_POWER,
        FINALE,
        COMPLETE
    }

    // State
    private AnimationPhase currentPhase = AnimationPhase.INTRO;
    private long phaseStartTick = 0;
    private long animationStartTick = 0;
    private ChaosCheckManager.ChaosCalculation calculation;

    // Animierter Chaos-Wert (steigt graduell)
    private int displayedChaos = 0;

    /**
     * Startet die Animation.
     *
     * @param server MinecraftServer
     * @param calculation Chaos-Berechnung
     */
    public void startAnimation(MinecraftServer server, ChaosCheckManager.ChaosCalculation calculation) {
        this.calculation = calculation;
        this.currentPhase = AnimationPhase.INTRO;
        this.animationStartTick = server.getOverworld().getTime();
        this.phaseStartTick = animationStartTick;
        this.displayedChaos = 0;

        LOGGER.info("Chaos-Check Animation gestartet");
    }

    /**
     * Verarbeitet einen Animations-Tick.
     *
     * @param server MinecraftServer
     * @param currentTick Aktueller Tick
     * @return true wenn Animation abgeschlossen
     */
    public boolean tick(MinecraftServer server, long currentTick) {
        if (currentPhase == AnimationPhase.COMPLETE) {
            return true;
        }

        ServerWorld world = server.getOverworld();
        List<ServerPlayerEntity> players = world.getPlayers();
        long ticksInPhase = currentTick - phaseStartTick;

        // Phase-spezifische Verarbeitung
        switch (currentPhase) {
            case INTRO -> processIntroPhase(server, world, players, ticksInPhase);
            case DAY_SURVIVAL -> processDaySurvivalPhase(server, world, players, ticksInPhase);
            case DURATION -> processFactorPhase(server, world, players, ticksInPhase, "Stream-Dauer",
                calculation.stats.streamDurationHours + "h", calculation.durationPoints, false);
            case VIEWERS -> processFactorPhase(server, world, players, ticksInPhase, "Zuschauer",
                String.valueOf(calculation.stats.viewerCount), calculation.viewerPoints, false);
            case CHAT -> processFactorPhase(server, world, players, ticksInPhase, "Chat-Speed",
                String.format("%.1f/min", calculation.stats.chatMessagesPerMinute), calculation.chatSpeedPoints, false);
            case LIKES_ROLL -> processDiceRollPhase(server, world, players, ticksInPhase, "Likes",
                String.valueOf(calculation.stats.newLikes), calculation.likePointsBase);
            case LIKES_REVEAL -> processVolatileRevealPhase(server, world, players, ticksInPhase, "Likes",
                String.valueOf(calculation.stats.newLikes), calculation.likePointsBase,
                calculation.likeDice, calculation.likePointsFinal);
            case SUBS_ROLL -> processDiceRollPhase(server, world, players, ticksInPhase, "Subs",
                String.valueOf(calculation.stats.newSubs), calculation.subPointsBase);
            case SUBS_REVEAL -> processVolatileRevealPhase(server, world, players, ticksInPhase, "Subs",
                String.valueOf(calculation.stats.newSubs), calculation.subPointsBase,
                calculation.subDice, calculation.subPointsFinal);
            case DONATIONS_ROLL -> processDiceRollPhase(server, world, players, ticksInPhase, "Spenden",
                String.format("%.2f EUR", calculation.stats.donationsEuros), calculation.donationPointsBase);
            case DONATIONS_REVEAL -> processVolatileRevealPhase(server, world, players, ticksInPhase, "Spenden",
                String.format("%.2f EUR", calculation.stats.donationsEuros), calculation.donationPointsBase,
                calculation.donationDice, calculation.donationPointsFinal);
            case NPC_POWER -> processNPCPowerPhase(server, world, players, ticksInPhase);
            case FINALE -> processFinalePhase(server, world, players, ticksInPhase);
            default -> {}
        }

        return currentPhase == AnimationPhase.COMPLETE;
    }

    // ===== PHASE-PROZESSOREN =====

    private void processIntroPhase(MinecraftServer server, ServerWorld world,
                                   List<ServerPlayerEntity> players, long ticksInPhase) {
        // Intro-Effekte
        if (ticksInPhase <= 1) {
            // Sound: Ender Dragon Growl
            playSound(world, SoundEvents.ENTITY_ENDER_DRAGON_GROWL, 1.5f, 0.8f);

            // Chat-Nachricht
            broadcastMessage(players, "");
            broadcastMessage(players, Formatting.DARK_PURPLE + "==============================");
            broadcastMessage(players, Formatting.LIGHT_PURPLE + "    CHAOS CHECK BEGINS...");
            broadcastMessage(players, Formatting.DARK_PURPLE + "==============================");

            // Sende Reset-Packet an Clients (leert Shopping List)
            NetworkHandler.sendChaosFactorToAllClients(server, ChaosFactorPacket.createReset());
        }

        // Partikel am Village Core
        spawnCoreParticles(world, ParticleTypes.PORTAL, 5);

        // Phase wechseln
        if (ticksInPhase >= INTRO_DURATION) {
            advancePhase(AnimationPhase.DAY_SURVIVAL);
        }
    }

    private void processDaySurvivalPhase(MinecraftServer server, ServerWorld world,
                                         List<ServerPlayerEntity> players, long ticksInPhase) {
        if (ticksInPhase <= 1) {
            playSound(world, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.2f);
            displayedChaos += calculation.dayChaosBonus;

            // Chat-Nachricht
            String dayText = calculation.daysSurvived == 1 ? "Tag" : "Tage";
            broadcastMessage(players, Formatting.AQUA + " " + calculation.daysSurvived + " " + dayText + " überlebt: "
                + Formatting.WHITE + "+" + calculation.dayChaosBonus + " Punkte");

            // Sende Tag-Packet an Clients
            ChaosFactorPacket packet = new ChaosFactorPacket(
                "Tag " + calculation.daysSurvived, calculation.daysSurvived + " " + dayText,
                calculation.dayChaosBonus, null, displayedChaos, false, false);
            NetworkHandler.sendChaosFactorToAllClients(server, packet);
        }

        // Partikel
        if (ticksInPhase % 10 == 0) {
            spawnCoreParticles(world, ParticleTypes.COMPOSTER, 5);
        }

        // Phase wechseln
        if (ticksInPhase >= FACTOR_DURATION) {
            advancePhase(AnimationPhase.DURATION);
        }
    }

    private void processFactorPhase(MinecraftServer server, ServerWorld world,
                                    List<ServerPlayerEntity> players, long ticksInPhase,
                                    String factorName, String factorValue, int points, boolean isLast) {
        // Sound bei Start
        if (ticksInPhase <= 1) {
            playSound(world, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
            displayedChaos += points;

            // Chat-Nachricht
            String sign = points >= 0 ? "+" : "";
            broadcastMessage(players, Formatting.BLUE + " " + factorName + " (" + factorValue + "): "
                + Formatting.WHITE + sign + points + " Punkte");

            // Sende Faktor-Packet an Clients (Shopping List)
            ChaosFactorPacket packet = new ChaosFactorPacket(
                factorName, factorValue, points, null, displayedChaos, false, false);
            NetworkHandler.sendChaosFactorToAllClients(server, packet);
        }

        // Partikel
        if (ticksInPhase % 10 == 0) {
            spawnCoreParticles(world, ParticleTypes.END_ROD, 3);
        }

        // Phase wechseln
        if (ticksInPhase >= FACTOR_DURATION) {
            advanceToNextFactorPhase();
        }
    }

    private void processDiceRollPhase(MinecraftServer server, ServerWorld world,
                                      List<ServerPlayerEntity> players, long ticksInPhase,
                                      String factorName, String factorValue, int basePoints) {
        // Bei Start: Sende Rolling-Eintrag an Client (Liste zeigt animierten Würfel)
        if (ticksInPhase <= 1) {
            ChaosFactorPacket packet = new ChaosFactorPacket(
                factorName, factorValue, basePoints, null, displayedChaos, true, false);
            NetworkHandler.sendChaosFactorToAllClients(server, packet);
        }

        // Würfel-Sound alle 4 Ticks
        if (ticksInPhase % 4 == 0) {
            playSound(world, SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 0.5f, 1.5f);
        }

        // Partikel
        if (ticksInPhase % 5 == 0) {
            spawnCoreParticles(world, ParticleTypes.ENCHANT, 10);
        }

        // Phase wechseln
        if (ticksInPhase >= DICE_ROLL_DURATION) {
            advanceToNextFactorPhase();
        }
    }

    private void processVolatileRevealPhase(MinecraftServer server, ServerWorld world,
                                            List<ServerPlayerEntity> players, long ticksInPhase,
                                            String factorName, String factorValue,
                                            int basePoints, ChaosCheckManager.DiceResult dice,
                                            int finalPoints) {
        // Sound und Nachricht bei Start
        if (ticksInPhase <= 1) {
            // Sound basierend auf Ergebnis
            switch (dice) {
                case ADD -> playSound(world, SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                case SUBTRACT -> playSound(world, SoundEvents.ENTITY_VILLAGER_NO, 1.0f, 1.0f);
                case MULTIPLY_HALF, MULTIPLY_DOUBLE -> playSound(world, SoundEvents.BLOCK_BEACON_ACTIVATE, 1.0f, 1.5f);
            }

            displayedChaos += finalPoints;

            // Farbe basierend auf Ergebnis
            Formatting color = switch (dice) {
                case ADD -> Formatting.GREEN;
                case SUBTRACT -> Formatting.RED;
                case MULTIPLY_HALF, MULTIPLY_DOUBLE -> Formatting.GOLD;
            };

            // Chat-Nachricht
            String sign = finalPoints >= 0 ? "+" : "";
            broadcastMessage(players, color + " " + factorName + " (" + factorValue + "): "
                + basePoints + " x [" + dice.symbol + "] = " + sign + finalPoints + " Punkte");

            // Sende Faktor-Packet mit Würfel-Symbol an Clients (Shopping List)
            ChaosFactorPacket packet = new ChaosFactorPacket(
                factorName, factorValue, finalPoints, dice.symbol, displayedChaos, false, false);
            NetworkHandler.sendChaosFactorToAllClients(server, packet);
        }

        // Partikel basierend auf Ergebnis
        if (ticksInPhase % 10 == 0) {
            if (dice == ChaosCheckManager.DiceResult.ADD || dice == ChaosCheckManager.DiceResult.MULTIPLY_DOUBLE) {
                spawnCoreParticles(world, ParticleTypes.HAPPY_VILLAGER, 5);
            } else {
                spawnCoreParticles(world, ParticleTypes.ANGRY_VILLAGER, 3);
            }
        }

        // Phase wechseln
        if (ticksInPhase >= FACTOR_DURATION) {
            advanceToNextFactorPhase();
        }
    }

    private void processNPCPowerPhase(MinecraftServer server, ServerWorld world,
                                      List<ServerPlayerEntity> players, long ticksInPhase) {
        if (ticksInPhase <= 1) {
            playSound(world, SoundEvents.ENTITY_IRON_GOLEM_REPAIR, 1.0f, 1.0f);
            displayedChaos += calculation.npcPowerPoints;

            // Chat-Nachricht
            String capNote = calculation.npcPowerPoints >= ChaosCheckManager.NPC_CHAOS_CAP
                ? " (CAP)" : "";
            broadcastMessage(players, Formatting.YELLOW + " NPC-Power (" + calculation.totalNPCLevels + " Level): "
                + Formatting.WHITE + "+" + calculation.npcPowerPoints + " Punkte" + capNote);

            // Sende NPC-Power-Packet an Clients (Shopping List)
            ChaosFactorPacket packet = new ChaosFactorPacket(
                "NPC-Power", calculation.totalNPCLevels + " Lvl", calculation.npcPowerPoints,
                null, displayedChaos, false, false);
            NetworkHandler.sendChaosFactorToAllClients(server, packet);
        }

        // Partikel
        if (ticksInPhase % 10 == 0) {
            spawnCoreParticles(world, ParticleTypes.HAPPY_VILLAGER, 8);
        }

        if (ticksInPhase >= FACTOR_DURATION) {
            advancePhase(AnimationPhase.FINALE);
        }
    }

    private void processFinalePhase(MinecraftServer server, ServerWorld world,
                                    List<ServerPlayerEntity> players, long ticksInPhase) {
        if (ticksInPhase <= 1) {
            // Finale Sounds
            playSound(world, SoundEvents.EVENT_RAID_HORN.value(), 2.0f, 0.8f);

            if (calculation.totalChaos > 200) {
                playSound(world, SoundEvents.ENTITY_WITHER_SPAWN, 1.5f, 0.7f);
            }

            // Finaler Chaos-Wert (falls noch nicht synchron)
            displayedChaos = calculation.totalChaos;

            // Chat-Zusammenfassung
            broadcastMessage(players, "");
            broadcastMessage(players, Formatting.DARK_RED + "==============================");
            broadcastMessage(players, Formatting.RED + "   CHAOS LEVEL: " + Formatting.WHITE + calculation.totalChaos);
            broadcastMessage(players, Formatting.GRAY + "   Tier " + calculation.expectedTier
                + " | " + calculation.expectedWaves + " Waves");
            broadcastMessage(players, Formatting.DARK_RED + "==============================");
            broadcastMessage(players, "");

            // Sende Finale-Packet an Clients (Shopping List zeigt Total)
            ChaosFactorPacket packet = new ChaosFactorPacket(
                "FINAL", "", calculation.totalChaos, null, calculation.totalChaos, false, true);
            NetworkHandler.sendChaosFactorToAllClients(server, packet);
        }

        // Partikel-Explosion
        if (ticksInPhase == 20) {
            spawnCoreParticles(world, ParticleTypes.EXPLOSION, 5);
            spawnCoreParticles(world, ParticleTypes.LAVA, 20);
        }

        // Lightning bei hohem Chaos
        if (ticksInPhase == 40 && calculation.totalChaos > 200) {
            BlockPos corePos = getCorePosition();
            if (corePos != null) {
                // Kosmetischer Blitz (kein Schaden)
                var lightning = net.minecraft.entity.EntityType.LIGHTNING_BOLT.create(world);
                if (lightning != null) {
                    lightning.refreshPositionAfterTeleport(
                        corePos.getX() + 0.5,
                        corePos.getY() + 1,
                        corePos.getZ() + 0.5
                    );
                    lightning.setCosmetic(true);
                    world.spawnEntity(lightning);
                }
            }
        }

        if (ticksInPhase >= FINALE_DURATION) {
            // Animation beenden
            advancePhase(AnimationPhase.COMPLETE);
            LOGGER.info("Chaos-Check Animation abgeschlossen");
        }
    }

    // ===== HELPER-METHODEN =====

    private void advancePhase(AnimationPhase nextPhase) {
        // Fix: Nutze Dauer der AKTUELLEN (alten) Phase, nicht der neuen
        int oldDuration = getPhaseDuration(currentPhase);
        currentPhase = nextPhase;
        phaseStartTick = phaseStartTick + oldDuration;
        LOGGER.debug("Phase gewechselt zu: {}", nextPhase);
    }

    private void advanceToNextFactorPhase() {
        AnimationPhase next = switch (currentPhase) {
            case DURATION -> AnimationPhase.VIEWERS;
            case VIEWERS -> AnimationPhase.CHAT;
            case CHAT -> AnimationPhase.LIKES_ROLL;
            case LIKES_ROLL -> AnimationPhase.LIKES_REVEAL;
            case LIKES_REVEAL -> AnimationPhase.SUBS_ROLL;
            case SUBS_ROLL -> AnimationPhase.SUBS_REVEAL;
            case SUBS_REVEAL -> AnimationPhase.DONATIONS_ROLL;
            case DONATIONS_ROLL -> AnimationPhase.DONATIONS_REVEAL;
            case DONATIONS_REVEAL -> AnimationPhase.NPC_POWER;
            default -> AnimationPhase.FINALE;
        };
        advancePhase(next);
    }

    private int getPhaseDuration(AnimationPhase phase) {
        return switch (phase) {
            case INTRO -> INTRO_DURATION;
            case LIKES_ROLL, SUBS_ROLL, DONATIONS_ROLL -> DICE_ROLL_DURATION;
            case FINALE -> FINALE_DURATION;
            default -> FACTOR_DURATION;
        };
    }

    private void playSound(ServerWorld world, net.minecraft.sound.SoundEvent sound, float volume, float pitch) {
        BlockPos corePos = getCorePosition();
        if (corePos != null) {
            world.playSound(null, corePos.getX(), corePos.getY(), corePos.getZ(),
                sound, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(volume), pitch, 0L);
        } else {
            // Fallback: Spieler-Position
            for (ServerPlayerEntity player : world.getPlayers()) {
                world.playSound(null, player.getX(), player.getY(), player.getZ(),
                    sound, SoundCategory.HOSTILE, com.chaosstream.util.SoundMix.v(volume), pitch, 0L);
                break;
            }
        }
    }

    private void spawnCoreParticles(ServerWorld world, net.minecraft.particle.ParticleEffect particle, int count) {
        BlockPos corePos = getCorePosition();
        if (corePos != null) {
            world.spawnParticles(particle,
                corePos.getX() + 0.5,
                corePos.getY() + 1.5,
                corePos.getZ() + 0.5,
                count, 1.0, 1.0, 1.0, 0.05);
        }
    }

    private void broadcastMessage(List<ServerPlayerEntity> players, String message) {
        Text text = Text.literal(message);
        for (ServerPlayerEntity player : players) {
            player.sendMessage(text, false);
        }
    }

    private BlockPos getCorePosition() {
        VillageManager villageManager = ChaosMod.getVillageManager();
        if (villageManager != null && villageManager.hasVillageCore()) {
            return villageManager.getVillageCorePos();
        }
        return null;
    }
}