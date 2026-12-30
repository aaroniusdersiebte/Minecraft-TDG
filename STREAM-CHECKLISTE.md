# Stream-Checkliste (Generalprobe)

Vor jedem Stream einmal von oben nach unten. Dauer ca. 5 Minuten.

## 1. Vor dem Serverstart
- [ ] Neuste Mod-JAR (`build/libs/chaos-stream-mod-1.0.0.jar`) im `mods/` von Server **und** Client
- [ ] Visualizer läuft (MinecraftModule aktiv, schreibt `chaos-input.json` alle 5 s)
- [ ] Optional: Welt-Ordner zusätzlich von Hand kopieren (z. B. auf externe Platte); die Mod-Backups liegen im selben Server-Ordner

## 2. Nach dem Serverstart (ingame)
- [ ] `/chaos selftest` → alles grün (gelb prüfen, rot = nicht live gehen)
  - Command-Ordner, Visualizer (< 15 s), Village Core, Mauer-Blueprint, NPC-Datei, Speed-Baseline,
    Pause/Wellen-Schalter, `chaos-safety.json`, Backups, Spieler online
- [ ] Nach ca. 30 s läuft das automatische Session-Backup → `/chaos backup list` zeigt es
- [ ] Pause nicht aktiv (Bossbar „⏸ PAUSE“ darf nicht sichtbar sein)

## 3. Testbefehle (`test-all.bat`, Pfad oben in der Datei prüfen)
- [ ] Einen NPC spawnen (Menüpunkt 3) → erscheint, Namensschild stimmt
- [ ] Surprise / Support (6, 7) → Effekt + Chat-Rückmeldung im Visualizer
- [ ] `/chaos test tnt` (nur 1 TNT) → explodiert, danach 3 s Schutz
- [ ] Pause-Taste (Keybind „Pause / BRB umschalten“) drücken → Bossbar „⏸ PAUSE“; nochmal → weg

## 4. Notfälle während des Streams
| Lage | Befehl |
|---|---|
| Kurz weg / BRB | Pause-Taste oder `/chaos pause` → Zuschauer-Befehle warten, `/chaos resume` spielt sie gedrosselt ab |
| Alles kippt (Lag, Death-Loop, Bug) | `/chaos panic` **2× innerhalb 5 s** → Pause an, Welle aus, Monster/TNT weg, Feuer aus, heilen |
| Visualizer abgestürzt | Hinweis in der Actionbar, Speed-Modus fällt automatisch auf Normal; Visualizer neu starten |
| Daten kaputt | `/chaos backup list` → `/chaos rollback <n>` (2× innerhalb 10 s) → Server neu starten |

## 5. Einstellungen (`chaos-safety.json` im Server-Root, `/chaos safety reload`)
| Schlüssel | Standard | Wirkung |
|---|---|---|
| `max_tnt_count` | 5 | TNT pro Befehl; `0` = TNT aus (Befehl abgewiesen, Punkte zurück) |
| `min_tnt_fuse_ticks` / `max_tnt_fuse_ticks` | 40 / 120 | Zündzeit (20 Ticks = 1 s) |
| `min_teleport_radius` / `max_teleport_radius` | 60 / 300 | Teleport-Weite in Blöcken |
| `max_buff_duration_seconds` / `max_buff_amplifier` | 120 / 2 | Buffs |
| `max_chaos_per_command` | 50 | add_chaos pro Befehl |
| `cooldown_seconds` | tnt 15, teleport 30, blitz 5, wetter 30, creeper 3 | globaler Cooldown je Befehl (für alle Zuschauer) |
| `shield_ticks` | 60 | Schutz nach Teleport/TNT-Treffer (3 s) |
| `tnt_min_health_percent` | 0.3 | darunter kein TNT |
| `replay_interval_ticks` / `max_buffered_commands` | 40 / 200 | Nachspielen nach Pause (1 Befehl alle 2 s) |
| `visualizer_timeout_seconds` | 30 | ab da gilt der Visualizer als offline |
| `backups_enabled` / `backup_keep` | true / 10 | automatische Backups (Session-Start + jede Abenddämmerung) |
