package com.chaosstream.sim;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.economy.ResourceType;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MP10: Testlauf der Wirtschaft ohne Spiel. Takt und Reihenfolge wie ResourceManager.tick
 * (alle 2 Min erst Produktionsketten, dann Sammeln), Mengen aus {@link BalanceConfig}.
 * Die Ketten laufen wie im Spiel auch ohne Verarbeiter-NPC.
 * Ändert sich ResourceManager/ProductionChain, hier nachziehen (SimulatorTest vergleicht die Ketten).
 */
public final class EconomySimulator {
    /** Ein Minecraft-Tag (24000 Ticks) = 10 Produktions-Takte zu 2 Minuten. */
    static final int CYCLES_PER_DAY = 10;
    /** Takt, in dem die Nacht beginnt (Tick 12000-13000). */
    private static final int NIGHT_CYCLE = 5;
    private static final int NIGHT_TICKS = 10_000;
    private static final List<String> GATHERERS = List.of(
            "stone_miner", "iron_miner", "gold_miner", "farmer", "mushroom_collector", "wood_collector");
    private static final ResourceType[] GATHERED = {
            ResourceType.STONE, ResourceType.IRON, ResourceType.GOLD,
            ResourceType.RAW_FOOD, ResourceType.MUSHROOM, ResourceType.WOOD};

    /**
     * @param workers      Klasse (z. B. "iron_miner") → Anzahl
     * @param speedStat    WORK_SPEED-Punkte je Sammler
     * @param expertise    EXPERTISE-Punkte je Sammler (Doppel-Drop-Chance)
     * @param yieldPercent Base-Upgrade "Ressourcen-Ertrag"
     * @param towers       Turm-Typ (z. B. "archer") → Anzahl
     * @param towerDuty    Anteil der Nacht, den ein Turm feuert (0-1)
     * @param deaths       NPC-Tode je Nacht (Wiederbelebung kostet Essen)
     */
    public record Setup(Map<String, Integer> workers, int speedStat, int expertise, int yieldPercent,
                        Map<String, Integer> towers, double towerDuty, int deaths, int days) {}

    /** Summen über den ganzen Lauf; {@code peak} = höchster Vorrat direkt nach einem Takt. */
    public record Result(Map<ResourceType, Integer> gathered, Map<ResourceType, Integer> produced,
                         Map<ResourceType, Integer> demand, Map<ResourceType, Integer> missing,
                         Map<ResourceType, Integer> stock, Map<ResourceType, Integer> peak,
                         Map<String, Integer> firstAffordableCycle) {}

    private EconomySimulator() {}

    public static Result simulate(BalanceConfig config, Setup setup) {
        Map<ResourceType, Integer> stock = zeros();
        Map<ResourceType, Integer> gathered = zeros();
        Map<ResourceType, Integer> produced = zeros();
        Map<ResourceType, Integer> demand = zeros();
        Map<ResourceType, Integer> missing = zeros();
        Map<ResourceType, Integer> peak = zeros();
        Map<String, Integer> affordable = new LinkedHashMap<>();

        for (int cycle = 1; cycle <= setup.days() * CYCLES_PER_DAY; cycle++) {
            runChains(config, stock, produced);
            for (int i = 0; i < GATHERED.length; i++) {
                int amount = gatherPerCycle(config, setup, GATHERERS.get(i));
                stock.merge(GATHERED[i], amount, Integer::sum);
                gathered.merge(GATHERED[i], amount, Integer::sum);
            }
            stock.forEach((type, amount) -> peak.merge(type, amount, Math::max));
            checkUpgrades(config, setup, stock, cycle, affordable);

            if (cycle % CYCLES_PER_DAY == NIGHT_CYCLE) {
                nightDemand(config, setup).forEach((type, amount) -> {
                    int used = Math.min(amount, stock.get(type));
                    stock.merge(type, -used, Integer::sum);
                    demand.merge(type, amount, Integer::sum);
                    missing.merge(type, amount - used, Integer::sum);
                });
            }
        }
        return new Result(gathered, produced, demand, missing, stock, peak, affordable);
    }

    /** Ertrag aller Sammler einer Klasse je Takt (Doppel-Drop als Erwartungswert). */
    private static int gatherPerCycle(BalanceConfig config, Setup setup, String gatherer) {
        int count = setup.workers().getOrDefault(gatherer, 0);
        int base = config.getInt("classes." + gatherer + ".daily_output");
        int perWorker = (int) Math.ceil(base * (1.0 + setup.speedStat() * 0.01));
        double doubleChance = Math.min(setup.expertise() * 0.01, 0.50);
        int total = (int) Math.round(count * perWorker * (1 + doubleChance));
        return (int) (total * (1.0 + setup.yieldPercent() / 100.0));
    }

    /** Reihenfolge wie ResourceManager.processProductionChains. */
    static void runChains(BalanceConfig config, Map<ResourceType, Integer> stock,
                          Map<ResourceType, Integer> produced) {
        convert(config, stock, produced, "cooked_food", ResourceType.RAW_FOOD, ResourceType.COOKED_FOOD,
                config.getInt("recipes.cooked_food.max_batches"));
        convert(config, stock, produced, "armor", ResourceType.IRON, ResourceType.ARMOR, Integer.MAX_VALUE);
        convert(config, stock, produced, "ammo", ResourceType.WOOD, ResourceType.AMMO, Integer.MAX_VALUE);
        convert(config, stock, produced, "cement", ResourceType.STONE, ResourceType.CEMENT, Integer.MAX_VALUE);
        convert(config, stock, produced, "repair_kit", ResourceType.GOLD, ResourceType.REPAIR_KIT, Integer.MAX_VALUE);
        convert(config, stock, produced, "damage_potion", ResourceType.MUSHROOM, ResourceType.DAMAGE_POTION,
                Integer.MAX_VALUE);
    }

    private static void convert(BalanceConfig config, Map<ResourceType, Integer> stock,
                                Map<ResourceType, Integer> produced, String recipe,
                                ResourceType from, ResourceType to, int maxBatches) {
        int input = config.getInt("recipes." + recipe + ".input");
        int output = config.getInt("recipes." + recipe + ".output");
        int batches = Math.min(stock.get(from) / input, maxBatches);
        if (batches <= 0) return;
        stock.merge(from, -batches * input, Integer::sum);
        stock.merge(to, batches * output, Integer::sum);
        produced.merge(to, batches * output, Integer::sum);
    }

    /** Verbrauch einer Nacht: Buffs (1 je NPC), Wiederbelebungen, Turm-Munition. */
    static Map<ResourceType, Integer> nightDemand(BalanceConfig config, Setup setup) {
        int npcs = setup.workers().values().stream().mapToInt(Integer::intValue).sum();
        Map<ResourceType, Integer> demand = new EnumMap<>(ResourceType.class);
        demand.put(ResourceType.COOKED_FOOD, npcs + setup.deaths() * config.getInt("costs.revival_food"));
        demand.put(ResourceType.ARMOR, npcs);
        demand.put(ResourceType.DAMAGE_POTION, npcs);
        double ammo = 0;
        for (Map.Entry<String, Integer> tower : setup.towers().entrySet()) {
            String path = "towers." + tower.getKey() + ".";
            double shots = NIGHT_TICKS * setup.towerDuty() / Math.max(1, config.getInt(path + "cooldown_ticks"));
            ammo += tower.getValue() * shots * config.getInt(path + "ammo_per_shot");
        }
        demand.put(ResourceType.AMMO, (int) Math.ceil(ammo));
        return demand;
    }

    private static void checkUpgrades(BalanceConfig config, Setup setup, Map<ResourceType, Integer> stock,
                                      int cycle, Map<String, Integer> affordable) {
        for (String tower : setup.towers().keySet()) {
            for (String level : List.of("level2", "level3")) {
                Map<ResourceType, Integer> cost = config.getResourceCost("towers." + tower + ".upgrade_cost." + level);
                if (cost.entrySet().stream().allMatch(e -> stock.get(e.getKey()) >= e.getValue())) {
                    affordable.putIfAbsent(tower + " " + level, cycle);
                }
            }
        }
    }

    private static Map<ResourceType, Integer> zeros() {
        Map<ResourceType, Integer> map = new EnumMap<>(ResourceType.class);
        for (ResourceType type : ResourceType.values()) map.put(type, 0);
        return map;
    }

    public static String format(BalanceConfig config, Setup setup, Result r) {
        StringBuilder out = new StringBuilder("## Testlauf Wirtschaft\n\n");
        out.append(String.format(Locale.GERMANY,
                "%d Tage (je 20 Min) · NPCs %s · Türme %s (Feuerzeit %.0f %%) · %d NPC-Tode je Nacht%n%n",
                setup.days(), setup.workers(), setup.towers(), 100 * setup.towerDuty(), setup.deaths()));
        out.append("| Ressource | gesammelt/Tag | hergestellt/Tag | Bedarf/Nacht | fehlt/Nacht | Vorrat Ende | höchster Vorrat |\n");
        out.append("|---|---|---|---|---|---|---|\n");
        for (ResourceType type : ResourceType.values()) {
            out.append(String.format(Locale.GERMANY, "| %s | %d | %d | %d | %d | %d | %d |%n", type.getDisplayName(),
                    r.gathered().get(type) / setup.days(), r.produced().get(type) / setup.days(),
                    r.demand().get(type) / setup.days(), r.missing().get(type) / setup.days(),
                    r.stock().get(type), r.peak().get(type)));
        }
        if (!setup.towers().isEmpty()) {
            out.append("\n| Turm-Upgrade | Kosten | bezahlbar nach |\n|---|---|---|\n");
            for (String tower : setup.towers().keySet()) {
                for (String level : List.of("level2", "level3")) {
                    Integer cycle = r.firstAffordableCycle().get(tower + " " + level);
                    out.append("| ").append(tower).append(' ').append(level).append(" | ")
                            .append(config.getIntMap("towers." + tower + ".upgrade_cost." + level)).append(" | ")
                            .append(cycle == null ? "**nicht in " + setup.days() + " Tagen** "
                                    + shortfall(config, tower, level, r) : cycle * 2 + " Min").append(" |\n");
                }
            }
        }
        out.append("\nNicht simuliert: Verbrauch von Repair Kits (Reparaturen) und Zement; Zuflüsse aus Comeback-Bonus, ")
                .append("Followern, Expeditionen und Events. Doppel-Drops nur als Mittelwert; der Nachtbedarf ")
                .append("wird auf einmal abgezogen (Turm-Magazine nicht berücksichtigt).\n");
        return out.toString();
    }

    /** Welche Zutaten nie reichten, als "(Eisen höchstens 10/15)". */
    private static String shortfall(BalanceConfig config, String tower, String level, Result r) {
        List<String> parts = config.getResourceCost("towers." + tower + ".upgrade_cost." + level).entrySet().stream()
                .filter(e -> r.peak().get(e.getKey()) < e.getValue())
                .map(e -> e.getKey().getDisplayName() + " höchstens " + r.peak().get(e.getKey()) + "/" + e.getValue())
                .toList();
        return parts.isEmpty() ? "(nie alles gleichzeitig)" : "(" + String.join(", ", parts) + ")";
    }
}
