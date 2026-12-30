package com.chaosstream.command;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * MP9: Name → {@link ViewerCommand}. Neue externe Commands in der passenden
 * {@code *Commands}-Klasse registrieren. Ohne Manager-Referenzen, die holt jeder Command selbst
 * (GameContext).
 */
public final class ViewerCommandRegistry {
    private static final ViewerCommandRegistry DEFAULT = createDefault();

    private final Map<String, ViewerCommand> commands = new LinkedHashMap<>();

    private static ViewerCommandRegistry createDefault() {
        ViewerCommandRegistry registry = new ViewerCommandRegistry();
        ChaosCommands.register(registry);
        WorldCommands.register(registry);
        NpcCommands.register(registry);
        ViewerEventCommands.register(registry);
        return registry;
    }

    public static ViewerCommandRegistry get() {
        return DEFAULT;
    }

    void register(String name, ViewerCommand command) {
        if (commands.put(name, command) != null) {
            throw new IllegalStateException("Command doppelt registriert: " + name);
        }
    }

    /**
     * @return false, wenn der Command unbekannt ist
     */
    public boolean execute(String name, CommandCall call) {
        ViewerCommand command = commands.get(name.toLowerCase(Locale.ROOT));
        if (command == null) return false;
        command.execute(call);
        return true;
    }

    public Set<String> names() {
        return Collections.unmodifiableSet(commands.keySet());
    }
}
