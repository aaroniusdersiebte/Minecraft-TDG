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


### 1.2 Stream-Sicherheit & Bedienung (Streamer-Komfort)
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MS1 | Pause / BRB-Modus | Ein Befehl `/chaos pause` (+ Hotkey im Client, `ChaosKeybinds`) friert alles ein: Wellen, Chaos-Decay, Speed-Modus-Effekte, Zuschauer-Commands werden gepuffert statt ausgeführt, Bossbar „⏸ Pause“. `/chaos resume` spielt Puffer gedrosselt ab. Heute nur Einzelschalter (`waves`, `speed`, `autodrop`) | S–M |
| MS2 | Grenzen für Zuschauer-Commands | `spawn_tnt` übernimmt `count`/`fuse` ungeprüft (`FileWatcher.java:431-432`), `random_teleport` beliebigen `radius` (:439) → ein falscher Wert = 500 TNT oder Teleport in ungeladenes Gebiet. → zentrale Klemmwerte in `chaos-settings.json` (max TNT, max Radius, max Mobs pro Command) + globaler Cooldown je Command-Typ in der Mod (nicht nur im Visualizer) | S |
| MS3 | ⚠️ Schutzschild für den Streamer | Kurze Unverwundbarkeit nach Teleport/TNT (3–5 s), kein Teleport in Lava/Luft/Ozean (sichere Zielsuche), TNT nicht während Boss-Phase oder wenn HP < 30 %. Entscheidung: wie hart darf Troll sein? | S |
| MS4 | Not-Aus „Alles weg“ | `/chaos panic`: alle feindlichen Mod-Mobs entfernen, TNT löschen, Feuer aus, Welle beenden, Spieler heilen – für Momente, in denen der Stream kippt (Lag, Bug, Death-Loop). Mit Bestätigung (2× innerhalb 5 s) | S |
| MS5 | Generalprobe-Checkliste + Selbsttest | `/chaos selftest`: prüft Ordner/Dateien, Visualizer-Verbindung (Alter von `chaos-input.json` < 15 s), Village Core gesetzt, Mauer-Blueprint vorhanden, NPC-Datei lesbar, Speed-Baseline gesetzt → grün/rot im Chat. Dazu `STREAM-CHECKLISTE.md` (Backup, Welt-Kopie, Testbefehle über `test-all.bat`) | S |
| MS6 | Visualizer-Ausfall erkennen | Wenn `chaos-input.json` > 30 s alt: Hinweis nur für Streamer (Actionbar), Speed-Modus auf „Normal“ zurück statt auf letztem Wert hängen; nach Wiederkehr Meldung | S |
| MS7 | Automatische Welt-Backups | Vor jeder Nacht/Session ZIP von Welt + Mod-JSONs (rollierend, letzte 10), `/chaos rollback <n>` als letzte Rettung nach Datenverlust | M |


### 1.3 Zuschauer-Interaktion
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MZ5 | ⚠️ Team-Abstimmungen | Chat stimmt zwischen 2–3 Nacht-Modifikatoren ab („Nebelnacht“, „Doppelte Creeper“, „Goldregen“), Ergebnis vor Nachtbeginn – nutzt vorhandene Poll-Module im Visualizer | M |
| MZ7 | Gift-/Sub-Events mit eigenem Effekt | `stream_event` (`FileWatcher.java:503`) differenzierter: Sub = Versorgungskiste, Gift-Sub-Bombe = Feuerwerk + Buff fürs Dorf, Raid = Raider kämpfen als Verbündete (Anzahl = Raid-Größe, gedeckelt) | M |


### 1.4 Gameplay & Balancing
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MG1 | Balancing-Telemetrie | Pro Nacht CSV/JSON: Chaos, Tier, Mob-Anzahl, Core-HP-Verlauf, NPC-Tode, Dauer bis Wellenende. Grundlage für sachliches Nachjustieren statt Bauchgefühl (Brain/INFO.md: „zu schwer, immer 5/5 Wellen“) | S |
| MG2 | Sanfter Einstieg pro Stream | Erste 1–2 Nächte einer Session gedeckelt (max. Tier 3), damit der Stream nicht in Minute 10 mit Game-Over startet; danach Zeit-/Tagesfaktor wie gehabt | S |
| MG3 | Comeback-Mechanik | Nach Core-Verlust oder vielen NPC-Toden: nächste Nacht −1 Tier + Bonus-Ressourcen („Das Dorf rafft sich auf“) → verhindert Todesspirale, die den Stream abwürgt | S |
| MG4 | ⚠️ Game-Over & Neustart als Show | Was passiert bei Core-Zerstörung? Klarer Ablauf: Slow-Mo (`SlowMotionEffect` existiert), Statistik-Bildschirm, Rangliste der besten NPCs, „Neues Dorf“-Knopf – das Ende als Highlight statt Frust | M |
| MG5 | Turm-Upgrades | Türme Stufe 1–3 mit Ressourcen aus der Economy (Reichweite/Schaden/Feuerrate), gekoppelt an MB11 | M |
| MG6 | Abwechslung pro Nacht | Zufällige Nacht-Themen (Untoten-Nacht, Spinnen-Nacht, Blutmond mit Affixen aus `MobAffixManager`), vorher angekündigt → jede Nacht erzählt etwas anderes | M |
| MG7 | Boss-Ankündigung mit Countdown | Bossnacht ein Ingame-Tag vorher ansagen (Titel + Bossbar „Boss in 1 Tag“), damit Streamer und Chat sich vorbereiten (Punkte für `!support` sparen) | S |


### 1.5 Show, Overlay & Atmosphäre
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MO1 | Overlay-Daten vereinheitlichen | `stream-stats.json`, `chaos-check-result.json`, `pending-levelups.json`, `expedition-events.json` getrennt und teils unvollständig (MB4). → ein `overlay-state.json` (Welle, Countdown, Core-HP, Tier, Top-NPCs, letzte Events) für `stream-overlay.html`/Visualizer | M |
| MO2 | Event-Ticker | Laufband der letzten 5 Ereignisse („xy hat TNT gespawnt“, „NPC z ist gefallen“) im Overlay und optional als Actionbar | S |
| MO3 | Nacht-Zusammenfassung | Bei Tagesanbruch Titel + Overlay-Karte: Kills, MVP-NPC, gerettete NPCs, Chaos-Veränderung – natürlicher Moment für Streamer-Kommentar und Clip | S |
| MO4 | Sound-Mischung prüfen | Viele parallele Sounds (Raid Horn, Wither, Portal-Ambient) können Stimme/Musik überdecken. → globale Lautstärke-Stufe in `chaos-settings.json`, Ambient-Portal-Sound abschaltbar | S |
| MO5 | Partikel-Budget | 15+ Partikelarten dauerhaft (`ParticleEffectManager`) → FPS-Einbruch beim Encoding. Qualitätsstufe (niedrig/mittel/hoch), auf „niedrig“ keine Dauer-Portalpartikel | S |


### 1.6 Leistung & Technik
| # | Thema | Kern | Aufw. |
|---|---|---|---|
| MP1 | Tick-Profiler | `/chaos perf`: ms pro Manager-Tick (Waves, NPC-Goals, Türme, Economy) der letzten 60 s → Lag-Quelle live finden statt raten | S |
| MP2 | Datei-IO vom Server-Thread nehmen | Exporte (`exportPendingLevelUps`, Stats-Export, `saveNPCs`) laufen synchron im Tick. → Snapshot auf Server-Thread, Schreiben in einem Single-Thread-Executor | M |
| MP3 | Große Klassen aufteilen | `NPCManager` 1637, `NPCGoals` 1206, `WaveManager` 1184, `NetworkHandler` 1141 Zeilen → schwer wartbar, Fehlerquelle bei Änderungen kurz vor Stream. Nur bei Bedarf, schrittweise (z. B. Persistenz aus `NPCManager` lösen) | L |
| MP4 | Tests für kritische Logik | Tests existieren (`src/test`). Ergänzen: Level-Up-Warteschlange (MB1), Command-Klemmwerte (MS2), atomares Speichern (MB3) | S |


---


## 2. Abgelehnt (❌ „will ich nicht")

_(noch leer)_


---


## 3. Erledigt

- **Runde 1 (07.12.2026):** MB10 CLAUDE.md veraltet (07.12.): CLAUDE.md korrigiert: Mod braucht Client (eigener Entity-Typ → Registry-Sync), Aufteilung Client-only vs. serverseitige Features, Tests (`./gradlew test`, JUnit5/Mockito) dokumentiert. MZ4 Kamera-Moment für Zuschauer (07.12.): Neue Klasse util/CameraMoment: Partikel-Burst am NPC + Titel/Untertitel/Sound bei Level-Up (XPManager.awardXP, nur End-Level), NPC-Tod (NPCManager, auch Expedition) und Boss-Kill durch NPC (AFTER_DEATH + BossFightManager.isActiveBoss). Titel-Warteschlange (70 Ticks Abstand, max. 4); compileJava grün, In-Game-Test offen. MS9 Log-Hygiene (07.12.): Routine-Logs in FileWatcher/SpawnHandler (und Rollen-Spawns in SpawnUtils) auf debug; neue Klasse NightLogSummary loggt bei Tagesanbruch (DayNightManager) eine Zeile mit Monster-Kills, Spawns und Commands. MZ8 Treue-Belohnung (07.12.): Neuer ViewerLoyalty (viewer-loyalty.json, neuer Stream nach 6h Pause) gibt ab 3/5/10 Streams 1–3 Sterne im Namensschild (CustomWorkerRenderer); days_survived pro NPC zählt bei Sonnenaufgang (npcs.json, ☀N). Abzeichen statt Rüstungsfarbe; kompiliert, Ingame-Test offen. MZ6 Fairness bei Raids/Massen-Spawns (07.12.): Max. 1 NPC pro Viewer, Gesamt-Cap 40 (max_active_npcs in chaos-settings.json), Warteschlange npc/WorkerSpawnQueue mit Nachrücken bei Tagesanbruch (SpawnHandler.spawnWaitingWorkers). „Platz N“ erscheint ingame und über CommandResultManager (MZ1); Chat-Ausgabe braucht die Visualizer-Seite von MZ1. Nur kompiliert, nicht ingame getestet. MZ3 NPC-Namensschild mit Level & Plattform-Farbe (07.12.): Nametag „[Lv 7] username“ mit Name in Klassenfarbe und Krone ♛ (Gold/Silber/Bronze) für die Top-3 aktiven NPCs nach Level/XP ab Level 2 (`CustomWorkerRenderer`). `CustomWorkerEntity.mobTick` synct jede Sekunde, damit Level-Up und Klassenwechsel sichtbar werden. Kompiliert, nicht in-game getestet. MZ2 !stats / !mynpc (07.12.): Mod schreibt `viewer-npcs.json` (`npc/ViewerNpcExporter`, alle 5 s, nur bei Änderungen, atomar); Visualizer-`MinecraftModule` beantwortet `!stats`/`!mynpc` mit Klasse, Level, fehlenden XP, Kills, Top-Stat und Status (`CommandHandler._handleStats`, `readViewerNpcs`). In-Game-Test offen. MZ1 Rückmeldung für jeden Command (07.12.): Mod: neuer viewer/CommandResultManager schreibt command-results.json (ok/failed/queued + reason + Chat-Text je command_id); FileWatcher reicht command_id durch, XPManager.processLevelUpChoiceDetailed liefert Fehlergrund, Revive/Push/Surprise/Support/Expedition/change_class melden Ergebnis. Visualizer: writeMinecraftCommand setzt command_id, pollt Ergebnisse alle 2 s, antwortet im Chat und erstattet Punkte bei failed (+4 Jest-Tests). MS8 Streamer-Konsole ingame (07.12.): Neuer Tab KONSOLE im VillageTerminalScreen. Er hat Schalter für Wellen, Speed, Autodrop und Pause/Weiter, Chaos-Knöpfe (−50/−10/+10/+50, Reset) und Wellen-Knöpfe (Welle/Boss/Nacht). Dazu 8 Test-Spawns und einen Live-Status (Chaos, Welle, Speed-Stufe, Pause), der jede Sekunde neu geladen wird. Riskante Knöpfe brauchen einen Doppelklick. Server: neue Befehle /chaos pause|resume|remove <n>|test <typ>. Das Pause-Flag in ChaosSettingsManager (persistent) friert WaveManager, ChaosCheckManager, den stream_event-Autodrop und die Speed-Effekte ein. ChaosCommandStatePacket liefert jetzt zusätzlich paused, chaosLevel, wavePhase, waveNumber und speedLevel. MB1 Level-Up-Nachrichten loopen im Chat (07.12.): XPManager: Warteschlange offener Level-Ups pro Worker (Deque), nur das vorderste wird mit `queued_count` exportiert, Timeout nur fürs vorderste. Visualizer: Ansage max. 1×/Viewer/5 Min, Sammelmeldung „N Upgrades offen", Drossel-Reset bei !upgrade (+Jest-Test). MB2 Datenverlust bei Absturz (07.12.): ChaosMod.saveAll() zentral (inkl. PlayerStats + Expeditionen), Autosave alle 60 s + nach Wellen-Ende (Phasenwechsel) + Tageswechsel, auf dem Server-Thread, fehlertolerant. MB3 Nicht-atomare JSON-Writes (07.12.): util/DataFiles: atomicWriter (tmp + ATOMIC_MOVE, alte Version als .bak), reader mit .bak-Fallback bei fehlender/kaputter Datei; alle 18 FileWriter/FileReader-Persistenzen umgestellt. MB9 Daten liegen im Server-Root statt pro Welt (07.12.): DataFiles.world(): Spielstände in `<level-name>/chaosstream/` (level-name aus server.properties, Dedicated Server), einmalige Migration der Root-JSONs (Original → *.migrated). Austauschdateien mit Visualizer + chaos-settings bleiben im Root; ohne server.properties (Singleplayer) weiter Root. MB4 OBS-Stats zeigen falsche Welle (07.12.): StatsManager exportiert current_wave/is_active/phase echt aus WaveManager (getCurrentWaveNumber/isWaveActive/getCurrentPhase). MB5 Mauer-HP im Terminal fest 100 % (07.12.): WallBlueprintManager.getWallStatus(): Mauer-HP aus Soll-/Ist-Blöcken, 5-s-Cache; NetworkHandler sendet echte HP + fehlende Blöcke. MB6 Thread pro Command-Datei (07.12.): FileWatcher: recentlyProcessed als ConcurrentHashMap Dateiname→Zeitstempel mit TTL-Bereinigung beim Prüfen, keine Threads pro Datei mehr. MB7 Spawn-Queue ohne Tick-Budget (07.12.): SpawnHandler: MAX_COMMANDS_PER_TICK = 5, Rest der Queue in Folgeticks. MB8 Tote NPCs nie aufgeräumt (07.12.): RevivalManager: Gräber dauerhaft toter NPCs nach 7 Ingame-Tagen via GravestoneManager.archiveExpiredGraves ins Archiv, Chat-Hinweis an Viewer. MB11 Tower-Level-System fehlt (07.12.): Tower.level ist echtes, persistiertes Feld (Default 1, begrenzt per TowerLevelConfig) – umgesetzt zusammen mit MG5 (Sitzung „Punkte 1.4").
