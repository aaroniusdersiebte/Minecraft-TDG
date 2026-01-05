package com.chaosstream.util;

import net.minecraft.entity.Entity;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Formatting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manager für Team-basierte Glowing-Effekte
 * Ermöglicht dezente farbige Outlines für NPCs ohne echte Rüstung
 */
public class GlowingTeamManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("GlowingTeamManager");

    // Team-Namen
    public static final String ARMOR_BUFF_TEAM = "armor_buff";      // Lederrüstung (grau)
    public static final String FOLLOWER_TEAM = "follower_gold";     // Goldrüstung (gold)
    public static final String BOOST_TEAM = "boost_gold";           // Viewer-Boost (lila)

    private static GlowingTeamManager instance;

    private GlowingTeamManager() {}

    public static GlowingTeamManager getInstance() {
        if (instance == null) {
            instance = new GlowingTeamManager();
        }
        return instance;
    }

    /**
     * Initialisiert die Teams bei Server-Start
     */
    public void initializeTeams(MinecraftServer server) {
        Scoreboard scoreboard = server.getScoreboard();

        // Armor-Buff Team (Lederrüstung → dezent grau)
        Team armorTeam = scoreboard.getTeam(ARMOR_BUFF_TEAM);
        if (armorTeam == null) {
            armorTeam = scoreboard.addTeam(ARMOR_BUFF_TEAM);
            armorTeam.setColor(Formatting.GRAY);  // Dezent grau
            LOGGER.info("Team '{}' erstellt (Farbe: GRAY)", ARMOR_BUFF_TEAM);
        }

        // Follower Team (Goldrüstung → gold)
        Team followerTeam = scoreboard.getTeam(FOLLOWER_TEAM);
        if (followerTeam == null) {
            followerTeam = scoreboard.addTeam(FOLLOWER_TEAM);
            followerTeam.setColor(Formatting.GOLD);  // Goldener Schimmer
            LOGGER.info("Team '{}' erstellt (Farbe: GOLD)", FOLLOWER_TEAM);
        }

        // Boost Team (Viewer-Boost → lila)
        Team boostTeam = scoreboard.getTeam(BOOST_TEAM);
        if (boostTeam == null) {
            boostTeam = scoreboard.addTeam(BOOST_TEAM);
            boostTeam.setColor(Formatting.LIGHT_PURPLE);  // Leuchtend lila
            LOGGER.info("Team '{}' erstellt (Farbe: LIGHT_PURPLE)", BOOST_TEAM);
        }
    }

    /**
     * Aktiviert Armor-Buff Glowing (grau)
     */
    public void enableArmorBuffGlow(MinecraftServer server, Entity entity) {
        addToTeamWithGlow(server, entity, ARMOR_BUFF_TEAM);
    }

    /**
     * Deaktiviert Armor-Buff Glowing
     */
    public void disableArmorBuffGlow(MinecraftServer server, Entity entity) {
        removeFromTeamWithGlow(server, entity, ARMOR_BUFF_TEAM);
    }

    /**
     * Aktiviert Follower Glowing (gold)
     */
    public void enableFollowerGlow(MinecraftServer server, Entity entity) {
        addToTeamWithGlow(server, entity, FOLLOWER_TEAM);
    }

    /**
     * Deaktiviert Follower Glowing
     */
    public void disableFollowerGlow(MinecraftServer server, Entity entity) {
        removeFromTeamWithGlow(server, entity, FOLLOWER_TEAM);
    }

    /**
     * Fügt Entity zu Team hinzu und aktiviert Glowing
     */
    public void addToTeamWithGlow(MinecraftServer server, Entity entity, String teamName) {
        if (server == null || entity == null) return;

        Scoreboard scoreboard = server.getScoreboard();
        Team team = scoreboard.getTeam(teamName);

        if (team == null) {
            LOGGER.warn("Team '{}' nicht gefunden - initialisiere Teams...", teamName);
            initializeTeams(server);
            team = scoreboard.getTeam(teamName);
        }

        if (team != null) {
            String entityId = entity.getUuidAsString();

            // Entferne aus aktuellem Team zuerst (falls vorhanden)
            Team currentTeam = scoreboard.getPlayerTeam(entityId);
            if (currentTeam != null) {
                scoreboard.removePlayerFromTeam(entityId, currentTeam);
            }

            // Füge zu neuem Team hinzu
            scoreboard.addPlayerToTeam(entityId, team);

            LOGGER.debug("Entity {} zu Team '{}' hinzugefügt",
                entityId, teamName);
        }
    }

    /**
     * Entfernt Entity aus Team und deaktiviert Glowing
     */
    public void removeFromTeamWithGlow(MinecraftServer server, Entity entity, String teamName) {
        if (server == null || entity == null) return;

        Scoreboard scoreboard = server.getScoreboard();
        String entityId = entity.getUuidAsString();

        // Entferne aus aktuellem Team (falls vorhanden)
        Team currentTeam = scoreboard.getPlayerTeam(entityId);
        if (currentTeam != null) {
            scoreboard.removePlayerFromTeam(entityId, currentTeam);
        }

        LOGGER.debug("Entity {} aus Team entfernt", entityId);
    }
}
