package com.chaosstream.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import java.util.List;

/**
 * Statische Liste aller /chaos-Subcommands für das COMMANDS-Tab im Village Terminal.
 * Jeder Eintrag beschreibt, wie der Command visuell dargestellt und wie der
 * Argument-String für ExecuteChaosCommandPacket gebaut wird.
 *
 * Die 3 Follower-Commands (assign_follower/unassign_follower/follower_inventory)
 * sind hier NICHT enthalten - sie teilen sich ein Freitext-Footer-Panel in
 * VillageTerminalScreen, da alle denselben viewer_name-Parameter erwarten.
 */
@Environment(EnvType.CLIENT)
public class ChaosCommandRegistry {

    public enum Type { NONE, TOGGLE, STEPPER, CYCLE }

    public enum ToggleKey { WAVES, SPEED, AUTODROP, SCOREBOARD }

    public static class CommandDef {
        public final String id;
        public final String label;
        public final Type type;
        public final String argsPrefix;

        // TOGGLE
        public ToggleKey toggleKey;
        public boolean explicitOnOff; // true: sendet "prefix on"/"prefix off"; false: sendet nur "prefix" (Server togglet selbst)

        // STEPPER
        public double min, max, step, currentValue;
        public boolean isDoubleValue;

        // CYCLE
        public String[] cycleValues;
        public int currentCycleIndex = 0;

        private CommandDef(String id, String label, Type type, String argsPrefix) {
            this.id = id;
            this.label = label;
            this.type = type;
            this.argsPrefix = argsPrefix;
        }

        public static CommandDef none(String id, String label, String argsPrefix) {
            return new CommandDef(id, label, Type.NONE, argsPrefix);
        }

        public static CommandDef toggle(String id, String label, String argsPrefix, ToggleKey key, boolean explicitOnOff) {
            CommandDef def = new CommandDef(id, label, Type.TOGGLE, argsPrefix);
            def.toggleKey = key;
            def.explicitOnOff = explicitOnOff;
            return def;
        }

        public static CommandDef stepper(String id, String label, String argsPrefix,
                                          double min, double max, double step, double defaultValue, boolean isDoubleValue) {
            CommandDef def = new CommandDef(id, label, Type.STEPPER, argsPrefix);
            def.min = min;
            def.max = max;
            def.step = step;
            def.currentValue = defaultValue;
            def.isDoubleValue = isDoubleValue;
            return def;
        }

        public static CommandDef cycle(String id, String label, String argsPrefix, String... values) {
            CommandDef def = new CommandDef(id, label, Type.CYCLE, argsPrefix);
            def.cycleValues = values;
            return def;
        }

        /** Baut den Args-String für ExecuteChaosCommandPacket (alles nach "chaos "). */
        public String buildArgsString() {
            return switch (type) {
                case NONE -> argsPrefix;
                case TOGGLE -> explicitOnOff ? argsPrefix + " " + (currentToggleTargetOn ? "on" : "off") : argsPrefix;
                case STEPPER -> argsPrefix + " " + formatValue();
                case CYCLE -> argsPrefix + " " + cycleValues[currentCycleIndex];
            };
        }

        // Bei TOGGLE: welchen Zielzustand der nächste Klick anfordert (gegenteil des aktuell bekannten Status)
        public boolean currentToggleTargetOn = true;

        public String formatValue() {
            return isDoubleValue ? String.format("%.1f", currentValue) : String.valueOf((int) currentValue);
        }

        public void stepUp() {
            currentValue = Math.min(max, currentValue + step);
        }

        public void stepDown() {
            currentValue = Math.max(min, currentValue - step);
        }

        public void cycleNext() {
            currentCycleIndex = (currentCycleIndex + 1) % cycleValues.length;
        }
    }

    public static final List<CommandDef> COMMANDS = List.of(
        // ===== NONE =====
        CommandDef.none("reset", "Chaos Reset", "reset"),
        CommandDef.none("level", "Chaos Level (Info)", "level"),
        CommandDef.none("wave", "Wave erzwingen", "wave"),
        CommandDef.none("forceboss", "Boss-Wave erzwingen", "forceboss"),
        CommandDef.none("spawnsapper", "Sapper spawnen", "spawnsapper"),
        CommandDef.none("night", "Nacht erzwingen", "night"),
        CommandDef.none("setvillage", "Village Core setzen", "setvillage"),
        CommandDef.none("resetvillage", "Village zuruecksetzen", "resetvillage"),
        CommandDef.none("corehp", "Core HP (Info)", "corehp"),
        CommandDef.none("cleanbars", "Bossbars bereinigen", "cleanbars"),
        CommandDef.none("removetower", "Turm entfernen", "removetower"),
        CommandDef.none("listtowers", "Tuerme auflisten (Info)", "listtowers"),
        CommandDef.none("cleartowers", "Alle Tuerme entfernen", "cleartowers"),
        CommandDef.none("setup_workplaces", "Arbeitsplaetze auto-einrichten", "setup_workplaces"),
        CommandDef.none("reset-economy", "Economy zuruecksetzen", "reset-economy"),
        CommandDef.none("clearnpcs", "Alle NPCs entfernen", "clearnpcs"),
        CommandDef.none("speed_status", "Speed-Status (Info)", "speed status"),

        // ===== TOGGLE =====
        CommandDef.toggle("waves", "Waves", "waves", ToggleKey.WAVES, true),
        CommandDef.toggle("speed", "Speed-Modus", "speed", ToggleKey.SPEED, true),
        CommandDef.toggle("autodrop", "Auto-Drop", "autodrop", ToggleKey.AUTODROP, true),
        CommandDef.toggle("scoreboard", "Scoreboard", "scoreboard", ToggleKey.SCOREBOARD, false),

        // ===== STEPPER =====
        CommandDef.stepper("add", "Chaos hinzufuegen", "add", 1, 1000, 10, 50, false),
        CommandDef.stepper("set", "Chaos setzen", "set", 0, 1000, 10, 0, false),
        CommandDef.stepper("setwall", "Mauer-Radius setzen", "setwall", 5, 128, 5, 30, false),
        CommandDef.stepper("speed_baseline", "Speed-Baseline", "speed baseline", 0.1, 10000, 0.5, 5.0, true),

        // ===== CYCLE =====
        CommandDef.cycle("givetower", "Turm geben", "givetower",
            "archer", "cannon", "healer", "armor"),
        CommandDef.cycle("setworkplace", "Arbeitsplatz setzen", "setworkplace",
            "fighter", "gatherer", "crafter", "healer"),
        CommandDef.cycle("leaderboard", "Leaderboard anzeigen", "leaderboard",
            "damage", "kills", "level", "waves", "healing")
    );
}
