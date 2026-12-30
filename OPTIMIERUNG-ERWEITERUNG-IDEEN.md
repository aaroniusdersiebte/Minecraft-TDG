# Ideen-Liste Chaos Stream Mod (angelegt 07.12.2026)


Aufbau: **1. Offen** (ausführlich) → **2. Abgelehnt** (Kurzform + Muster) → **3. Erledigt** (Kurzform).
IDs (MB1, MS3 …) bleiben stabil, damit Commits darauf verweisen können. Neue Ideen unten in Teil 1 anhängen, nie schon Abgelehntes erneut vorschlagen (siehe Teil 2). **⚠️ in der Zeile** = offene Entscheidung → die Sitzung stellt vor dem Umsetzen Rückfragen (ebenso bei Aufwand L; Sitzungs-Dashboard, ❓-Chip).

Ziel dieser Runde: **Stream-Reife** – nichts darf live abstürzen, Daten verlieren, den Chat zuspammen oder unfair wirken; danach Show-Wert und Feinschliff.

**Top vor dem ersten Stream:** MB1 Level-Up-Spam → MB2 Datenverlust bei Absturz → MS1 Pause-Schalter → MS2 Grenzen für Zuschauer-Commands → MB3 atomare Dateien → MS5 Generalprobe-Checkliste.


---


## 1. Offen


### 1.1 Bugs / Technik-Schulden
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MB12 | /chaos ohne Rechteprüfung | Kein `.requires()` in `CommandHandler`/`StreamSafety`: jeder Mitspieler kann panic, newvillage, clearnpcs. Ebenso Pakete NPCAction/Patrol/Expedition/SlowMo. Prüfung: Level 2 ODER Server-Host, an jeder `chaos`-Registrierung | S |
| MB13 | Commands laufen auf dem Watcher-Thread | `FileWatcher.handleCommand` ändert Chaos/NPCs/XP direkt (change_class, award_xp, levelup_choice) → per `server.execute` auf den Server-Thread; Test-Zugriffe mitprüfen | S |
| MB14 | ⚠️ Klassen-XP wird vervielfacht | `ResourceManager.awardXPToClass` gibt jedem NPC die XP der ganzen Klasse (auch Followern/Expedition). Aufteilen verlangsamt das Leveln → Balancing entscheiden | S |
| MB15 | Ressourcen-Raten 60× zu hoch | `ResourceManager.calculateProductionRates` rechnet 30 statt 0,5/min (`NetworkHandler.java:344`) → Methode löschen, `TheoreticalFlowCalculator` nutzen (dort Rüstung doppelt halbiert, Köche je 5 statt 5 gesamt) | S |
| MB16 | ⚠️ Verarbeiter sind wirkungslos | `ProductionChain` läuft ohne Koch/Schmied/Bastler/Alchemist und verbraucht alles Stein/Eisen/Gold/Holz → Turm-Upgrades kaum ansparbar. Kapazität je Verarbeiter + Mindestreserve | M |
| MB17 | Command-Durchsatz und Start-Blockade | `Thread.sleep(300)` je Datei (~3/s), `processExistingFiles` blockiert den Server-Start, `OVERFLOW` ohne Neu-Scan. Visualizer schreibt tmp+rename, Mod scannt nach | S |


### 1.2 Stream-Sicherheit & Bedienung (Streamer-Komfort)
| # | Thema | Kern | Aufw. |
|---|---|---|---|


### 1.3 Zuschauer-Interaktion
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MZ5 | ⚠️ Team-Abstimmungen | Chat stimmt zwischen 2–3 Nacht-Modifikatoren ab („Nebelnacht“, „Doppelte Creeper“, „Goldregen“), Ergebnis vor Nachtbeginn – nutzt vorhandene Poll-Module im Visualizer | M |
| MZ7 | Gift-/Sub-Events mit eigenem Effekt | `stream_event` (`FileWatcher.java:503`) differenzierter: Sub = Versorgungskiste, Gift-Sub-Bombe = Feuerwerk + Buff fürs Dorf, Raid = Raider kämpfen als Verbündete (Anzahl = Raid-Größe, gedeckelt) | M |
| MZ9 | Benannte Angreifer | Zuschauer können als Raider mit Namensschild mitlaufen (!raid); Kills zählen auf eigenem Leaderboard | M |
| MZ10 | ⚠️ Fraktionen Dorf gegen Chaos | Zuschauer wählen Seite, sammeln Saisonpunkte; Chaos-Seite kauft Störungen, Dorf-Seite Hilfen | L |
| MZ11 | Wetten auf die Nacht | !bet hält/fällt bzw. MVP-Tipp mit Visualizer-Punkten, Auszahlung bei Nacht-Bilanz | M |
| MZ12 | Chat-Kooperation im Bosskampf | Gemeinsame Aufladeleiste: X Zuschauer tippen !hit → Blitzschlag/Schild; Boss-Konter bei zu wenig | M |
| MZ13 | NPC-Kosmetik | !farbe, !hut, !titel, !spruch gegen Punkte; bleibt über Permadeath erhalten | M |
| MZ14 | NPC-Sprechblasen | Kurze Sprüche bei Kampfbeginn, Rettung, Level-Up, Tod; !say mit Filter und Cooldown | S |


### 1.4 Gameplay & Balancing
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MG8 | ⚠️ Rework: Runs statt Endlosnächte | Saison aus 7 Nächten mit Finale, Sieg/Niederlage, Meta-Fortschritt (Freischaltungen, Ruhmeshalle) über Streams | L |
| MG9 | ⚠️ Upgrade-Karten zwischen Nächten | Morgens 3 Karten (z. B. „Türme +Feuer, aber Creeper schneller“), Chat stimmt ab, Effekte stapeln sich | M |
| MG10 | ⚠️ Rework: Wirtschaft verschlanken | 12 Klassen / viele Ressourcen → 4 Rollen (Kämpfer, Sammler, Handwerker, Heiler) mit Spezialisierung ab Level 10 | L |
| MG11 | Fallen und Mauerbau sichtbar | Baumeister setzen Stacheln, Barrikaden, Teerfelder; Chat wählt den Sektor | M |
| MG12 | Tagesaufträge | Pro Tag ein Ziel (z. B. „Mauer Ost auf 100 %“, „kein NPC-Tod“) mit Belohnung | M |
| MG13 | Sichtbare Ausrüstungsstufen | NPCs zeigen Level/Spezialisierung über Waffe und Rüstung | S |


### 1.5 Show, Overlay & Atmosphäre
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MO1 | Overlay-Daten vereinheitlichen | `stream-stats.json`, `chaos-check-result.json`, `pending-levelups.json`, `expedition-events.json` getrennt und teils unvollständig (MB4). → ein `overlay-state.json` (Welle, Countdown, Core-HP, Tier, Top-NPCs, letzte Events) für `stream-overlay.html`/Visualizer | M |
| MO2 | Event-Ticker | Laufband der letzten 5 Ereignisse („xy hat TNT gespawnt“, „NPC z ist gefallen“) im Overlay und optional als Actionbar | S |
| MO3 | Nacht-Zusammenfassung | Bei Tagesanbruch Titel + Overlay-Karte: Kills, MVP-NPC, gerettete NPCs, Chaos-Veränderung – natürlicher Moment für Streamer-Kommentar und Clip | S |
| MO4 | Sound-Mischung prüfen | Viele parallele Sounds (Raid Horn, Wither, Portal-Ambient) können Stimme/Musik überdecken. → globale Lautstärke-Stufe in `chaos-settings.json`, Ambient-Portal-Sound abschaltbar | S |
| MO5 | Partikel-Budget | 15+ Partikelarten dauerhaft (`ParticleEffectManager`) → FPS-Einbruch beim Encoding. Qualitätsstufe (niedrig/mittel/hoch), auf „niedrig“ keine Dauer-Portalpartikel | S |
| MO6 | Clip-Marker | Boss, MVP, Game-Over mit Zeitstempel in `highlights.json` für den VOD-Schnitt | S |
| MO7 | OBS-Szenensteuerung | Bei Boss/Game-Over/Kamera-Moment Szene oder Replay-Buffer über Visualizer/obs-websocket | M |
| MO8 | Stream-Recap | Nach dem Stream Bild/Seite mit Nächten, MVPs, Toten für Discord | M |
| MO9 | Zuschauer-Webkarte | Overlay-Seite mit Dorfkarte: Wo steht mein NPC, woher kommt die Welle | L |


### 1.6 Leistung & Technik
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MP6 | ⚠️ Rework: WebSocket statt Dateibrücke | Lokaler Server mit Token in der Mod: Commands, Ergebnisse, Overlay-State als Push; ersetzt Watcher + Polling | L |
| MP7 | ⚠️ Rework: Server-only Mod | Eigenen Entity-Typ ersetzen (z. B. Polymer/Vanilla-Entities), damit Zuschauer mit Vanilla-Client joinen; HUD dann Bossbar/Display-Entities | L |
| MP8 | Balancing als JSON | Wellen, Klassen, Kosten, Themen aus Konfigdateien + `/chaos reload`, kein Neubau für Zahlen | M |
| MP9 | ⚠️ Architektur: GameContext + Command-Registry | ~40 Singletons und großes switch ablösen, damit Neustart/Tests sauber sind; NPCManager, VillageTerminalScreen, NetworkHandler aufteilen | L |
| MP10 | Balancing-Simulator | Aus `balancing-log.jsonl` Auswertung + Testlauf ohne Spiel für Wellenstärke und Wirtschaft | M |
| MP11 | Ein-Klick-Deploy und CI | Gradle-Task kopiert JAR nach Server+Client; GitHub Action für `./gradlew test` | S |
| MP12 | Minecraft-Version anheben | 1.20.1 → aktuelle Version (Java 21, neue Paket-API); vor größeren Reworks entscheiden | L |
| MP13 | Lokalisierung | Feste `Text.literal`-Texte (Deutsch/Englisch gemischt) in die vorhandenen lang-Dateien | M |


### 1.9 Vorschläge aus Sitzungen und Ideen-Werkstatt
Von Sitzungen (Tool idee_vorschlagen) und der Ideen-Werkstatt im Sitzungs-Dashboard, nach Freigabe übernommen.

| # | Thema | Befund → Vorschlag | Aufw. |
|---|---|---|---|
| VS1 | Tests für MS2-Klemmwerte nachziehen | MP4 sah Tests für Command-Klemmwerte (MS2) vor; MS2 war bei Umsetzung noch nicht fertig. → Test im Stil von src/test/.../LevelUpQueueTest (mit TestBootstrap.init()) für max TNT/Radius/Mobs + Cooldown ergänzen. | S |


---


## 2. Abgelehnt (❌ „will ich nicht")

_(noch leer)_


---


## 3. Erledigt

- **Runde 1 (07.12.2026):** MB10 CLAUDE.md veraltet (07.12.): CLAUDE.md korrigiert: Mod braucht Client (eigener Entity-Typ → Registry-Sync), Aufteilung Client-only vs. serverseitige Features, Tests (`./gradlew test`, JUnit5/Mockito) dokumentiert. MZ4 Kamera-Moment für Zuschauer (07.12.): Neue Klasse util/CameraMoment: Partikel-Burst am NPC + Titel/Untertitel/Sound bei Level-Up (XPManager.awardXP, nur End-Level), NPC-Tod (NPCManager, auch Expedition) und Boss-Kill durch NPC (AFTER_DEATH + BossFightManager.isActiveBoss). Titel-Warteschlange (70 Ticks Abstand, max. 4); compileJava grün, In-Game-Test offen. MS9 Log-Hygiene (07.12.): Routine-Logs in FileWatcher/SpawnHandler (und Rollen-Spawns in SpawnUtils) auf debug; neue Klasse NightLogSummary loggt bei Tagesanbruch (DayNightManager) eine Zeile mit Monster-Kills, Spawns und Commands. MZ8 Treue-Belohnung (07.12.): Neuer ViewerLoyalty (viewer-loyalty.json, neuer Stream nach 6h Pause) gibt ab 3/5/10 Streams 1–3 Sterne im Namensschild (CustomWorkerRenderer); days_survived pro NPC zählt bei Sonnenaufgang (npcs.json, ☀N). Abzeichen statt Rüstungsfarbe; kompiliert, Ingame-Test offen. MZ6 Fairness bei Raids/Massen-Spawns (07.12.): Max. 1 NPC pro Viewer, Gesamt-Cap 40 (max_active_npcs in chaos-settings.json), Warteschlange npc/WorkerSpawnQueue mit Nachrücken bei Tagesanbruch (SpawnHandler.spawnWaitingWorkers). „Platz N“ erscheint ingame und über CommandResultManager (MZ1); Chat-Ausgabe braucht die Visualizer-Seite von MZ1. Nur kompiliert, nicht ingame getestet. MZ3 NPC-Namensschild mit Level & Plattform-Farbe (07.12.): Nametag „[Lv 7] username“ mit Name in Klassenfarbe und Krone ♛ (Gold/Silber/Bronze) für die Top-3 aktiven NPCs nach Level/XP ab Level 2 (`CustomWorkerRenderer`). `CustomWorkerEntity.mobTick` synct jede Sekunde, damit Level-Up und Klassenwechsel sichtbar werden. Kompiliert, nicht in-game getestet. MZ2 !stats / !mynpc (07.12.): Mod schreibt `viewer-npcs.json` (`npc/ViewerNpcExporter`, alle 5 s, nur bei Änderungen, atomar); Visualizer-`MinecraftModule` beantwortet `!stats`/`!mynpc` mit Klasse, Level, fehlenden XP, Kills, Top-Stat und Status (`CommandHandler._handleStats`, `readViewerNpcs`). In-Game-Test offen. MZ1 Rückmeldung für jeden Command (07.12.): Mod: neuer viewer/CommandResultManager schreibt command-results.json (ok/failed/queued + reason + Chat-Text je command_id); FileWatcher reicht command_id durch, XPManager.processLevelUpChoiceDetailed liefert Fehlergrund, Revive/Push/Surprise/Support/Expedition/change_class melden Ergebnis. Visualizer: writeMinecraftCommand setzt command_id, pollt Ergebnisse alle 2 s, antwortet im Chat und erstattet Punkte bei failed (+4 Jest-Tests). MS8 Streamer-Konsole ingame (07.12.): Neuer Tab KONSOLE im VillageTerminalScreen. Er hat Schalter für Wellen, Speed, Autodrop und Pause/Weiter, Chaos-Knöpfe (−50/−10/+10/+50, Reset) und Wellen-Knöpfe (Welle/Boss/Nacht). Dazu 8 Test-Spawns und einen Live-Status (Chaos, Welle, Speed-Stufe, Pause), der jede Sekunde neu geladen wird. Riskante Knöpfe brauchen einen Doppelklick. Server: neue Befehle /chaos pause|resume|remove <n>|test <typ>. Das Pause-Flag in ChaosSettingsManager (persistent) friert WaveManager, ChaosCheckManager, den stream_event-Autodrop und die Speed-Effekte ein. ChaosCommandStatePacket liefert jetzt zusätzlich paused, chaosLevel, wavePhase, waveNumber und speedLevel. MB1 Level-Up-Nachrichten loopen im Chat (07.12.): XPManager: Warteschlange offener Level-Ups pro Worker (Deque), nur das vorderste wird mit `queued_count` exportiert, Timeout nur fürs vorderste. Visualizer: Ansage max. 1×/Viewer/5 Min, Sammelmeldung „N Upgrades offen", Drossel-Reset bei !upgrade (+Jest-Test). MB2 Datenverlust bei Absturz (07.12.): ChaosMod.saveAll() zentral (inkl. PlayerStats + Expeditionen), Autosave alle 60 s + nach Wellen-Ende (Phasenwechsel) + Tageswechsel, auf dem Server-Thread, fehlertolerant. MB3 Nicht-atomare JSON-Writes (07.12.): util/DataFiles: atomicWriter (tmp + ATOMIC_MOVE, alte Version als .bak), reader mit .bak-Fallback bei fehlender/kaputter Datei; alle 18 FileWriter/FileReader-Persistenzen umgestellt. MB9 Daten liegen im Server-Root statt pro Welt (07.12.): DataFiles.world(): Spielstände in `<level-name>/chaosstream/` (level-name aus server.properties, Dedicated Server), einmalige Migration der Root-JSONs (Original → *.migrated). Austauschdateien mit Visualizer + chaos-settings bleiben im Root; ohne server.properties (Singleplayer) weiter Root. MB4 OBS-Stats zeigen falsche Welle (07.12.): StatsManager exportiert current_wave/is_active/phase echt aus WaveManager (getCurrentWaveNumber/isWaveActive/getCurrentPhase). MB5 Mauer-HP im Terminal fest 100 % (07.12.): WallBlueprintManager.getWallStatus(): Mauer-HP aus Soll-/Ist-Blöcken, 5-s-Cache; NetworkHandler sendet echte HP + fehlende Blöcke. MB6 Thread pro Command-Datei (07.12.): FileWatcher: recentlyProcessed als ConcurrentHashMap Dateiname→Zeitstempel mit TTL-Bereinigung beim Prüfen, keine Threads pro Datei mehr. MB7 Spawn-Queue ohne Tick-Budget (07.12.): SpawnHandler: MAX_COMMANDS_PER_TICK = 5, Rest der Queue in Folgeticks. MB8 Tote NPCs nie aufgeräumt (07.12.): RevivalManager: Gräber dauerhaft toter NPCs nach 7 Ingame-Tagen via GravestoneManager.archiveExpiredGraves ins Archiv, Chat-Hinweis an Viewer. MB11 Tower-Level-System fehlt (07.12.): Tower.level ist echtes, persistiertes Feld (Default 1, begrenzt per TowerLevelConfig) – umgesetzt zusammen mit MG5 (Sitzung „Punkte 1.4"). MG1 Balancing-Telemetrie (07.12.): BalancingTelemetry schreibt pro Nacht eine JSON-Zeile in balancing-log.jsonl (Chaos, Tier, Thema, Spawns, Kills, Core-HP-Verlauf je Welle, NPC-Tode, Wellen, Dauer, Boss, Game-Over); Nacht-Zähler in NightLogSummary. MG2 Sanfter Einstieg pro Stream (07.12.): NightDirector.adjustTier deckelt die ersten 2 Nächte nach Serverstart auf max. Tier 3 (WaveManager.calculateMobTier, gilt auch für Verstärkungen/Boss); Chat-Info „Aufwärmnacht X/2“. MG3 Comeback-Mechanik (07.12.): ComebackManager: bei ≥50 % Core-Verlust oder ≥3 NPC-Toden (bzw. ≥40 %) nächste Nacht −1 Tier + Bonus-Ressourcen, Ansage „Das Dorf rafft sich auf!“; triggerComeback() auch nach Game-Over-Neustart. MG4 Game-Over & Neustart als Show (07.12.): GameOverManager: ~15-s-Show (Slow-Mo, Titel, Explosionen, Statistik, Top-5-NPCs, game-over.json für OBS, Chat-Knopf [Neues Dorf]); /chaos newvillage = weicher Neustart (Core voll, Tage/Chaos 0, −50 % Ressourcen, NPCs/Türme bleiben) + Comeback. MG5 Turm-Upgrades (07.12.): Turm-Stufen 1–3 (TowerLevelConfig: Reichweite/Schaden/Cooldown-Boni, Kosten je Kategorie), TowerUpgradeManager mit Server-Validierung, TowerUpgradePacket, neuer Tab „TUERME“ im VillageTerminalScreen. MG6 Abwechslung pro Nacht (07.12.): NightTheme (Untoten-, Spinnen-Nacht, Blutmond mit Zufalls-Affix) mit 35 % Chance, nie in Aufwärmnächten, nicht doppelt; Ankündigung bei Sonnenuntergang; Haken in WaveManager.getMobTypesNoCreeper/spawnWaveMobs. MG7 Boss-Ankündigung mit Countdown (07.12.): NightDirector: bei Tagesbeginn ab Chaos ≥180 Titel „Boss in Sicht!“ + Countdown-Bossbar bis Nachtbeginn; nach Chaos-Check Bestätigung oder Entwarnung. MS1 Pause / BRB-Modus (07.12.): safety/PauseController: Zuschauer-Commands werden in der Pause gepuffert (queued an Visualizer, PASS_THROUGH für levelup_choice/change_class u. a.), gelbe Bossbar „⏸ PAUSE“ mit Warteanzahl, nach /chaos resume Replay über FileWatcher.replayCommand (1 Befehl/2 s, Schutzregeln neu geprüft). Hotkey Pause-Taste → /chaos pause toggle (ChaosKeybinds). Chaos-Decay existiert nicht mehr. MS2 Grenzen für Zuschauer-Commands (07.12.): safety/CommandGuard + chaos-safety.json (StreamSafetyConfig, eigene Datei, /chaos safety reload): Klemmwerte für TNT count/fuse, Teleport-Radius (behebt Crash bei radius < 51), Buff-Dauer/Stärke, add_chaos; globaler Cooldown je Command-Typ (fail „cooldown“ → Erstattung). Hook in FileWatcher via StreamSafety.intercept. 6 JUnit-Tests. MS3 Schutzschild für den Streamer (07.12.): safety/StreamerShield (Variante „Mittel“): sichere Teleport-Zielsuche (kein Lava/Wasser/Ozean/Luft/Netherdach, Weltgrenze), 3 s Unverwundbarkeit nach Teleport bzw. ab erstem Treffer von Zuschauer-TNT (Tag chaos_viewer_tnt, ALLOW_DAMAGE), TNT gesperrt bei Bosskampf oder HP < 30 % (fail „streamer_protected“ + Recheck in SpawnHandler). MS4 Not-Aus „Alles weg“ (07.12.): /chaos panic (2× in 5 s, StreamSafety.executePanic): Pause an, Puffer verworfen (Erstattung), Welle + Boss beendet (WaveManager.resetForNewVillage), Monster und TNT im Umkreis 96 entfernt, Feuer im Umkreis 16 gelöscht, Spieler geheilt/gesättigt/negative Effekte weg + 3 s Schild. MS5 Generalprobe-Checkliste + Selbsttest (07.12.): /chaos selftest (safety/SelfTest): Command-Ordner/error-Dateien, Visualizer (chaos-input.json < 15 s), Village Core, Mauer-Blueprint, NPC-Datei lesbar, Speed-Baseline, Pause/Wellen, chaos-safety.json, Backups/Rollback, Spieler online → grün/gelb/rot. Dazu STREAM-CHECKLISTE.md. MS6 Visualizer-Ausfall erkennen (07.12.): safety/VisualizerWatchdog: chaos-input.json > 30 s alt → Actionbar-Hinweis nur für Streamer (OPs/erster Spieler), Speed-Modus auf Normal (Stufe 4), ChaosMod wendet veraltete Werte nicht mehr an; Chat-Meldung bei Wiederkehr. MS7 Automatische Welt-Backups (07.12.): safety/BackupManager + BackupArchiver: ZIP von Welt + Root-JSONs in backups/ (Session-Start nach 30 s, jede Abenddämmerung, /chaos backup), Saves während des Zippens gesperrt, 10 rollierend. /chaos rollback <n> (2× in 10 s) merkt vor, Fabric-preLaunch (BackupRestorePreLaunch) spielt beim nächsten Start ein, alter Stand → backups/pre-rollback-*. 3 JUnit-Tests. MP1 Tick-Profiler (07.12.): util/TickProfiler (60×1-s-Buckets, Ø/max ms je Bereich) + /chaos perf [reset]; alle Tick-Aufrufe in ChaosMod über TickProfiler.run, Weltticks per START/END_WORLD_TICK, NPC-KI in CustomWorkerEntity.tickMovement. MP2 Datei-IO vom Server-Thread nehmen (07.12.): DataFiles: atomicWriter/writeAsync schreiben im Single-Thread-Executor (Snapshot = JSON-String auf Server-Thread, Writes je Datei zusammengefasst), reader() wartet auf ausstehende Writes, flush() bei SERVER_STOPPING/STOPPED + Shutdown-Hook; ViewerNpcExporter + CommandResultManager umgestellt. MP3 Große Klassen aufteilen (07.12.): Erster Schritt: npcs.json-Persistenz aus NPCManager in npc/NPCPersistence (toJson/fromJson/save/load) ausgelagert (NPCManager 1658→1522 Zeilen); weitere Aufteilungen nur bei Bedarf. MP4 Tests für kritische Logik (07.12.): Tests: DataFilesTest (atomar/.bak-Fallback/async), LevelUpQueueTest (MB1), NPCPersistenceTest, TickProfilerTest; fabric-loader-junit + TestBootstrap, Test-Arbeitsordner build/test-run, loader_version 0.16.10. 73/73 grün. MS2-Klemmwert-Tests offen (MS2 lag noch nicht vor).
