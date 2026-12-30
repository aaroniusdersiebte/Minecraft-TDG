package com.chaosstream.sim;

import com.chaosstream.ComebackManager;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** MP10: Auswertung von {@code balancing-log.jsonl} (eine Zeile je Nacht, siehe BalancingTelemetry). */
public final class LogAnalysis {
    /** Ab diesem Anteil Game-Over-Nächte gilt ein Tier als zu hart. */
    private static final double GAME_OVER_SHARE_HARD = 0.20;
    /** Unter diesem mittleren Core-Verlust (ohne NPC-Tode) gilt ein Tier als zu leicht. */
    private static final double CORE_LOSS_EASY = 0.10;
    private static final double NPC_DEATHS_EASY = 0.5;
    /** Unter so vielen Nächten ist ein Urteil nur ein Hinweis. */
    private static final int MIN_NIGHTS = 3;

    /** Messwerte aller Nächte eines Tiers (nach Aufwärm-Deckel und Comeback-Abzug). */
    public static final class TierStats {
        public int nights;
        int gameOvers;
        int finished;
        int comebackTriggers;
        long chaos;
        long spawns;
        long kills;
        long npcDeaths;
        long coreLost;
        double coreLossShare;

        public double avgCoreLossShare() {
            return coreLossShare / nights;
        }

        /** Verlorene Core-HP je gespawntem Mob (0 ohne Spawns). */
        public double coreLossPerSpawn() {
            return spawns == 0 ? 0 : (double) coreLost / spawns;
        }

        public double npcDeathsPerSpawn() {
            return spawns == 0 ? 0 : (double) npcDeaths / spawns;
        }

        public String verdict() {
            double deaths = (double) npcDeaths / nights;
            String result;
            if ((double) gameOvers / nights > GAME_OVER_SHARE_HARD
                    || avgCoreLossShare() >= ComebackManager.CORE_LOSS_THRESHOLD) {
                result = "zu hart";
            } else if (avgCoreLossShare() < CORE_LOSS_EASY && deaths < NPC_DEATHS_EASY) {
                result = "zu leicht";
            } else {
                result = "passt";
            }
            return nights < MIN_NIGHTS ? result + " (nur " + nights + " Nacht/Nächte)" : result;
        }
    }

    /**
     * @param legacyNights Nächte ohne "enemy_spawns": dort zählen Zuschauer-Spawns als Gegner mit
     * @param lastCoreMax  Core-Maximum der letzten Nacht (0 ohne Daten)
     */
    public record Result(int nights, int brokenLines, int legacyNights, int lastCoreMax,
                         Map<Integer, TierStats> byTier) {}

    private LogAnalysis() {}

    /** @param warmupMaxTier "themes.warmup_max_tier": "base_tier" im Log ist das Tier vor den Abzügen */
    public static Result analyze(List<String> lines, int warmupMaxTier) {
        Map<Integer, TierStats> byTier = new TreeMap<>();
        int nights = 0;
        int broken = 0;
        int legacy = 0;
        int lastCoreMax = 0;
        for (String line : lines) {
            if (line.isBlank()) continue;
            try {
                JsonObject n = JsonParser.parseString(line).getAsJsonObject();
                int tier = n.get("base_tier").getAsInt();
                if (flag(n, "comeback")) tier = Math.max(1, tier - ComebackManager.TIER_REDUCTION);
                if (flag(n, "warmup_cap")) tier = Math.max(1, Math.min(warmupMaxTier, tier));
                int coreStart = n.get("core_hp_start").getAsInt();
                int coreMin = n.get("core_hp_min").getAsInt();
                int coreMax = n.get("core_hp_max").getAsInt();
                int lost = Math.max(0, coreStart - coreMin);
                long deaths = n.get("npc_deaths").getAsLong();
                long npcStart = n.get("npc_count_start").getAsLong();
                long chaos = n.get("chaos").getAsLong();
                boolean hasEnemies = n.has("enemy_spawns");
                long spawns = n.get(hasEnemies ? "enemy_spawns" : "spawns_total").getAsLong();
                long kills = n.get("mob_kills").getAsLong();
                boolean gameOver = n.get("game_over").getAsBoolean();
                boolean finished = n.get("waves_finished").getAsBoolean();

                // Erst nach vollständigem Lesen zählen, damit halbe Zeilen nichts verfälschen
                TierStats s = byTier.computeIfAbsent(tier, k -> new TierStats());
                nights++;
                if (!hasEnemies) legacy++;
                if (coreMax > 0) lastCoreMax = coreMax;
                s.nights++;
                s.chaos += chaos;
                s.spawns += spawns;
                s.kills += kills;
                s.npcDeaths += deaths;
                s.coreLost += lost;
                s.coreLossShare += coreMax > 0 ? (double) lost / coreMax : 0;
                if (gameOver) s.gameOvers++;
                if (finished) s.finished++;
                boolean comeback = (coreMax > 0 && lost >= coreMax * ComebackManager.CORE_LOSS_THRESHOLD)
                        || deaths >= ComebackManager.NPC_DEATHS_THRESHOLD
                        || (npcStart > 0 && deaths >= ComebackManager.NPC_RATIO_MIN_DEATHS
                            && deaths >= npcStart * ComebackManager.NPC_DEATH_RATIO_THRESHOLD);
                if (comeback) s.comebackTriggers++;
            } catch (RuntimeException e) {
                broken++; // z. B. abgeschnittene letzte Zeile nach Absturz
            }
        }
        return new Result(nights, broken, legacy, lastCoreMax, byTier);
    }

    private static boolean flag(JsonObject night, String name) {
        return night.has(name) && night.get(name).getAsBoolean();
    }

    public static String format(Result r) {
        StringBuilder out = new StringBuilder("## Auswertung balancing-log.jsonl\n\n");
        out.append(r.nights()).append(" Nächte");
        if (r.brokenLines() > 0) out.append(", ").append(r.brokenLines()).append(" defekte Zeilen übersprungen");
        out.append(". Tier = nach Aufwärm-Deckel und Comeback-Abzug.\n\n");
        if (r.legacyNights() > 0) {
            out.append("⚠ ").append(r.legacyNights()).append(" Nächte ohne Feld \"enemy_spawns\" (altes Log): Spawns ")
                    .append("enthalten Zuschauer-NPCs, Villager, Helfer und TNT. Kill-Quote und Prognose je Mob ")
                    .append("können dort zu niedrig sein.\n\n");
        }
        if (r.nights() == 0) return out.toString();

        out.append("| Tier | Nächte | Chaos Ø | Spawns Ø | Kill-Quote | Core-Verlust Ø | NPC-Tode Ø | fertig | Comeback | Game-Over | Urteil |\n");
        out.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        r.byTier().forEach((tier, s) -> out.append(String.format(Locale.GERMANY,
                "| %d | %d | %.0f | %.1f | %.0f %% | %.0f %% | %.1f | %d/%d | %d | %d | %s |%n",
                tier, s.nights, (double) s.chaos / s.nights, (double) s.spawns / s.nights,
                s.spawns == 0 ? 0.0 : 100.0 * s.kills / s.spawns, 100 * s.avgCoreLossShare(),
                (double) s.npcDeaths / s.nights, s.finished, s.nights, s.comebackTriggers, s.gameOvers, s.verdict())));
        return out.toString();
    }
}
