# Project Map: Chaos Stream Mod

## Projekt-Zusammenfassung
Die **Chaos Stream Mod** ist eine serverseitige Minecraft Fabric Mod (1.20.1), die für interaktive Livestreams entwickelt wurde. Sie implementiert ein "Chaos Meter"-System, das dynamisch Wellen von Monstern spawnt, basierend auf Zuschauer-Interaktionen. Zentrale Features sind die Integration von Streamerbot via Dateisystem-Watcher (`chaos-commands/`), Worker-NPCs mit eigenem Level-/Stat-System, ein Tower-Defense-ähnlicher Basisbau und visuell aufwendige Events (Custom Particles, Sounds).

## Verzeichnisstruktur & Wichtige Dateien

### Root
| Datei | Beschreibung |
|-------|--------------|
| `build.gradle` | Build-Konfiguration für das Fabric-Projekt. |
| `gradle.properties` | Projektspezifische Properties (Versionen, Mod-ID). |
| `settings.gradle` | Gradle Settings. |
| `CLAUDE.md` | Entwickler-Guide mit Coding-Guidelines und Feature-Dokumentation. |
| `GEMINI.md` | Kontext-Speicher für die KI-Entwicklung. |
| `README.md` | Allgemeine Projektbeschreibung. |

### Source Code (`src/main/java/com/chaosstream/`)

#### Core / Main
| Datei | Beschreibung |
|-------|--------------|
| **`ChaosMod.java`** | **Haupteinstiegspunkt (Main Class). Initialisiert Manager und Events.** |
| **`ChaosManager.java`** | Verwaltet das Chaos-Level, Persistenz (`chaos-data.json`) und Spawn-Multiplikatoren. |
| **`FileWatcher.java`** | Überwacht `chaos-commands/` auf JSON-Befehle von externen Tools (Streamerbot). |
| `SpawnHandler.java` | Verarbeitet Spawn-Queues (Monster, Lootboxen, Effekte) auf dem Server-Thread. |
| `WaveManager.java` | Steuert die nachtbasierten Monster-Wellen und deren Eskalation. |
| `ScoreboardManager.java` | Verwaltet das In-Game Scoreboard für Stats. |
| `SoundEffects.java` | Hilfsklasse für das Abspielen von Custom-Sounds. |
| `SpawnUtils.java` | Hilfsmethoden für das Finden sicherer Spawn-Positionen. |
| `DayNightManager.java` | Verwaltet Zeit-Events (Tag/Nacht-Zyklus) für Wellen-Logik. |
| `ChaosCheckManager.java` | Verwaltet den naechtlichen "Chaos Check". |
| `ChaosCheckAnimator.java` | Visualisierung fuer den Chaos Check. |
| **`StreamStatsReader.java`** | **NEU:** Liest Stream-Stats aus JSON. Unterstuetzt `chaos-input.json` (Visualizer) und Legacy-Format. |

#### NPC System (`npc/`)
| Datei | Beschreibung |
|-------|--------------|
| **`NPCManager.java`** | Singleton zur Verwaltung aller aktiven Worker-NPCs und deren Persistenz (`npcs.json`). |
| **`WorkerNPC.java`** | Die zentrale Entity-Klasse für Worker (KI, Stats, Inventar). Enthält `lastDamageTick` und `hasFoodBuff` für Combat-Delay-System. |
| `NPCClass.java` | Enum der 12 NPC-Klassen: 6 Sammler, 4 Verarbeiter, 2 Supporter. |
| `FollowerManager.java` | Logik für das Folgen von Spielern. Follower bekommen goldenen Glowing-Effekt via GlowingTeamManager. |
| `entity/CustomWorkerEntity.java` | Basis-Entity-Implementierung für den Worker. Überschreibt `damage()` für lastDamageTick-Tracking. **Konfiguriert MobNavigation für Türen-Pathfinding.** |
| `entity/ModEntities.java` | Registrierung der Mod-Entities bei Fabric. |

**NPC-Klassen (12):**
- Sammler: STONE_MINER, IRON_MINER, GOLD_MINER, FARMER, MUSHROOM_COLLECTOR, WOOD_COLLECTOR
- Verarbeiter: COOK, BLACKSMITH (Rüstung+Ammo), ALCHEMIST (Damage-Tränke), BLASTER/Bastler (Zement+Repair)
- Supporter: HEALER, BUILDER (braucht REPAIR_KIT)

#### NPC Stats (`npc/stats/`)
| Datei | Beschreibung |
|-------|--------------|
| `XPManager.java` | Verwaltet XP-Gewinn und Level-Ups der Worker. |
| `StatContainer.java` | Speichert die Stats (STR, DEF, HP, etc.) eines Workers. |
| `StatApplicationManager.java` | Wendet Stat-Änderungen auf die Entity-Attribute an. |
| `NPCStat.java` | Enum der verfügbaren Stats. |
| `LevelUpOption.java` | Repräsentiert eine Auswahlmöglichkeit beim Level-Up. |
| `PendingLevelUp.java` | Speichert ausstehende Level-Ups (Warten auf User-Entscheidung). |

#### NPC Goals / AI (`npc/goals/`)
| Datei | Beschreibung |
|-------|--------------|
| `GoalBase.java` | Basisklasse für Custom AI Goals. |
| `WorkGoals.java` | KI für Ressourcen-Abbau und Arbeit. |
| `CombatGoals.java` | KI für Kampfverhalten der Worker (mit Target-Verteilung & Core-Priorisierung). |
| `FollowerGoals.java` | KI für das Folgen des zugewiesenen Spielers. |
| `SupportGoals.java` | KI für unterstützende Tätigkeiten (Heilen, Reparieren) + **PassiveRegenGoal mit Combat-Delay-System** (6s/2s mit Essen). |
| `FleeToSafetyGoal.java` | Flucht zum Core bei <30% HP, warten bis 70%. |
| `PatrolNearCoreGoal.java` | Nacht-Patrol in Core-Nähe wenn kein Kampf. |
| `AutoOpenIronDoorGoal.java` | Automatisches Öffnen/Schließen von Eisentüren. |
| **`ReloadTowerGoal.java`** | **NEU:** Schmied-AI zum Nachladen von Türmen (1 Eisen = 2 Munition). |

#### Mixins (`mixin/`)
| Datei | Beschreibung |
|-------|--------------|
| **`DoorPathfindingMixin.java`** | **NEU:** Pathfinding für Türen - NPCs können durch, Monster werden blockiert (magische Barriere). |

#### Economy (`economy/`)
| Datei | Beschreibung |
|-------|--------------|
| `ResourceManager.java` | Verwaltet Ressourcen, Drop-Raten und XP-Vergabe für Abbau. |
| `ProductionChain.java` | Logik für Produktionsketten (Koch, Schmied, Blaster, Alchemist). |
| `WorkplaceManager.java` | Zuweisung von Workern zu Arbeitsplätzen. |
| `ResourceType.java` | Definition der 12 Ressourcen-Typen (6 Rohstoffe, 6 Verarbeitet). |
| `ResourceFlowTracker.java` | Singleton für historisches Tracking von Produktion/Verbrauch (2-Min-Intervall). |
| **`TheoreticalFlowCalculator.java`** | **NEU:** Berechnet theoretische Flow-Raten basierend auf aktiven NPCs (ohne Follower). Echtzeit statt 2-Min-Verzögerung. 10s-Cooldown nach Klassenwechsel. |

**Ressourcen (12 Typen):**
- Rohstoffe: STONE(10), IRON(5), GOLD(3), RAW_FOOD(15), MUSHROOM(5), WOOD(10)
- Verarbeitet: CEMENT, AMMO, REPAIR_KIT, COOKED_FOOD, ARMOR, DAMAGE_POTION

**Produktionsketten:**
- Koch: 2 RAW_FOOD → 1 COOKED_FOOD
- Schmied: 5 IRON → 1 ARMOR, 5 WOOD → 5 AMMO
- Blaster: 5 STONE → 2 CEMENT, 2 GOLD → 1 REPAIR_KIT
- Alchemist: 2 MUSHROOM + 1 GOLD → 1 DAMAGE_POTION

#### Combat (`combat/`)
| Datei | Beschreibung |
|-------|--------------|
| **`FoodBuffSystem.java`** | **Essen-Buff bei Nachtanbruch:** Verkürzt Combat-Delay von 6s auf 2s für schnellere Regen zwischen Kämpfen. 1 Essen/NPC, grüne Partikel beim Erhalten. |
| **`ArmorBuffSystem.java`** | Rüstungs-Buff bei Nacht (+20 HP + grauer Glowing-Effekt). Nutzt GlowingTeamManager. |
| **`AlchemistBuffSystem.java`** | Schadens-Trank-Buff bei Nacht (+25% Schaden für alle NPCs). |

#### Utilities (`util/`)
| Datei | Beschreibung |
|-------|--------------|
| `GlowingTeamManager.java` | **NEU:** Team-basierte Glowing-Effekte. Grau für Armor-Buff, Gold für Follower. Dezente visuelle Anzeige. |
| **`TargetingUtils.java`** | **NEU:** Hilfsklasse für vertikale Targeting-Checks (±5 Blöcke) um Cave-Targeting zu verhindern. |

#### Revival System (`revival/`)
| Datei | Beschreibung |
|-------|--------------|
| **`RevivalManager.java`** | Singleton für Revival-Logik. Tick-basierte Wiederbelebung (FIFO-Queue). **WICHTIG: Benötigt aktive Heiler-NPCs!** Bei 0 Heilern: Pausiert. Intervall skaliert mit Heiler-Anzahl (1→5Min, 2→3Min, 3+→2Min). GUI-Getter für Timer/Queue/Healer-Count. **NEU: `instantRevive()` für Viewer-Command.** |
| `RevivalQueue.java` | FIFO-Queue für verstorbene NPCs mit `getNextRevivals(count)` für GUI. |

#### Viewer System (`viewer/`) - **NEU: Kanalpunkte-Integration**
| Datei | Beschreibung |
|-------|--------------|
| **`ViewerEventManager.java`** | Singleton für Event-Logging und Broadcasting an Clients. Koordiniert alle Viewer-Events. |
| **`SurpriseEventManager.java`** | Glücksrad-Logik mit 4 Events (Ressourcen 40%, Mobs 25%, TNT 15%, Lootbox 20%). Verzögerte Ausführung nach Animation. |
| **`TemporaryEntityManager.java`** | Spawnt temporäre Iron Golems mit Timer (1 MC-Tag = 20 Min). Automatisches Despawning mit Effekten. |
| **`BoostManager.java`** | Stat-Boost für NPCs (+50% Damage, +25% Speed, +50% Output). Timer-basiert mit Glowing-Effekt. |

**Viewer-Commands (via FileWatcher):**
- `viewer_revive`: Sofort-Wiederbelebung eines NPCs aus der Queue
- `viewer_surprise`: Glücksrad mit 4 möglichen Ergebnissen + Animation
- `viewer_support`: Temporärer Iron Golem (20 Min)
- `viewer_push`: Stat-Boost für einen NPC (20 Min)

#### Tower Defense (`com/chaosstream/`)
| Datei | Beschreibung |
|-------|--------------|
| `TowerManager.java` | Verwaltung der Verteidigungstürme + Query-Methoden für Nachladen. |
| `Tower.java` | Repräsentiert einen einzelnen Turm inkl. Munitions-System (20 max, Persistenz). |
| `TowerType.java` | Definitionen verschiedener Turm-Typen (Archer: 1 Mun/Schuss, Cannon: 5 Mun/Schuss). |
| `TowerAttackLogic.java` | Zielerfassung und Angriffslogik der Türme + Munitions-Verbrauch. |
| `TowerPlacementHandler.java` | Logik für das Platzieren von Türmen. |
| `VillageManager.java` | Verwaltung des Dorf-Kerns und der Basis. |

**Munitions-System:** Türme haben 20 Munition max. Archer verbraucht 1/Schuss, Cannon 5/Schuss. Unter 40% triggert Schmied-Reload. Schmied craftet aus Holz: 5 WOOD → 5 AMMO.

#### Network (`network/`)
| Datei | Beschreibung |
|-------|--------------|
| `NetworkHandler.java` | Registrierung und Handling von Netzwerk-Paketen (S2C, C2S). |
| `ChaosDataPacket.java` | Paket zur Synchronisation von Chaos-Daten. |
| `EconomyDataPacket.java` | Paket für Wirtschaftsdaten. |
| `VillageDataPacket.java` | Paket für Dorf-Status. |
| **`ResourceFlowDataPacket.java`** | Server→Client Paket mit Flow-Daten für alle 9 Ressourcen **+ Revival-Queue-Daten** (aktuell wiederbelebender NPC, Timer, Warteschlange). |
| **`RequestResourceFlowPacket.java`** | Client→Server Request für Flow-Daten. |
| **`ViewerEventPacket.java`** | **NEU:** S2C Paket für Viewer-Event-Benachrichtigungen (Event-Log UI). |
| **`SurpriseAnimationPacket.java`** | **NEU:** S2C Paket zum Triggern der Glücksrad-Animation auf Clients. |

#### Client (`client/`)
| Datei | Beschreibung |
|-------|--------------|
| `ChaosClient.java` | Client-seitiger Einstiegspunkt (Rendering, Input). |
| `ChaosKeybinds.java` | Tastaturbelegung (M=Command Center, G=Follower-Modus, H=Resource-Flow). |
| **`NPCDetailScreen.java`** | **NEU:** Terminal-UI für Worker-Details (Rechtsklick). Zeigt Stats, Inventar, XP und erlaubt Klassenwechsel/Follow-Commands. |
| `render/CustomWorkerRenderer.java` | Renderer für das Worker-Modell. |
| `hud/ChaosListOverlay.java` | Overlay für Chaos-Informationen. |
| `hud/FollowerModeIndicator.java` | Anzeige des aktuellen Befehlsmodus. |
| **`hud/ResourceFlowOverlay.java`** | Terminal-Style HUD für Ressourcen-Flow (H-Taste). Zeigt alle 9 Ressourcen mit Produktion/Verbrauch/Netto-Bilanz **+ Revival-Queue-Anzeige** (aktive Heiler-Anzahl, Speed-Label, Fortschrittsbalken, Warteschlange). Bei 0 Heilern: "PAUSIERT" Warnung. |
| **`hud/ViewerEventOverlay.java`** | **NEU:** Event-Log für Viewer-Aktionen. Zeigt letzte 5 Events mit Slide-in Animation (10s sichtbar). |
| **`hud/SurpriseWheelOverlay.java`** | **NEU:** Glücksrad-Animation für Surprise-Events (3s Spin + 2s Ergebnis). |
| `widget/NPCListWidget.java` | GUI-Element zur Anzeige der NPC-Liste. |

### Test Sources (`src/test/java/`)
| Datei | Beschreibung |
|-------|--------------|
| **`TargetingUtilsTest.java`** | **NEU:** Unit-Tests für `TargetingUtils` (vertikale Distanz-Checks, Treppen-Szenarien). |
| `BasicLogicTest.java` | Einfacher Sanity-Check Test. |
| `ChaosManagerScalingTest.java` | Tests für Chaos-Skalierung. |
| `WaveScalingCalculatorTest.java` | Tests für Wellen-Berechnung. |

### Resources (`src/main/resources/`)
| Datei | Beschreibung |
|-------|--------------|
| `fabric.mod.json` | Mod-Metadaten (Dependencies, Entrypoints). |
| `chaosstream.mixins.json` | Mixin-Konfiguration. |
| `assets/chaosstream/lang/` | Sprachdateien (de_de.json, en_us.json). |
| `log4j2.xml` | Logging-Konfiguration. |

### Externe Skripte (Root)
| Datei | Beschreibung |
|-------|--------------|
| `test-levelup.bat` | Test-Skript zur Simulation von Level-Ups via Dateisystem. |
| `test-worker-npcs.bat` | Test-Skript für Worker-Spawns. |
| `test-chaos-commands-simple.bat` | Einfaches Test-Skript für Chaos-Befehle. |
| **`test-viewer-commands.bat`** | **NEU:** Interaktives Test-Skript fuer alle 4 Viewer-Commands (Revive, Surprise, Support, Push). |

### Visualizer-Integration (NEU)

**Architektur:**
```
Twitch/YT Chat -> Streamerbot -> Visualizer (Commands + Punkte) -> chaos-commands/*.json -> Minecraft Mod
                      |
              chaos-input.json (Intervall)
                      |
              Minecraft Mod (liest bei Nacht)
```

**Dateien im Visualizer (`/home/aaorn/visual/`):**
| Datei | Beschreibung |
|-------|--------------|
| `src/modules/MinecraftModule/index.js` | Hauptmodul fuer Minecraft-Integration. Chat-Commands, Level-Up-Polling, Chaos-Export. |
| `src/modules/MinecraftModule/CommandHandler.js` | Verarbeitet Chat-Commands (!spawn, !class, !upgrade, !points, !revive, !surprise, !support, !push). |
| `src/modules/MinecraftModule/ChaosDataCollector.js` | Sammelt Chaos-Daten (viewers, chat_speed, subs, donations) und exportiert nach `chaos-input.json`. |
| `config/modules/minecraft.json` | Modul-Konfiguration (Pfade, Kosten, gueltige Klassen). |
| `streamerbot-actions/MinecraftDataExporter.cs` | Streamerbot C# Action - sendet viewers/likes via WebSocket. |

**Chat-Commands (via Visualizer):**
| Command | Kosten | Beschreibung |
|---------|--------|--------------|
| `!spawn [klasse]` | 0 | Spawnt NPC (optional mit Klasse) |
| `!class [klasse]` | 0 | Wechselt Klasse des eigenen NPCs |
| `!upgrade [1-3]` | 0 | Waehlt Level-Up-Option |
| `!points` | 0 | Zeigt Punktestand |
| `!revive [npc]` | 10 | Wiederbelebt NPC |
| `!surprise` | 10 | Gluecksrad |
| `!support` | 10 | Temporaerer Iron Golem |
| `!push [npc]` | 10 | Stat-Boost fuer NPC |

**Chaos-Input-Format (`chaos-input.json`):**
```json
{
  "duration_hours": 1.5,
  "viewers": 42,
  "chat_speed": 3.5,
  "likes": 15,
  "subs": 2,
  "donations_euros": 5.00,
  "timestamp": "2026-01-17T15:30:00"
}
```
