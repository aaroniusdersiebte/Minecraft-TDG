# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository Overview

This is **Chaos Stream Mod**, a Minecraft Fabric server mod for Minecraft 1.20.1 that enables streaming-focused gameplay with chaos-based mechanics and viewer interaction features. The mod is designed for streamers to create engaging content through a chaos meter system that dynamically spawns waves of hostile mobs, with integration for external control via Streamerbot.

## Development Commands

- `./gradlew build` (Linux/Mac) or `gradlew.bat build` (Windows) - Build the mod JAR
- `./gradlew clean build` - Clean build (removes intermediate artifacts)
- JAR output location: `build/libs/chaos-stream-mod-1.0.0.jar`
- `./gradlew deploy` (Windows: Doppelklick `modspeichern.bat`, baut in WSL) - JAR bauen und in die Mods-Ordner von
  Client und Server kopieren; alte `chaos-stream-mod-*.jar` dort werden entfernt. Andere Ziele: `-PclientModsDir`/`-PserverModsDir`
- CI: `.github/workflows/test.yml` führt `./gradlew test` bei Push/PR aus

## ⚠️ Build-Fehler Checkliste

### Häufige Fehler vermeiden:
- **Fehlende Imports:** Wenn neue Klassen verwendet werden → Imports hinzufügen
  - Beispiel: `NPCManager`, `WorkerNPC` in FileWatcher.java
- **Read before Edit:** File muss vor Edit mit Read-Tool gelesen werden
- **Package-Struktur beachten:** `com.chaosstream.npc.*` für NPC-Klassen

### Gelernt in diesem Chat:
- FileWatcher.java: Imports für NPCManager + WorkerNPC fehlten bei award_xp Command

## Key Features

### Chaos Meter System
- **Persistent Chaos Tracking**: Chaos level survives server restarts via `chaos-data.json`
- **Automatic Decay**: Chaos decreases by 1 point per minute when not actively controlled
- **Spawn Multiplier**: Maps chaos level (0-500+) to spawn multiplier (1.0x-5.0x)
- **Tiered Scaling**: Different mob spawn counts based on chaos breakpoints (25, 50, 100, 150+)

### Monster Wave System
- **5-Phase Wave Progression**: Warning → Wave 1-5 with cooldowns between waves
- **Night-Gated Spawning**: Waves only spawn during in-game night (13000+ ticks)
- **Dynamic Difficulty**: Mob tier and equipment scaling with chaos level
  - Tier 1 (Chaos 0-50): Basic mobs, no armor
  - Tier 2 (Chaos 51-100): Leather armor, speed buffs
  - Tier 3 (Chaos 101-200): Iron armor, strength buffs, increased HP
  - Tier 4 (Chaos 201-300): Diamond armor, enchantments, major HP boost
  - Tier 5 (Chaos 300+): Netherite armor, fire resistance, glowing effect
- **Visual Effects**:
  - Obsidian ring markers with glowstone centers at spawn locations
  - Portal particles (continuous ambient effect)
  - Soul fire flames + large smoke on wave spawn
  - **Lightning strikes** at spawn locations (cosmetic, no damage)
  - Color-coded boss bars (RED) with countdown timers
  - Firework explosions for special events
- **Sound System** (NEW):
  - Warning phase: Ender dragon growl
  - Wave spawn: Raid horn (pitch increases per wave) + Wither spawn (waves 4-5)
  - Ambient: Portal sounds during active phases
  - All spawn events have dedicated sound effects


## Development Notes

- **Server + Client-Mod** (`fabric.mod.json`: `environment: "*"`, Entrypoints `ChaosMod` + `client/ChaosClient`)
  - Die Mod registriert einen eigenen Entity-Typ (`npc/entity/ModEntities.CUSTOM_WORKER`) → Fabric-Registry-Sync
    verlangt die Mod auch auf dem Client. **Vanilla-Clients können nicht joinen**; Zuschauer/Mitspieler brauchen die Mod.
  - Nur mit Client-Mod: Worker-Renderer, HUD-Overlays (`client/hud/`: Speed-Meter, Chaos-Liste, Follower-Modus,
    Player-XP, Ressourcenfluss, Viewer-Events, Glücksrad), Screens (Village-Terminal `H`, Player-Upgrades `L`,
    Base-Upgrades, NPC-Details), Keybinds (`G` Follower-Modus), Netzwerkpakete (`network/`, `client/ClientNetworkHandler`)
  - Rein serverseitig (wirken auch ohne Blick auf den Client): Chaos-Meter, Wellen, Spawns, Boss-Bars, Partikel/Sounds,
    Scoreboard, Streamerbot/Visualizer-Dateischnittstelle, JSON-Persistenz, OBS-Export
- Uses modern Minecraft 1.20.1 APIs with Fabric
- Thread safety is critical due to file watcher thread
- Wave system heavily relies on precise tick counting
- Spawn markers are visual-only (obsidian/glowstone blocks)
- Loot generation for lootboxes is randomized and configurable
- **Sound System** (NEW): Uses `ServerWorld.playSound()` API with long seed parameter (0L for default)
- **Visual Effects** (NEW): Extensive particle systems (15+ particle types) and cosmetic lightning strikes
- **Manager-Lebenszyklus (MP9)**: Alle Server-Manager leben im `GameContext`; `ChaosMod.startContext()` legt ihn in
  SERVER_STARTING neu an, SERVER_STOPPED verwirft ihn. Neue Manager: `getInstance()` =
  `GameContext.get(X.class, X::new)`, kein `static instance`, Referenzen nicht in statischen Feldern/Listenern merken.
  Statischer Zustand außerhalb bekommt `reset()` und kommt in `ChaosMod.resetStaticState()`.
- **Externe Commands (MP9)**: in `command/*Commands` bei `ViewerCommandRegistry` registrieren (kein switch mehr im
  `FileWatcher`), Namen in `ViewerCommandRegistryTest` ergänzen.
- **Aufteilung (MP9)**: `npc/NPCManager` (Daten/Spawn) + `NpcAi`, `NpcAiWatchdog`, `NpcLifecycle`, `NpcCleanup`;
  `network/NetworkHandler` (Receiver + Fassade) + `*Sync`, `NpcActions`; `client/VillageTerminalScreen` + Tabs in
  `client/terminal/`.
- **Persistenz (MB2/3/9)**: Neue JSON-Dateien immer über `util/DataFiles` – `world(name)` für Spielstand
  (`<level-name>/chaosstream/`, level-name aus `server.properties`), `exchange(name)` für Visualizer-Austausch (Root),
  schreiben mit `DataFiles.atomicWriter(file)`, lesen mit `DataFiles.reader(file)` (.bak-Fallback).
  Neue Manager in `ChaosMod.saveAll()` eintragen (Autosave 60 s / Wellen-Ende / Tageswechsel).
- **Datei-IO async (MP2)**: `atomicWriter`/`DataFiles.writeAsync` serialisieren auf dem Aufrufer-Thread und
  schreiben im Thread `ChaosStream-IO` (mehrfache Writes derselben Datei werden zusammengefasst). `DataFiles.reader()`
  wartet auf ausstehende Writes derselben Datei; Server-Stop + JVM-Ende rufen `DataFiles.flush()`.
  Wer direkt nach dem Speichern per `File.exists()`/`Files.read*` prüft (Tests!), vorher `DataFiles.flush()`.
- **Balancing als JSON (MP8)**: Zahlen für Wellen, Klassen, Türme, Kosten, Rezepte, Themen stehen in
  `chaos-balance.json` (Server-Root, `config/BalanceConfig`), Standardwerte **nur** in
  `src/main/resources/chaos-balance.default.json`; `/chaos reload`. Neue Balancing-Zahlen dort eintragen statt als
  Java-Konstante. Ohne Registry-Zugriff (IDs sind Strings, Auflösung in `config/BalanceRegistry`). WaveManager und
  NightDirector halten die Konfig je Nacht fest; Chat-Kosten (`!revive` usw.) liegen weiter im Visualizer.
  Tooltip der Turm-Stufen (`describeBonus`) zeigt auf fremden Clients die Standardwerte.
- **Tick-Profiler (MP1)**: `/chaos perf` (Ø/max ms pro Bereich, letzte 60 s; `/chaos perf reset`). Neue Tick-Aufrufe
  in `ChaosMod` mit `TickProfiler.run("Name", () -> ...)` umschließen; NPC-KI wird in `CustomWorkerEntity.tickMovement` gemessen.
- **Balancing-Simulator (MP10)**: `./gradlew balancingSim -PsimArgs="--dir <Server-Ordner>"` (Paket `sim/`, Optionen in
  `BalancingSimulator.USAGE`) wertet `balancing-log.jsonl` aus und simuliert Wellen + Wirtschaft ohne Spiel. Zahlen aus
  `chaos-balance.json`; `--difficulty <Stufe>`/`--finale true` rechnen Saison-Stufe und Finale; der **Ablauf** ist nachgebaut → bei Änderungen an WaveManager, `SpawnUtils.applyTier*`,
  `ResourceManager`/`ProductionChain` in `sim/` nachziehen.
- **NPC-Persistenz (MP3)**: `npcs.json`-Format in `npc/NPCPersistence` (toJson/fromJson), nicht mehr in `NPCManager`.
- **Command Queue**: All viewer commands are queued and executed safely on server thread
- **Enhanced Spawn Effects**: Every spawn type has unique particles, sounds, and visual feedback
- **Live Statistics** (NEW): Real-time JSON-Export für OBS, In-Game Scoreboard (Sidebar), Leaderboards
- **Performance:** Stats-Export mit 1-Sekunden-Cache, Scoreboard mit optimierten Updates



## Build & Test Commands
- **Build**: `./gradlew build` (Linux/Mac) oder `gradlew.bat build` (Windows)
- **Clean Build**: `./gradlew clean build` - löscht Zwischenprodukte und baut neu
- **JAR Output**: `build/libs/chaos-stream-mod-1.0.0.jar`
- **Test**: `./gradlew test` – JUnit 5 + Mockito unter `src/test/java` (Logik-Tests: Chaos-Skalierung, Wellen, Targeting, Expeditionen, NPCManager). Gameplay zusätzlich manuell in-game testen
  - Läuft über `fabric-loader-junit` (Knot + Access-Widener) im Ordner `build/test-run/` (wird je Lauf geleert).
  - Tests, die `NPCClass`/Items/Blocks berühren: `@BeforeAll` → `TestBootstrap.init()` (sonst „Not bootstrapped" und
    die Klasse ist für den ganzen Test-JVM vergiftet).

## Code Style Guidelines

### Java Version & Dependencies
- Java 17 source/target compatibility (nicht Java 8)
- Minecraft 1.20.1 mit Yarn mappings 1.20.1+build.10
- Fabric API 0.92.6+1.20.1 als primäre Abhängigkeit
- Gson 2.10.1 für JSON-Verarbeitung

### Imports & Formatting
- Minecraft imports zuerst, dann Fabric API, dann Java Standard Library
- Gruppierte Imports mit Leerzeilen zwischen Gruppen
- Keine Wildcard-Imports (*)
- Statische Imports nur für häufig verwendete Konstanten

### Naming Conventions
- **Klassen**: PascalCase (ChaosManager, SpawnHandler, FileWatcher)
- **Variablen/Methoden**: camelCase (chaosLevel, spawnHandler, getChaosLevel)
- **Konstanten**: UPPER_SNAKE_CASE (MOD_ID, DECAY_INTERVAL, SAVE_FILE)
- **Package-Struktur**: `com.chaosstream.*` mit Subpackages (client, network, npc, economy, combat)
- **Logger**: `LOGGER` (SLF4J Instanz)

### Architectural Patterns
- Singleton-Pattern für Manager-Klassen (StatsManager.getInstance())
- Thread-Safe Queue-System für Commands (ConcurrentLinkedQueue)
- Event-Driven Design mit Fabric Callbacks (CommandRegistrationCallback, ServerTickEvents)
- JSON-Persistenz für Daten (Gson mit Pretty-Printing)
- Manager-Pattern für komplexe Systeme (ChaosManager, VillageManager, TowerManager)

### Fehlerbehandlung & Logging
- SLF4J Logger für alle Klassen: `private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);`
- Try-Catch für File-IO, JSON-Parsing und Netzwerk-Operationen
- Thread-Safe Operations bei Background-Processing (AtomicBoolean, ConcurrentHashMap)
- Konsistente deutsche Error-Nachrichten in Chat und Logs
- Graceful Degradation bei Fehlern (nicht crashen)

### Code Dokumentation
- Javadoc für public Methoden mit @param und @return
- Deutsche Kommentare für komplexe Logik
- Inline-Kommentare für wichtige Entscheidungen
- Konstanten mit erklärenden Kommentaren


# CLAUDE.md Update - XP & Stat-System

Füge folgenden Abschnitt zur CLAUDE.md hinzu:

---

## XP & Stat-System (NEU)

Worker-NPCs können jetzt XP sammeln, leveln und individuelle Stats upgraden.

### XP-Quellen
- Ressourcen gesammelt: `xp.per_resource` (4) je selbst gesammelter Einheit (automatisch alle 2 Min; Follower ebenso)
- Monster getötet: 20 XP/Kill
- Heilung durchgeführt: 10 XP
- Reparatur durchgeführt: 10 XP

### Level-System
- Skalierung: 100 * (Level ^ 1.5) - Exponentielles Scaling
  - Level 1→2: 100 XP
  - Level 5→6: 559 XP
  - Level 10→11: 1581 XP
  - Level 20→21: 4472 XP
- Bei Level-Up: 3 zufällige Stat-Optionen (60% Common, 30% Rare, 10% Epic)
- Timeout: 5 Minuten zum Antworten via `!upgrade 1/2/3`

### 9 Stats
1. **STR** (Stärke) - Nahkampfschaden/Heilung/Reparatur +10%/Punkt ✅
2. **DEF** (Zähigkeit) - Armor-Attribute: 1 Armor-Point/Punkt (~4% Reduction/Point, max 75%) ✅
3. **DEX** (Geschick) - Angriffsgeschwindigkeit +5%/Punkt ✅
4. **CRIT** (Präzision) - Doppelschaden/Heilung/Reparatur % (max 50%) ✅
5. **HP** (Vitalität) - Maximale HP (+1/Punkt) ✅
6. **SPEED** (Arbeitsmoral) - Ressourcen-Output +1%/Punkt ✅
7. **EFF** (Expertise) - Double-Drop % (max 50%) ✅
8. **MOVE** (Laufgeschwindigkeit) - +1%/Punkt ✅
9. **REGEN** (HP-Regeneration) - 0.1 HP/5 Sek/Punkt ✅

### Neue Klassen (Package: `com.chaosstream.npc.stats`)
- **XPManager** - Singleton für XP-Tracking und Level-Up-System
- **StatApplicationManager** - Singleton für Stat-Anwendung auf NPCs
- **NPCStat** - Enum mit allen 9 Stats
- **StatContainer** - Container für Worker-Stats (EnumMap)
- **LevelUpOption** - Level-Up-Option mit Rarity (COMMON/RARE/EPIC)
- **PendingLevelUp** - Ausstehender Level-Up mit 5-Min-Timeout

### Modifizierte Klassen
- **WorkerNPC** - Erweitert um `xp`, `level`, `stats` (StatContainer)
- **NPCManager** - Persistenz erweitert, Attribute-Modifiers beim Spawn
- **NPCGoals** - XP-Vergabe + Stat-Anwendung (Damage/Crit/Heal/Repair)
- **ResourceManager** - XP-Vergabe für Ressourcen
- **FileWatcher** - Neuer Command: `levelup_choice`

### Persistenz
- **npcs.json** - Erweitert um `xp`, `level`, `stats` (JsonObject)
- **pending-levelups.json** - Neue Datei für ausstehende Level-Ups (Streamerbot-Export)

### Streamerbot-Integration
- **Export:** `pending-levelups.json` (Array von Level-Up-Events)
- **Command:** `levelup_choice` mit `viewer_name` und `choice` (1-3)
- **Test-Script:** `test-all.bat` (simuliert Streamerbot-Commands)

### Thread-Safety
- XPManager nutzt ConcurrentHashMap für pendingLevelUps
- Alle XP-Awards laufen auf Server-Thread (via awardXP)
- StatContainer nutzt EnumMap (optimiert, Server-Thread-only)

## NPC AI-System (Kritische Architektur)

### Goal-basierte AI
NPCs nutzen Minecraft's `GoalSelector` mit priorisierten Goals:
- **Priority 1**: Combat (FollowerCombatGoal / AttackHostileMobsGoal)
- **Priority 2**: Follow/Work (FollowPlayerGoal / WorkGoals)
- **Priority 10**: Passive (PassiveRegenGoal)

### Dynamische Modus-Anpassung
Goals lesen den Follower-Modus (AGGRESSIVE/DEFENSIVE) **dynamisch** via `updateDistancesFromMode()`:
- Wird in `canStart()`, `shouldContinue()` und `tick()` aufgerufen
- Keine Goal-Neuerstellung bei Modus-Wechsel nötig!

### ⚠️ KRITISCH: GoalSelector-Regeln
**NIEMALS `goalSelector.clear()` direkt – immer `npc/goals/GoalReset.resetAll(mob)`!**
- Ursache (Bytecode 1.20.1 geprüft): `clear()` = nur `goals.removeIf(...)`. Laufende Goals bleiben in
  `goalsByControl` als „running“ stehen, belegen MOVE/LOOK/TARGET für immer, werden nie getickt und
  ihr `stop()` läuft nie (→ Anti-Zerg-Zählung leakt). Nur Prio 0 kann sie verdrängen → NPC "friert ein".
- `GoalReset.resetAll` stoppt laufende + verwaiste Goals (Access-Widener auf `goalsByControl`), dann `clear()`.
- **KI-Watchdog** `NPCManager.tickAiWatchdog` (alle 5 s, `/chaos perf` „NPC-KI-Watchdog“): verwaiste Goals →
  sofort Reset; Kampf-NPC steht 10 s still trotz Gegner ≤ 12 Blöcke → Reset (Cooldown 30 s), Log `[KI-Watchdog]`.
  Räumt auch `CombatGoals.targetAssignments` (tote/entladene Gegner) auf.

### KI-Bausteine (NPC)
- `npc/goals/TargetScoring` – Zielwahl per Score (Distanz, Core-Nähe, Bedrohung, Rest-HP, Anti-Zerg);
  laufender Kampf wechselt via `CombatGoals.switchIfBetter` nur bei Vorsprung ≥ `SWITCH_MARGIN` (Hysterese).
- `npc/HostileCache` – Gegner-Snapshot pro Welt (≤ 5 Ticks alt); Goals fragen hier statt `getEntitiesByClass`.
- `npc/goals/StuckDetector` – 60 Ticks < 1 Block → Repath, nach 2× Sprung/Kurz-Teleport (nie durch Mauern).
- `PatrolNearCoreGoal`: fester Posten je NPC (UUID-Hash → Winkel, Ring 8 Blöcke); Heiler hinter der Front.

### Gegner-KI (Paket `enemy/`)
- `WaveTactics` (Tick alle 20 Ticks, `/chaos perf` „Gegner-KI“): Rollen `WaveRole` CORE/HUNTER/FLANKER/
  COMMANDER/SPECIAL (Tag `chaos_role_*`), Sammeln an der Spawnstelle (70 % oder 8 s), Formation hinter
  Kommandant ab Tier 3, Mauer-Schwachstelle (`WallBlueprintManager.getSectorAnalysis()`, 16 Sektoren, 5-s-Cache),
  Anti-Stuck (20 s → Umleitung, +15 s → Teleport außerhalb der Mauer). Zustand nur im Speicher.
  Neue Wellen-Mobs in `WaveManager.spawnWaveMobs` registrieren, Sonder-Mobs via `registerSpecial`.

### Combat-Goal Lifecycle
1. `canStart()` → Sucht Target, prüft Distanzen
2. `start()` → Setzt `inCombat=true`, Grace-Period startet
3. `tick()` → Angriff, Navigation, Cooldown-Management
4. `shouldContinue()` → Prüft Target/Owner-Distanz
5. `stop()` → **MUSS** alle States resetten (`target=null`, `attackCooldown=0`, `inCombat=false`)

### Bekannte Pitfalls
- **attackCooldown in stop() resetten** - Sonst Deadlock (canStart() blockiert ewig)
- **canSee() Check vermeiden** - Verursacht Freeze wenn Target hinter Wand verschwindet
- **Grace-Period** bei neuen Kämpfen - Verhindert sofortiges Abbrechen bei Distanz-Änderungen

## Visualizer-Integration

### Architektur
```
Twitch/YT Chat -> Streamerbot -> Visualizer (Commands + Punkte) -> chaos-commands/*.json -> Minecraft Mod
                      |
              chaos-input.json (alle 5s, inkl. Live-chaos_* vom ChaosCounterModule)
                      |
              Minecraft Mod (Rohmetriken: nachts Chaos-Check + live Speed-Modus; chaos_* nur informativ)
```

### Visualizer-Pfad
`/home/aaorn/visual/` (WSL) bzw. `C:/Streaming/Code/visual/` (Windows)

### Relevante Visualizer-Dateien
| Datei | Beschreibung |
|-------|--------------|
| `src/modules/MinecraftModule/index.js` | Hauptmodul - Chat-Commands, Level-Up-Polling, Chaos-Export |
| `src/modules/MinecraftModule/CommandHandler.js` | Verarbeitet !spawn, !class, !spec, !upgrade, !points, !revive, !surprise, !support, !push |
| `src/modules/MinecraftModule/ChaosDataCollector.js` | Sammelt Rohmetriken (viewers, chat_speed, subs, donations) + schreibt Live-`chaos_*` aus `global.chaosCounterModule.getState()` |
| `config/modules/MinecraftModule.json` | Modul-Konfiguration (Pfade, Kosten, Klassen) |

### WebSocket-Bridge (MP6, Paket `bridge/`)
Hauptweg zwischen Mod und Visualizer; die Dateien unten bleiben als **Fallback** (Test-.bat, Streamerbot).
- `ws://127.0.0.1:25580`, Konfig + Tokens in `chaos-bridge.json` (Server-Root, wird erzeugt, nicht im Git/Backup).
  `token` = Vollzugriff (nie mit Origin-Header, also nie Browser), `overlay_token` = nur `overlay-state`
  (steht als `ws{port,token}` in `overlay-state.json`, `stream-overlay.html` schaltet damit auf Push um).
- Client → Mod: `auth`, `command` (braucht `command_id`, Antwort `ack`), `chaos_input`. Mod → Client:
  `results | levelups | viewer_npcs | expeditions | overlay`, `data` = Inhalt der jeweiligen Datei.
  Gepusht wird automatisch bei jedem `DataFiles.writeAsync` einer Austauschdatei (Tabelle `Bridge.CHANNELS`).
- Beide Wege laufen durch `FileWatcher.dispatch` (Duplikat-Schutz per `command_id`, `chaos-commands-seen.json`);
  darin nie auf den Server-Thread warten.
- Datei-Eingang (MB17): `bridge/CommandInbox` scannt `chaos-commands/` ohne Wartezeiten (Watch-Events wecken nur
  auf). Schreiber sollten tmp + rename nutzen; halbe Dateien werden 2 s lang erneut gelesen, dann → `error/`.
- Visualizer-Client: `src/modules/MinecraftModule/BridgeClient.js` (ohne `ack` in 3 s → Command als Datei).
- Status: `/chaos selftest` (Zeile „Bridge“).

### Chat-Commands (via Visualizer)
| Command | Kosten | Beschreibung |
|---------|--------|--------------|
| `!spawn [klasse]` | 0 | Spawnt NPC (optional mit Klasse) |
| `!class [rolle]` | 0 | Wechselt die Rolle (fighter/gatherer/crafter/healer) |
| `!spec 1/2` | 0 | Spezialisierung ab Level 10 |
| `!upgrade 1/2/3` | 0 | Waehlt Level-Up-Option |
| `!say [text]` | 0 | Sprechblase über dem eigenen NPC |
| `!points` | 0 | Zeigt Punktestand |
| `!stats` / `!mynpc` | 0 | Eigener NPC: Klasse, Level, XP, Kills, Top-Stat, Status |
| `!revive [npc]` | 10 | Wiederbelebt NPC |
| `!surprise` | 10 | Gluecksrad |
| `!support` | 10 | Temporaerer Iron Golem |
| `!push [npc]` | 10 | Stat-Boost fuer NPC |

### Kommunikation Visualizer -> Mod
- **Chat-Nachrichten**: `global.streamerbotClient.sendChatMessage(message, platform)`
- **Punkte-System**: `global.pointsService.getPoints(username)`, `.subtractPoints(username, amount)`
- **Commands**: JSON-Dateien in `chaos-commands/` (z.B. `1234567890_spawn_worker.json`)

### Chaos-Input-Format (`chaos-input.json`)
Wird vom Visualizer alle 5s geschrieben (`chaosExportInterval`).
```json
{
  "duration_hours": 1.5,
  "viewers": 42,
  "chat_speed": 3.5,
  "likes": 15,
  "subs": 2,
  "donations_euros": 5.00,
  "chaos_level": 342.7,
  "chaos_display": 343,
  "chaos_tier": 2,
  "chaos_tier_name": "Es geht los",
  "chaos_streak": 4,
  "chaos_effect_level": 2,
  "timestamp": "2026-01-17T15:30:00"
}
```
- `duration_hours`..`donations_euros`: Rohmetriken – Basis des **nächtlichen** Chaos-Checks
  (`ChaosCheckManager`) + Live-`chat_speed` für den Speed-Modus (`TickRateManager`).
- `chaos_*`: Live-Wert des Visualizer-`ChaosCounterModule` (Overlay-Chaos). **Nur
  informativ** – `StreamStatsReader.StreamStats` parst sie (`hasLiveChaos()`), der
  nächtliche Chaos-Check nutzt sie NICHT. Fehlen, wenn das Chaos-Counter-Modul im
  Visualizer aus ist (`chaos_tier == 0`).

### Level-Up-Flow
1. NPC erreicht Level-Up -> `pending-levelups.json` wird geschrieben
2. Visualizer pollt Datei alle 5 Sekunden
3. Bei neuem Level-Up: Chat-Nachricht `@User Level Up! Waehle: 1/2/3`
4. User antwortet mit `!upgrade 1`
5. Visualizer schreibt `levelup_choice` JSON -> Mod verarbeitet

### viewer-npcs.json (Mod -> Visualizer)
`ViewerNpcExporter` schreibt alle 5s (nur bei Änderungen) `{ "npcs": [ { viewer_name, class, level, xp,
xp_next, kills, status, days_survived, streams, veteran_stars, top_stat?, top_stat_value? } ] }`; `status`: `alive|dead|expedition|inactive`.
Basis für `!stats` / `!mynpc`.

### command-results.json (Mod -> Visualizer, MZ1)
Jede Visualizer-Command-Datei trägt `command_id` (= Dateinamen-Präfix `<ms>_<seq>`). Die Mod meldet
über `viewer.CommandResultManager` (`success` / `fail(reasonCode)` / `queued`) je ID ein Ergebnis;
Datei hält max. 100 Einträge / 10 Min, atomar geschrieben, liegt neben `pending-levelups.json`.
```json
{ "results": [ { "command_id": "1733590000000_007", "command": "levelup_choice", "viewer_name": "Bob",
  "status": "failed", "success": false, "reason": "no_pending_levelup",
  "message": "Du hast gerade kein offenes Level-Up.", "timestamp": 1733590000500 } ] }
```
- `status`: `ok` | `failed` (Visualizer erstattet abgebuchte Punkte) | `queued` (Zwischenstand, Endergebnis folgt).
- `message` ist fertiger Chat-Text ohne `@User` und ohne §-Codes; Visualizer pollt alle 2 s
  (`commandResultCheckInterval`), offene IDs verfallen nach 5 Min (`commandResultTimeoutMs`; queued: 60 Min).
- Neue Commands: `commandId` aus `handleCommand` durchreichen und an jedem Abbruch-/Erfolgspfad melden.

### overlay-state.json (Mod -> OBS/Visualizer, MO1–MO3)
`overlay/OverlayStateExporter` schreibt jede Sekunde (bei Änderung, sonst alle 5 s als Heartbeat; atomar) in den Server-Root:
`version, timestamp, paused, chaos{level,multiplier,tier}, wave{number,max,phase,active,countdown_seconds,enabled},
night{is_night,day,theme,warmup}, core{exists,hp,max,percent}, npcs{alive,dead,top[{rank,name,class,level,kills}]},
events[{timestamp,type,icon,text}] (max 5, neuestes zuerst), night_summary{night,kills,npc_deaths,revives,mvp_*,
chaos_start/end/delta,core_*,created_at,shown_until}|null`. `stream-overlay.html` liest nur diese Datei;
`stream-stats.json` & Co. laufen unverändert weiter.
- **Event-Ticker** (`overlay/EventTicker.add(type, icon, text)`, thread-safe): neue Ereignisse dort melden.
  Gespeist aus FileWatcher (`onCommand`), ViewerEventManager, CameraMoment, WaveManager.startWave, NPC-Join, Game-Over.
- **Nacht-Bilanz** (`overlay/NightSummary`): Start in `DayNightManager.onNightStart`, Ausgabe bei Tagesanbruch
  (Titel über `CameraMoment.custom`, Chat, Ticker, Overlay-Karte 20 s); bei Game-Over verworfen.
- **Show-Settings** in `chaos-settings.json`: `sound_volume` (0–1, jeder Mod-`playSound` läuft über
  `util/SoundMix.v()` – neue Sounds bitte genauso!), `ambient_portal_sound`, `particle_quality` (low|medium|high,
  `util/ParticleBudget` + `mixin/ServerWorldParticleMixin` skaliert alle Server-Partikel), `event_ticker_actionbar`.
  Commands: `/chaos sound <0-100>|portal on|off`, `/chaos particles low|medium|high`, `/chaos ticker on|off`;
  Knöpfe in der SHOW-Zeile des KONSOLE-Tabs.

### Stream-Sicherheit (MS1–MS7, Paket `safety/`)
- **Hook:** `FileWatcher.runCommand` (Server-Thread, MB13) ruft `StreamSafety.intercept(command, json)` vor `handleCommand`:
  Klemmwerte (`CommandGuard.clamp`), Pause-Puffer, Schutzregeln, globaler Cooldown. Abgefangen → `fail`
  (`cooldown`, `streamer_protected`, `paused_buffer_full`) bzw. `queued` im Pause-Puffer.
  **Neue Zuschauer-Commands mit Zahlenfeldern → Klemmung in `CommandGuard.clamp` ergänzen.**
- **Konfig:** `chaos-safety.json` (Root, eigene Datei, `StreamSafetyConfig`), `/chaos safety reload`.
- **Pause (MS1):** `PauseController` (Flag weiter in `ChaosSettingsManager`), Bossbar „⏸ PAUSE“, Replay nach
  Resume über `FileWatcher.replayCommand` (1 Befehl / 2 s). `PASS_THROUGH` = Befehle, die nie gepuffert werden.
  Hotkey Pause-Taste → `/chaos pause toggle`.
- **Schutzschild (MS3):** `StreamerShield` (ALLOW_DAMAGE): 3 s nach Teleport / erstem Zuschauer-TNT-Treffer
  (TNT trägt Tag `chaos_viewer_tnt`), sichere Teleport-Ziele, TNT-Sperre bei Bosskampf / HP < 30 %.
- **Not-Aus (MS4):** `/chaos panic` 2× in 5 s. **Selbsttest (MS5):** `/chaos selftest`, siehe `STREAM-CHECKLISTE.md`.
- **Visualizer-Watchdog (MS6):** `VisualizerWatchdog.isOffline()` (chaos-input.json > 30 s) → Speed-Modus Normal.
- **Backups (MS7):** `backups/backup-*.zip` (Welt + Root-JSONs), Session-Start + Dämmerung, 10 rollierend.
  `/chaos rollback <n>` merkt nur vor (`backups/restore-pending.json`); eingespielt im Fabric-`preLaunch`
  (`BackupRestorePreLaunch`), alter Stand → `backups/pre-rollback-*`.

### Rollen & Ressourcen (MG10)
- `npc/NPCClass`: 4 Rollen (`Role` FIGHTER/GATHERER/CRAFTER/HEALER), je 2 Spezialisierungen ab Level 10:
  Wächter/Berserker, Bergmann/Bauer, Schmied/Baumeister, Sanitäter/Alchemist. Verhalten über
  `getRole()`, `reloadsTowers()`, `repairs()`, `heals()` abfragen, nicht über einzelne Werte.
- Commands liefern nur Basisrollen (`parseRole`); Spezialisierung nur per `!spec` (Command `specialize`) oder
  `fromSave` (Stände ohne `class_version` 2 werden auf Rolle/Spezialisierung abgebildet). Saison-Reset → Basisrolle.
- `economy/ResourceType`: MATERIAL, METAL, FOOD (gesammelt, `classes.<id>.output`), AMMO (aus Material,
  `recipes.ammo`: `material_reserve` bleibt liegen, ohne Handwerker nur `bench_batches`, Deckel `stock_limit`). Alte 12 Namen: `ResourceType.fromString` (Bestände werden summiert).
- Verbrauch: `costs.wall_repair_material`, `food_buff`, `armor_buff` (Metall, `buff_metal_reserve` bleibt für Turm-Upgrades liegen), `damage_buff` (nur mit Alchemist),
  `buff_food_reserve` (bleibt für Wiederbelebungen).
- Alte `chaos-balance.json` wird einmalig umgestellt (Klassen/Rezepte/Upgrade-Kosten neu, Sicherung `.pre-mg10`).

### Saisons (MG8, Paket `season/`)
- Standard: Saison aus 7 Nächten (`season.*` in `chaos-balance.json`), `/chaos season [on|off|next|hall]`
  (`off` = alter Endlosmodus). Stand + Ruhmeshalle: `<welt>/chaosstream/season.json` (`SeasonManager`/`SeasonState`).
- Finale (letzte Nacht): Elite- und Boss-Welle unabhängig vom Chaos, keine Aufwärmnacht. Sieg = Boss-Welle gestartet
  und Kern steht bei Tagesanbruch (ohne Boss-Welle wird das Finale wiederholt) → Stufe +1 (`chaos_per_difficulty` auf die Wellen), Abzeichen `✪` im Namensschild.
- Reset (nach Sieg automatisch ab Tick 11000, nach Niederlage via `/chaos newvillage`): Ressourcen,
  Base-Upgrades, NPC-Level/Stats; NPCs, Türme, Mauern, Spieler-Level bleiben. **Neue dauerhafte Fortschrittswerte
  in `SeasonManager.beginNewSeason` mit zurücksetzen.** Start-Boni: `season.unlocks`.
- `overlay-state.json` hat `season{enabled,number,night,nights,finale,difficulty,wins,played,result}`.

### Upgrade-Karten (MG9, Paket `cards/`)
- Bei Tagesanbruch 3 Karten (je Vorteil + Nachteil), Abstimmung `cards.vote_seconds` (120 s, steht in der Pause,
  endet spätestens zum Sonnenuntergang), ohne Stimmen/bei Gleichstand Zufall. Stapeln bis `cards.max_stacks`;
  Verfall bei Game Over / neuer Saison. `/chaos cards [start|end|reset|vote n]`.
- Stand: `<welt>/chaosstream/upgrade-cards.json`. Zahlen: `cards.<id>.bonus/malus` (positiv, Richtung in
  `UpgradeCard`). Neue Karte: Enum + Zahlen; neue Wirkung: `CardEffect` + Hook, der `CardEffects.factor/flat` liest.
  `sim/` rechnet ohne Karten.
- Stimmen: Visualizer `!karte 1/2/3` (`CardVote.js`, gebündelt `card_vote {round_id, votes}`), Ansagen aus
  `card-vote.json` (Server-Root); `overlay-state.json → cards`; HUD über `CardStatePacket`.

### Tagesaufträge (MG12, Paket `quest/`)
- Ein Ziel je Tag bis zum nächsten Morgen (Mauerseite 100 %, kein NPC-Tod, Kern unbeschädigt, N Kills, Lagerbestand),
  Belohnung Rohstoffe + NPC-XP. Stand: `<welt>/chaosstream/daily-quest.json`; Zahlen: `quests.*` in `chaos-balance.json`.
  `/chaos quest [new|reset|on|off]`; `overlay-state.json → quest`, Sidebar, `stream-overlay.html`.
- Reihenfolge in `DayNightManager`: `evaluateDawn` vor der Saison, `drawNew` nach den Karten. `sim/` rechnet ohne.
- Neuer Auftrag: `QuestType` + Zahlen + Auswahl/Titel in `DailyQuestManager`.

### Sichtbare Ausrüstung (MG13)
Rein optisch: `npc/NpcGear` leitet aus Level (Stufen ab 1/5/10/15/20, Glanz ab 25) und Klasse Waffe + Rüstung ab,
`client/render/WorkerGearFeatureRenderer` zeichnet sie (Spezialisierung = eigenes Item + Kappe in Klassenfarbe).
Keine echten Rüstungs-Items anlegen (Attribute würden das Balancing ändern).

### Fallen (MG11, Paket `trap/`)
- Chat wählt mit `!falle <richtung>` (8 Richtungen, `TrapVotes`: letzte Stimme je Zuschauer, Reset bei Tagesanbruch);
  Klassen mit `repairs()` setzen dort **tagsüber** vor der Mauer Stacheln, Barrikade (Zaun), Teerfeld (Teppich),
  `WorkGoals.BuildTrapGoal`. Ohne Stimmen: schwächste Seite. Fallen nutzen sich ab, wirken nur auf `HostileEntity`.
- Bauplan `TrapPlan`, Zahlen `traps.*` in `chaos-balance.json`, Stand `<welt>/chaosstream/traps.json`;
  `/chaos traps [sector <richtung>|build|clear]` (`build` = sofort und kostenlos, zum Testen). `sim/` rechnet ohne.
- Visualizer: `TrapVote.js` → `trap_vote {votes:{zuschauer:richtung}}`; `overlay-state.json → traps`.

### Stream-Events (MZ7, `viewer/StreamEventRewards`)
- `stream_event` mit `event_type` `sub` (Kiste + Ressourcen), `gift_sub` + `count` (Feuerwerk + Dorf-Buff), `raid` +
  `viewers` (verbündete Wölfe, gedeckelt, befristet); andere Typen drehen wie bisher das Glücksrad. Nur mit
  `/chaos autodrop on`; in der Pause gepuffert. Zahlen: `stream_events.*`.
- Visualizer: `MinecraftModule.onEvent` sendet die typisierten Events, `boot/modules.js` lässt Sub-Queue-Items aus.

### Zuschauer-Raider (MZ9, Paket `raid/`)
- `!raid` → `raid_join {viewer_name}`: Raider (Zombie/Skelett mit Namensschild, Rolle HUNTER) steigen in die laufende
  oder nächste Welle ein, einmal je Nacht, `raid.max_active`/`max_waiting` in `chaos-balance.json`.
- Kills an NPCs/Spielern/Golems zählen in `<welt>/chaosstream/raiders.json` (saisonübergreifend);
  `/chaos raid [join <name>|reset]`; `overlay-state.json → raid`. Wartende überleben keinen Neustart. `sim/` rechnet ohne.

### Sprechblasen (MZ14, Paket `speech/`)
- Kurze Sprüche bei Kampfbeginn, Level-Up, Tod, Wiederbelebung, Heilung unter 30 % HP (`SpeechManager.Line`);
  Text als TrackedData an `CustomWorkerEntity.say`, gezeichnet in `CustomWorkerRenderer`.
- `!say <Text>` → `npc_say {viewer_name, message}`: `SpeechFilter` (Links, Sperrwörter), Cooldown je Zuschauer.
  Einstellungen `say_*` in `chaos-safety.json` (`say_enabled`, `say_max_length`, `say_cooldown_seconds`,
  `say_blocked_words`), `/chaos safety reload`.

### Wetten auf die Nacht (MZ11, Paket `bet/`)
- `!bet hält|fällt <Punkte>` (fällt = Dorfkern zerstört) und `!bet mvp <name> <Punkte>` (meiste Nacht-Kills, Gleichstand
  zählt für alle): zwei Töpfe, Gewinner teilen anteilig, ohne Gegenseite Einsatz zurück.
- Die Mod hält keine Punkte: `bet/NightBets` schreibt nur `bet-state.json` (`round_id, status open|locked|idle,
  results[]`): tagsüber offen, ab Nachtbeginn gesperrt, Auswertung in `NightSummary.finishNight` / `GameOverManager`.
  Wellen aus, Neustart mit verlorener Nacht oder Game Over am Tag → `void` (Erstattung).
- Visualizer: `NightBet.js` (Einsätze in `config/minecraft-bet-runtime.json`, `betMin`/`betMax`).

### Stream-Recap (MO8, Paket `recap/`)
- Sammelt Nächte (aus `NightSummary`, Game-Over = verlorene Nacht), Gefallene, Wiederbelebungen und Saisonergebnisse in
  `<welt>/chaosstream/stream-recap.json`; neuer Stream nach 6 h Pause (wie Treue-Belohnung).
- Export `recaps/recap-<Start>.html` (Knopf „Als PNG speichern“) + `.md` (Discord-Text ≤ 2000 Zeichen) bei
  Tagesanbruch, Game-Over, Server-Stop und `/chaos recap` (`/chaos recap new` leert). Kein Netzwerk/Upload.
- Namen sind Zuschauereingaben: nur über `RecapRenderer.escapeHtml`/`escapeMarkdown` ausgeben.

### Treue-Belohnung
`ViewerLoyalty` zählt Streams pro Zuschauer in `viewer-loyalty.json` (neuer Stream nach 6h Pause; überlebt
Permadeath). Ab 3/5/10 Streams 1/2/3 Sterne im Namensschild. `days_survived` (npcs.json) zählt pro NPC bei
Sonnenaufgang, im Namensschild als `☀N`.

### pending-levelups.json Format (Mod -> Visualizer)
```json
{
  "pending_levelups": [
    {
      "viewer_name": "username",
      "worker_uuid": "uuid-string",
      "level": 2,
      "timestamp": 1234567890123,
      "expires_at": 1234567890123,
      "remaining_seconds": 300,
      "options": [
        { "option_id": 1, "stat": "STR", "value": 2, "rarity": "COMMON" },
        { "option_id": 2, "stat": "DEF", "value": 3, "rarity": "RARE" },
        { "option_id": 3, "stat": "CRIT", "value": 1, "rarity": "EPIC" }
      ]
    }
  ]
}
```

