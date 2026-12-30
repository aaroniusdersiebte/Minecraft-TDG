package com.chaosstream.sim;

import com.chaosstream.ComebackManager;
import com.chaosstream.WaveScalingCalculator;
import com.chaosstream.config.BalanceConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MP10: Testlauf der Wellen ohne Spiel. Mengen und Schwellen kommen aus {@link BalanceConfig},
 * der Ablauf bildet WaveManager nach (Erwartungswerte statt Würfeln; schlimmster Fall: kein Mob stirbt).
 * Ändert sich der Ablauf in WaveManager/SpawnUtils, hier nachziehen.
 * MG8: Saison-Stufe (Chaos-Aufschlag) und Finale (Elite- und Boss-Welle erzwungen) über {@link Season}.
 */
public final class WaveSimulator {
    /** WaveManager: Dauer einer Wellen-Phase (WAVE_n). */
    private static final int WAVE_TICKS = 100;
    /** SpawnUtils.applyTier*: HP-Faktor je Tier 1-10. */
    private static final double[] TIER_HP = {1, 1, 1.2, 1.5, 2, 2, 2.5, 3, 3.5, 4};

    public enum Night { NORMAL, WARMUP, COMEBACK }

    /**
     * @param difficulty Schwierigkeitsstufe der Saison (0 = erste Saison bzw. Saisonmodus aus)
     * @param finale     letzte Nacht: Elite- und Boss-Welle unabhängig vom Chaos, keine Aufwärmnacht
     */
    public record Season(int difficulty, boolean finale) {
        public static final Season NONE = new Season(0, false);

        /** Wie SeasonManager.chaosBonus. */
        int chaosBonus(BalanceConfig config) {
            return difficulty * config.getInt("season.chaos_per_difficulty");
        }
    }

    /**
     * @param chaos     wirksames Chaos inklusive Saison-Aufschlag
     * @param mobs      Mobs über die ganze Nacht (Wellen + Verstärkung, ohne Boss und Sonderrollen)
     * @param planned   wie "mobs", aber ohne Cap (im Spiel schaffen Kills wieder Platz): Basis der Prognose
     * @param specials  erwartete Sonder-Mobs (Kommandant, Brute, Rammbock) bei neutralem Wellen-Direktor
     * @param hpPoints  Summe aus Mobs × HP-Faktor des Tiers
     * @param damage    mittlerer Core-Schaden, wenn jeder Mob genau einmal trifft (ohne Creeper/Sonderrollen)
     * @param capped    true, wenn "max_wave_mobs" Spawns verschluckt hat
     */
    public record NightPlan(int chaos, List<Integer> waveMobs, List<Integer> waveTiers, int reinforcements,
                            int mobs, int planned, double specials, boolean boss, double hpPoints,
                            double damage, boolean capped) {}

    private WaveSimulator() {}

    /** Wie WaveManager.getTierFromChaos (dort an Minecraft gebunden); SimulatorTest hält beide gleich. */
    public static int baseTier(BalanceConfig config, int chaos) {
        int tier = 1;
        for (int threshold : config.getInts("waves.tier_chaos_thresholds")) {
            if (chaos > threshold) tier++;
        }
        return tier;
    }

    static int mobTier(BalanceConfig config, int wave, int chaos, Night night) {
        int tier = Math.min(10, baseTier(config, chaos) + (wave - 1) / 3);
        if (night == Night.COMEBACK) tier = Math.max(1, tier - ComebackManager.TIER_REDUCTION);
        if (night == Night.WARMUP) {
            tier = Math.max(1, Math.min(config.getInt("themes.warmup_max_tier"), tier));
        }
        return tier;
    }

    public static NightPlan simulate(BalanceConfig config, int chaos, Night night) {
        return simulate(config, chaos, night, Season.NONE);
    }

    public static NightPlan simulate(BalanceConfig config, int baseChaos, Night night, Season season) {
        int chaos = Math.max(0, baseChaos) + season.chaosBonus(config);
        if (season.finale() && night == Night.WARMUP) night = Night.NORMAL;
        boolean elite = season.finale() || chaos >= config.getInt("waves.elite_wave_chaos");
        boolean boss = elite && (season.finale() || chaos >= config.getInt("waves.boss_wave_chaos"));
        int lastMobWave = elite ? 4 : 3;
        int locations = config.getInt("waves.spawn_locations");
        int cap = config.getInt("waves.max_wave_mobs");
        int interval = config.getInt("waves.reinforcement.interval_ticks");
        double reinforcementSize = (config.getInt("waves.reinforcement.min")
                + config.getInt("waves.reinforcement.max")) / 2.0;

        List<Integer> waveMobs = new ArrayList<>();
        List<Integer> waveTiers = new ArrayList<>();
        double alive = 0;
        double hp = 0;
        double damage = 0;
        double reinforcements = 0;
        double planned = 0;
        boolean capped = false;
        double specials = 0;

        int waveStart = config.getInt("waves.warning_ticks");
        // Termin läuft ab Nachtbeginn; fällt er in die Warnphase, kommt er beim Start von Welle 1
        int nextReinforcement = Math.max(interval, waveStart);
        for (int wave = 1; wave <= lastMobWave; wave++) {
            int tier = mobTier(config, wave, chaos, night);
            int wanted = WaveScalingCalculator.getMobCount(config, wave, chaos) * locations;
            int spawned = (int) Math.min(wanted, Math.max(0, cap - alive));
            capped |= spawned < wanted;
            alive += spawned;
            planned += wanted;
            waveMobs.add(spawned);
            waveTiers.add(tier);
            hp += spawned * TIER_HP[tier - 1];
            damage += spawned * avgCoreDamage(config, wave);

            if (alive < cap) {
                if (wave >= 3) {
                    specials += config.getDouble("waves.special_roles.commander_chance")
                            + config.getDouble("waves.special_roles.rammbock_chance");
                }
                if (wave >= 4) specials += config.getDouble("waves.special_roles.brute_chance");
            }

            // Verstärkung läuft in Wellen- und Pausen-Phasen; nach der letzten Welle endet die Nacht (außer Boss)
            int phaseEnd = waveStart + WAVE_TICKS
                    + (wave < lastMobWave || boss ? config.getInt("waves.cooldown_ticks") : 0);
            for (; nextReinforcement < phaseEnd; nextReinforcement += interval) {
                double extra = Math.min(reinforcementSize, Math.max(0, cap - alive));
                capped |= extra < reinforcementSize;
                alive += extra;
                planned += reinforcementSize;
                reinforcements += extra;
                hp += extra * TIER_HP[tier - 1];
                damage += extra * avgCoreDamage(config, wave);
            }
            waveStart = phaseEnd;
        }

        int extra = (int) Math.round(reinforcements);
        int mobs = waveMobs.stream().mapToInt(Integer::intValue).sum() + extra;
        return new NightPlan(chaos, waveMobs, waveTiers, extra, mobs, (int) Math.round(planned), specials, boss, hp, damage,
                capped);
    }

    /** Mittlerer Core-Schaden je Mob aus dem Mob-Pool der Welle. */
    static double avgCoreDamage(BalanceConfig config, int wave) {
        Map<String, Integer> damage = config.getIntMap("waves.core_damage");
        return config.getStrings("waves.mob_pools.wave" + Math.min(wave, 4)).stream()
                .mapToInt(id -> damage.getOrDefault(id, damage.get("default")))
                .average().orElse(damage.get("default"));
    }

    /**
     * Tabelle je Chaos-Stufe. Mit Log-Daten zusätzlich die Hochrechnung "Core-Verlust und NPC-Tode"
     * aus den gemessenen Werten je gespawntem Mob.
     */
    public static String format(BalanceConfig config, int[] chaosLevels, int coreMax, LogAnalysis.Result log,
                                Season season) {
        StringBuilder out = new StringBuilder("## Testlauf Wellenstärke\n\n");
        out.append("Schlimmster Fall (kein Mob stirbt), ohne Boss. HP-Punkte = Mobs × HP-Faktor des Tiers.\n"
                + "Prognose = gemessene Werte je Mob × geplante Mobs (grob; ohne Cap).\n"
                + "≥/≤ = kein Messwert für das Tier, Unter-/Obergrenze aus dem nächsten gemessenen Tier.\n"
                + "Nicht enthalten: Creeper-Zusatzschaden, Sonderrollen, Boss, Nacht-Themen.\n\n");
        if (season.difficulty() > 0) {
            out.append(String.format(Locale.GERMANY, "Saison-Stufe %d: Spalte Chaos = wirksames Chaos "
                    + "(Stufe gibt +%d).%n%n", season.difficulty(), season.chaosBonus(config)));
        }
        if (season.finale()) {
            out.append("Saison-Finale: Elite- und Boss-Welle unabhängig vom Chaos, keine Aufwärmnacht.\n\n");
        }
        for (Night night : Night.values()) {
            if (season.finale() && night == Night.WARMUP) continue;
            out.append("### ").append(switch (night) {
                case NORMAL -> "Normale Nacht";
                case WARMUP -> "Aufwärmnacht";
                case COMEBACK -> "Comeback-Nacht";
            }).append("\n\n");
            out.append("| Chaos | Mobs je Welle | Tier je Welle | Verstärkung | Mobs | Sonder Ø | HP-Punkte | Core-Schaden Ø (1 Treffer je Mob) | Boss | Prognose Core-Verlust | NPC-Tode |\n");
            out.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
            for (int chaos : chaosLevels) {
                NightPlan p = simulate(config, chaos, night, season);
                out.append(String.format(Locale.GERMANY, "| %d | %s | %s | %d | %d%s | %.1f | %.0f | %.0f | %s | %s |%n",
                        p.chaos(), join(p.waveMobs()), join(p.waveTiers()), p.reinforcements(), p.mobs(),
                        p.capped() ? " (Cap)" : "", p.specials(), p.hpPoints(), p.damage(),
                        p.boss() ? "ja" : "–", forecast(p, p.waveTiers().get(0), coreMax, log)));
            }
            out.append('\n');
        }
        return out.toString();
    }

    /** Zwei Tabellenzellen: erwarteter Core-Verlust in % und NPC-Tode. */
    static String forecast(NightPlan plan, int tier, int coreMax, LogAnalysis.Result log) {
        Integer nearest = null;
        if (log != null) {
            for (Map.Entry<Integer, LogAnalysis.TierStats> e : log.byTier().entrySet()) {
                if (e.getValue().spawns == 0) continue;
                if (nearest == null || Math.abs(e.getKey() - tier) < Math.abs(nearest - tier)) nearest = e.getKey();
            }
        }
        if (nearest == null) return "– | –";
        LogAnalysis.TierStats s = log.byTier().get(nearest);
        String bound = nearest == tier ? "" : nearest < tier ? "≥ " : "≤ ";
        String note = nearest == tier ? "" : " (Tier " + nearest + ")";
        return String.format(Locale.GERMANY, "%s%.0f %%%s | %s%.1f", bound,
                Math.min(100, 100 * s.coreLossPerSpawn() * plan.planned() / coreMax), note, bound,
                s.npcDeathsPerSpawn() * plan.planned());
    }

    private static String join(List<Integer> values) {
        return String.join("/", values.stream().map(String::valueOf).toList());
    }
}
