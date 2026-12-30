package com.chaosstream.command;

/** Ein externer Command (Streamerbot/Visualizer). Läuft auf dem Thread des Aufrufers. */
@FunctionalInterface
public interface ViewerCommand {
    void execute(CommandCall call);
}
