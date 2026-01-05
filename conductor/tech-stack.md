# Tech Stack: Chaos Stream Mod

## Core Technologies
- **Language:** Java 17 (Source and Target Compatibility)
- **Framework:** Minecraft Fabric 1.20.1
- **Build System:** Gradle 8.8 (using `gradle-loom`)

## Key Dependencies
- **Fabric API:** 0.92.6+1.20.1 (Primary modding API)
- **Gson:** 2.10.1 (JSON parsing for persistence and commands)
- **SLF4J:** Logging interface for Minecraft/Fabric
- **JUnit 5:** 5.9.3 (Unit testing framework)

## Integration & Infrastructure
- **Streamerbot:** External integration via file system monitoring (`chaos-commands/` directory).
- **Persistence:** Local JSON files (`chaos-data.json`, `npcs.json`, `pending-levelups.json`) for server-side state management.

## Architecture
- **Server-Side Only:** Designed to run on the server without requiring client-side mod installation (except for custom rendering/UI features if enabled).
- **Thread Safety:** Uses concurrent collections and safe task scheduling for file watching and entity spawning.
- **Event-Driven:** Leverages Fabric callbacks (`ServerTickEvents`, `CommandRegistrationCallback`) for mod logic.
