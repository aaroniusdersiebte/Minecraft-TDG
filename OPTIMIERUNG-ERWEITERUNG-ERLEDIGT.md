# Ideen-Liste Zappify – Erledigt (Archiv)

Erledigte Punkte zu OPTIMIERUNG-ERWEITERUNG-IDEEN.md. IDs bleiben stabil.

## Erledigt 12.2026

- MP5 Git aufräumen (30.12.): .gradle/ und build/ aus dem Index genommen, Zone.Identifier- und .bak-Dateien gelöscht (+ .gitignore-Einträge), 6 veraltete .bat samt .bak entfernt (behalten: gradlew, test-all, test-speed, modspeichern, ghflow); PROJECT_MAP/CLAUDE.md auf test-all.bat angepasst.
- MP11 Ein-Klick-Deploy und CI (30.12.): Gradle-Task `deploy` (build.gradle) kopiert das JAR nach Client+Server und räumt alte/sources-JARs weg, `modspeichern.bat` ruft ihn über WSL auf; GitHub Action `.github/workflows/test.yml` führt `./gradlew test` aus (CI erst grün, wenn die nie committeten Quelldateien im Repo sind).
- MO2 Event-Ticker (30.12.): Letzte 5 Ereignisse über overlay/EventTicker in overlay-state.json, in stream-overlay.html als Laufband am unteren Rand; optional als Actionbar (/chaos ticker on|off bzw. TICKER-Knopf in der Konsole, Standard aus).
- MO1 Overlay-Daten vereinheitlichen (30.12.): overlay/OverlayStateExporter schreibt jede Sekunde (nur bei Änderung, atomar) overlay-state.json mit Chaos/Tier, Welle+Countdown, Nacht, Core-HP, Top-NPCs und Events; stream-overlay.html liest nur noch diese Datei. Chaos-Check-Ergebnis und Expeditions-Rückkehr laufen jetzt auch in die Events. In-Game/OBS-Test offen.
- MP8 Balancing als JSON (30.12.): Balancing als JSON: chaos-balance.json (Server-Root, config/BalanceConfig + BalanceRegistry, Standards in resources/chaos-balance.default.json) für Wellen, Klassen, Türme, Kosten, Rezepte, Themen; /chaos reload ohne Neubau. Nebenbei behoben: Turm-/Wachturmkosten prüfen jetzt die Stückzahl.
- MO3 Nacht-Zusammenfassung (30.12.): overlay/NightSummary: bei Tagesanbruch Titel, Chat-Bilanz, Ticker und Overlay-Karte (20 s, stream-overlay.html) mit Kills, MVP-NPC, Gefallenen/Wiederbelebten und Chaos-Veränderung; bei Game-Over verworfen. Fix: nachts neu gespawnte NPCs können jetzt MVP werden.
- MO5 Partikel-Budget (30.12.): Partikel-Qualität low|medium|high (util/ParticleBudget, mixin/ServerWorldParticleMixin, /chaos particles bzw. FX-Knopf); auf low keine Dauer-Portalpartikel und NPC-Funken. Skalierte Mengen bleiben ≥ 2 (keine doppelte Ausdünnung), Test ParticleBudgetTest.
- MP10 Balancing-Simulator (30.12.): Balancing-Simulator ohne Spiel (Paket sim/, `./gradlew balancingSim -PsimArgs="--dir <Server>"`): wertet balancing-log.jsonl je Tier aus (zu leicht/passt/zu hart) und simuliert Wellen (mit Prognose aus Messwerten) sowie Wirtschaft inkl. Turm-Upgrade-Bezahlbarkeit aus chaos-balance.json; SimulatorTest.
- MP6 Rework: WebSocket statt Dateibrücke (30.12.): WebSocket-Bridge (bridge/WsServer+Bridge, 127.0.0.1:25580, Token in chaos-bridge.json): Commands/chaos_input rein, Ergebnisse/Level-Ups/NPCs/Expeditionen/Overlay als Push; command_id-Duplikatschutz, Dateibrücke bleibt Fallback. Visualizer BridgeClient.js, stream-overlay.html mit Nur-Lese-Token.
