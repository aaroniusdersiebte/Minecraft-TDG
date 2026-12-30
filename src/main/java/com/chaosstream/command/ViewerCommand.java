package com.chaosstream.command;

/** Ein externer Command (Streamerbot/Visualizer). Läuft auf dem Server-Thread. */
@FunctionalInterface
public interface ViewerCommand {
    void execute(CommandCall call);
}
