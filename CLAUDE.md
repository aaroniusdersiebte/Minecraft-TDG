# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository Overview

This is **Chaos Stream Mod**, a Minecraft Fabric server mod for Minecraft 1.20.1 that enables streaming-focused gameplay with chaos-based mechanics and viewer interaction features. The mod is designed for streamers to create engaging content through a chaos meter system that dynamically spawns waves of hostile mobs, with integration for external control via Streamerbot.

## Development Commands

- `./gradlew build` (Linux/Mac) or `gradlew.bat build` (Windows) - Build the mod JAR
- `./gradlew clean build` - Clean build (removes intermediate artifacts)
- JAR output location: `build/libs/chaos-stream-mod-1.0.0.jar`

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

- The mod is **server-side only** (no client mod needed)
- Uses modern Minecraft 1.20.1 APIs with Fabric
- Thread safety is critical due to file watcher thread
- Wave system heavily relies on precise tick counting
- Spawn markers are visual-only (obsidian/glowstone blocks)
- Loot generation for lootboxes is randomized and configurable
- **Sound System** (NEW): Uses `ServerWorld.playSound()` API with long seed parameter (0L for default)
- **Visual Effects** (NEW): Extensive particle systems (15+ particle types) and cosmetic lightning strikes
- **Command Queue**: All viewer commands are queued and executed safely on server thread
- **Enhanced Spawn Effects**: Every spawn type has unique particles, sounds, and visual feedback
- **Live Statistics** (NEW): Real-time JSON-Export für OBS, In-Game Scoreboard (Sidebar), Leaderboards
- **Performance:** Stats-Export mit 1-Sekunden-Cache, Scoreboard mit optimierten Updates



## Build & Test Commands
- **Build**: `./gradlew build` (Linux/Mac) oder `gradlew.bat build` (Windows)
- **Clean Build**: `./gradlew clean build` - löscht Zwischenprodukte und baut neu
- **JAR Output**: `build/libs/chaos-stream-mod-1.0.0.jar`
- **Test**: Keine Unit-Tests vorhanden - manuelles In-Game-Testing erforderlich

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
- Ressourcen gesammelt: 2 XP/Einheit (automatisch alle 2 Min)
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
- **Test-Script:** `test-levelup.bat` (simuliert Streamerbot-Commands)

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
**NIEMALS `goalSelector.clear()` während ein Goal aktiv ist!**
- Bringt GoalSelector in inkonsistenten Zustand → NPC "friert ein"
- `stop()` wird NICHT automatisch aufgerufen bei `clear()`
- **Lösung**: Goals dynamisch anpassen statt neu erstellen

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
| `src/modules/MinecraftModule/CommandHandler.js` | Verarbeitet !spawn, !class, !upgrade, !points, !revive, !surprise, !support, !push |
| `src/modules/MinecraftModule/ChaosDataCollector.js` | Sammelt Rohmetriken (viewers, chat_speed, subs, donations) + schreibt Live-`chaos_*` aus `global.chaosCounterModule.getState()` |
| `config/modules/MinecraftModule.json` | Modul-Konfiguration (Pfade, Kosten, Klassen) |

### Chat-Commands (via Visualizer)
| Command | Kosten | Beschreibung |
|---------|--------|--------------|
| `!spawn [klasse]` | 0 | Spawnt NPC (optional mit Klasse) |
| `!class [klasse]` | 0 | Wechselt Klasse des eigenen NPCs |
| `!upgrade 1/2/3` | 0 | Waehlt Level-Up-Option |
| `!points` | 0 | Zeigt Punktestand |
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

