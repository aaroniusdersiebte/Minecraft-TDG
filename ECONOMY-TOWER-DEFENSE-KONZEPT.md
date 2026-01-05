# 🏰 Chaos Stream Mod - Economy Tower Defense System
## Vollständiges Design-Dokument

---

## 📋 Inhaltsverzeichnis
1. [System-Übersicht](#system-übersicht)
2. [NPC-Klassen](#npc-klassen)
3. [Ressourcen-System](#ressourcen-system)
4. [Tag/Nacht-Zyklus](#tagnacht-zyklus)
5. [Arbeitsplatz-System](#arbeitsplatz-system)
6. [Kampf-System](#kampf-system)
7. [Revival-System](#revival-system)
8. [Hunger & Food-System](#hunger--food-system)
9. [JSON-Command-Interface](#json-command-interface)
10. [UI-System (Economy-Dashboard)](#ui-system-economy-dashboard)
11. [Balance & Zahlen](#balance--zahlen)
12. [Technische Architektur](#technische-architektur)
13. [Implementierungs-Roadmap](#implementierungs-roadmap)

---

## 🎯 System-Übersicht

### Vision
Ein **Economy-basiertes Tower Defense System**, bei dem Twitch-Viewer als NPCs spawnen, tagsüber Ressourcen sammeln/verarbeiten und nachts die Base gegen Monster-Wellen verteidigen.

### Kern-Prinzipien
- ✅ **Performance-First**: System muss 20-50+ NPCs gleichzeitig handhaben
- ✅ **Simpel & Skalierbar**: Einfache Basis-Mechaniken, später erweiterbar
- ✅ **Viewer-Integration**: Streamerbot → JSON → NPC-Spawning
- ✅ **Visuelles Feedback**: UI zeigt Ressourcen, NPCs, Produktions-Raten
- ✅ **Permadeath**: NPCs können permanent sterben (Spannung!)

### Spielschleife
```
TAG (10 Min = 10000 Ticks)
├─ NPCs laufen zu Arbeitsplätzen
├─ Ressourcen werden generiert (passiv + aktiv)
├─ Koch verarbeitet Essen
├─ Schmied verarbeitet Materialien
├─ Heiler belebt tote NPCs wieder (Warteschlange)
└─ Spieler kann neue NPCs spawnen/Klassen ändern

NACHT (7 Min = 7000 Ticks)
├─ Monster-Wellen spawnen (existierendes Wave-System)
├─ Kampf-NPCs greifen Monster an
├─ Support-NPCs bleiben in Base (Heiler heilt, Builder repariert)
├─ Essen-Buff wird aktiviert (HP-Boost)
└─ NPCs können sterben → Revival-Queue

REPEAT
```

---

## 👥 NPC-Klassen

### Klassen-Kategorien
- **Sammler** (Ressourcen generieren)
- **Verarbeiter** (Ressourcen umwandeln)
- **Supporter** (Spezial-Aufgaben)

---

### 🪨 **1. STEIN-SAMMLER**
**Kategorie:** Sammler
**Arbeitsplatz:** Mine (Stone/Deepslate-Bereich)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, im 10-Block-Radius wandern
**Nacht-Aufgabe:** Kämpfen (Basic Melee)

**Ressourcen-Output:**
- **10 Stein** pro Tag (generiert beim Sonnenaufgang)

**Stats:**
- HP: 20 (10 Herzen)
- Damage: 3 (1.5 Herzen)
- Speed: 1.0 (Standard)
- Rüstung: Keine

**Equipment:**
- Item in Hand: Steinspitzhacke (visuell)

**Verwendung:**
- Stein → Zement (Schmied) → Türme/Reparaturen (Builder)

---

### ⛏️ **2. EISEN-SAMMLER**
**Kategorie:** Sammler
**Arbeitsplatz:** Eisenmine (Cave/Underground)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, wandern
**Nacht-Aufgabe:** Kämpfen (Basic Melee)

**Ressourcen-Output:**
- **5 Eisen** pro Tag

**Stats:**
- HP: 20
- Damage: 3
- Speed: 1.0
- Rüstung: Keine

**Equipment:**
- Item in Hand: Eisenspitzhacke (visuell)

**Verwendung:**
- Eisen → Munition (Schmied) → Türme können schießen

---

### 💰 **3. GOLD-SAMMLER**
**Kategorie:** Sammler
**Arbeitsplatz:** Goldmine (Badlands/Mesa-Bereich)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, wandern
**Nacht-Aufgabe:** Kämpfen (Basic Melee)

**Ressourcen-Output:**
- **3 Gold** pro Tag

**Stats:**
- HP: 20
- Damage: 3
- Speed: 1.0
- Rüstung: Keine

**Equipment:**
- Item in Hand: Goldspitzhacke (visuell)

**Verwendung:**
- Gold → Repair Kits (Schmied) → Base-Reparatur (Builder)

---

### 🌾 **4. BAUER**
**Kategorie:** Sammler
**Arbeitsplatz:** Farmland (Weizen/Kartoffel-Felder)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, wandern
**Nacht-Aufgabe:** Kämpfen (Basic Melee)

**Ressourcen-Output:**
- **15 Nahrungsmittel** pro Tag (Rohware)

**Stats:**
- HP: 20
- Damage: 3
- Speed: 1.0
- Rüstung: Keine

**Equipment:**
- Item in Hand: Eisenhacke (visuell)

**Verwendung:**
- Nahrungsmittel → Essen (Koch) → HP-Buff für NPCs

---

### 🍳 **5. KOCH**
**Kategorie:** Verarbeiter
**Arbeitsplatz:** Küche (Lagerfeuer/Ofen-Bereich)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, wandern
**Nacht-Aufgabe:** Kämpfen (Basic Melee)

**Verarbeitung:**
- **Input:** 2 Nahrungsmittel → **Output:** 1 Essen
- Verarbeitet automatisch tagsüber (alle 2 Minuten, max 5 Essen/Tag)

**Stats:**
- HP: 20
- Damage: 3
- Speed: 1.0
- Rüstung: Keine

**Equipment:**
- Item in Hand: Lagerfeuer (visuell als Item)

**Verwendung:**
- Essen wird nachts für HP-Buff konsumiert

---

### ⚒️ **6. SCHMIED**
**Kategorie:** Verarbeiter
**Arbeitsplatz:** Schmiede (Amboss/Blast Furnace)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, wandern
**Nacht-Aufgabe:** Kämpfen (Basic Melee)

**Verarbeitung (automatisch tagsüber):**
- **Zement:** 5 Stein → 2 Zement (für Builder)
- **Munition:** 3 Eisen → 5 Munition (für Türme)
- **Repair Kit:** 2 Gold → 1 Repair Kit (für Builder)

**Stats:**
- HP: 25
- Damage: 4
- Speed: 1.0
- Rüstung: Leder-Rüstung

**Equipment:**
- Item in Hand: Amboss (visuell)
- Rüstung: Leder-Helm + Hose

**Verwendung:**
- Verarbeitet Rohstoffe zu nutzbaren Materialien

---

### 🧪 **7. ALCHEMIST**
**Kategorie:** Verarbeiter
**Arbeitsplatz:** Alchemie-Labor (Brewing Stand)
**Tag-Aufgabe:** Zum Arbeitsplatz laufen, wandern
**Nacht-Aufgabe:** Support (bleibt in Base, gibt Tränke aus)

**Verarbeitung:**
- **Input:** 2 Nahrungsmittel + 1 Gold → **Output:** 1 Schaden-Trank
- Trank gibt Kämpfern nachts **Strength I** (30 Sekunden)

**Stats:**
- HP: 20
- Damage: 0 (kämpft nicht)
- Speed: 1.0
- Rüstung: Keine

**Equipment:**
- Item in Hand: Trank (visuell)

**Besonderheit:**
- Gehört zu **Supporter** (kämpft NICHT nachts)
- Verteilt Tränke an Kämpfer in 15-Block-Radius

---

### 💚 **8. HEILER**
**Kategorie:** Supporter
**Arbeitsplatz:** Hospital (Beete mit Heilpflanzen)
**Tag-Aufgabe:** Revival-Warteschlange abarbeiten
**Nacht-Aufgabe:** Heilt lebende NPCs (2 HP alle 5 Sek, 10 Blöcke Radius)

**Revival-System:**
- **1 Heiler:** 1 NPC alle 5 Minuten (6000 Ticks)
- **2 Heiler:** 1 NPC alle 3 Minuten (3600 Ticks)
- **3+ Heiler:** 1 NPC alle 2 Minuten (2400 Ticks)
- **Kosten:** 3 Essen pro Revival

**Stats:**
- HP: 30
- Damage: 0 (kämpft nicht)
- Speed: 1.0
- Rüstung: Keine

**Equipment:**
- Item in Hand: Goldener Apfel (visuell)
- Helm: Gold-Helm (Symbol)

**Besonderheit:**
- Kämpft NICHT nachts
- Priorisiert Spieler > NPCs beim Heilen

---

### 🔧 **9. BUILDER**
**Kategorie:** Supporter
**Arbeitsplatz:** Bauhof (Werkbank/Chest-Bereich)
**Tag-Aufgabe:** Repariert Village Core (1 HP alle 10 Sek, kostet 1 Repair Kit)
**Nacht-Aufgabe:** Repariert Village Core (gleiche Logik)

**Reparatur-System:**
- **Village Core:** Max HP = 500
- **Kosten:** 1 Repair Kit pro 1 HP
- Patrol um Core wenn voll geheilt

**Stats:**
- HP: 25
- Damage: 2 (sehr schwach)
- Speed: 1.0
- Rüstung: Leder-Rüstung

**Equipment:**
- Item in Hand: Gold-Spitzhacke (Symbol)
- Rüstung: Leder-Brustplatte

**Besonderheit:**
- Kämpft nachts NUR im Notfall (wenn Core direkt angegriffen wird)
- Fokus auf Reparatur

---

## 💎 Ressourcen-System

### Ressourcen-Typen

| Ressource | Quelle | Verarbeitung | Verwendung |
|-----------|--------|--------------|------------|
| **Stein** | Stein-Sammler (10/Tag) | Schmied: 5 Stein → 2 Zement | Builder: Türme/Reparaturen |
| **Eisen** | Eisen-Sammler (5/Tag) | Schmied: 3 Eisen → 5 Munition | Türme: Schießen |
| **Gold** | Gold-Sammler (3/Tag) | Schmied: 2 Gold → 1 Repair Kit | Builder: Core-Reparatur |
| **Nahrungsmittel** | Bauer (15/Tag) | Koch: 2 Nahrung → 1 Essen | NPCs: HP-Buff nachts |
| **Zement** | Schmied (aus Stein) | - | Builder: Türme bauen |
| **Munition** | Schmied (aus Eisen) | - | Türme: Ammunition |
| **Repair Kit** | Schmied (aus Gold) | - | Builder: Core-Reparatur |
| **Essen** | Koch (aus Nahrung) | - | NPCs: HP-Buff (Hunger-System) |
| **Schaden-Trank** | Alchemist | - | Kämpfer: Strength I (30 Sek) |

### Ressourcen-Ketten (Flow)

```
STEIN-KETTE:
Stein-Sammler (10 Stein/Tag) → Schmied (5 Stein → 2 Zement) → Builder (Türme)

EISEN-KETTE:
Eisen-Sammler (5 Eisen/Tag) → Schmied (3 Eisen → 5 Munition) → Türme (Schießen)

GOLD-KETTE:
Gold-Sammler (3 Gold/Tag) → Schmied (2 Gold → 1 Repair Kit) → Builder (Core HP)

NAHRUNG-KETTE:
Bauer (15 Nahrung/Tag) → Koch (2 Nahrung → 1 Essen) → NPCs (HP-Buff)

TRANK-KETTE:
Bauer (Nahrung) + Gold-Sammler (Gold) → Alchemist → Kämpfer (Strength I)
```

### Balance-Beispiel (10 NPCs)
```
2x Stein-Sammler  = 20 Stein/Tag  → 8 Zement/Tag
1x Eisen-Sammler  = 5 Eisen/Tag   → 8 Munition/Tag
1x Gold-Sammler   = 3 Gold/Tag    → 1 Repair Kit/Tag
3x Bauer          = 45 Nahrung/Tag → 22 Essen/Tag (3x Koch)
2x Koch           = Verarbeitet 30 Nahrung → 15 Essen/Tag
1x Schmied        = Verarbeitet alles
1x Heiler         = 1 Revival alle 5 Min
1x Builder        = Repariert Core
```

---

## ☀️🌙 Tag/Nacht-Zyklus

### Tag-Phase (10 Minuten = 10000 Ticks)
**Dauer:** In-Game 13000 Ticks (Sonnenaufgang bis Sonnenuntergang)

**NPC-Verhalten:**
1. **Alle NPCs (außer Heiler):** Laufen zu Arbeitsplatz, wandern im 10-Block-Radius
2. **Heiler:** Arbeitet Revival-Warteschlange ab (tote NPCs wiederbeleben)
3. **Ressourcen-Generierung:** Passiv (bei Sonnenaufgang) + Aktiv (Verarbeitung)
4. **Koch/Schmied:** Verarbeiten Ressourcen automatisch (alle 2-3 Minuten)

**Spieler-Aktionen:**
- Neue NPCs spawnen (Streamerbot → JSON)
- Klassen ändern (3-Tage-Cooldown)
- Economy-UI öffnen (Hotkey "M")

---

### Nacht-Phase (7 Minuten = 7000 Ticks)
**Dauer:** In-Game 13000+ Ticks (Sonnenuntergang bis Sonnenaufgang)

**NPC-Verhalten:**
1. **Kämpfer (Sammler + Verarbeiter außer Alchemist):**
   - Laufen zu Spawn-Locations (existierendes Wave-System)
   - Greifen Monster an (Basic Melee)
   - Bekommen Essen-Buff falls verfügbar

2. **Supporter (Heiler, Builder, Alchemist):**
   - **Heiler:** Heilt lebende NPCs (2 HP/5 Sek, 10 Blöcke)
   - **Builder:** Repariert Core (1 HP/10 Sek, kostet Repair Kit)
   - **Alchemist:** Verteilt Tränke an Kämpfer (Strength I, 30 Sek)

3. **Monster-Wellen:**
   - Existierendes Wave-System (5 Wellen, Cooldowns, etc.)
   - NPCs greifen automatisch an (siehe Kampf-System)

**Essen-Buff:**
- NPCs die Essen haben: **+50% Max HP** (z.B. 20 HP → 30 HP)
- Buff endet bei Sonnenaufgang
- 1 Essen pro NPC (wird nachts konsumiert)

---

## 🏗️ Arbeitsplatz-System

### Konzept
Jede Klasse hat **1 definierten Arbeitsplatz** (BlockPos), den der Spieler manuell setzt.

### Arbeitsplatz-Marker
- **Block:** Spezieller Block (z.B. Banner mit Klassen-Farbe) oder Command `/chaos setworkplace <klasse>`
- **Speicherung:** `workplaces.json` (Klasse → BlockPos)
- **Radius:** NPCs wandern in **10 Blöcken** um den Marker

### NPC-Verhalten am Arbeitsplatz
1. **Goal-Priorität:**
   - `WalkToWorkplaceGoal` (Prio 1): Laufe zum Arbeitsplatz (Distance > 15 Blöcke)
   - `WanderAroundWorkplaceGoal` (Prio 2): Wandere in 10-Block-Radius
   - `LookAroundGoal` (Prio 3): Schaue dich um (idle)

2. **Path-Update:** Alle 100 Ticks (5 Sekunden) - Performance!

3. **Visueller Feedback:**
   - Partikel über Arbeitsplatz (z.B. VILLAGER_HAPPY für aktive Arbeiter)
   - Name-Tag zeigt Status: `§a[Arbeitet] §fViewerName`

---

## ⚔️ Kampf-System

### Minimalistisches Design
Um **Performance** bei vielen NPCs zu gewährleisten, bleibt das Kampf-System simpel.

### Kämpfer-NPCs (Sammler + Verarbeiter außer Alchemist)
**Stats:**
- **HP:** 20 (Standard), 30 mit Essen-Buff
- **Damage:** 3-4 (1.5-2 Herzen)
- **Range:** 3 Blöcke (Melee)
- **Speed:** 1.2 (nachts schneller)

**AI-Goals (Nacht):**
1. **MoveToSpawnLocationGoal** (Prio 1): Laufe zu nächster Wave-Spawn-Location (aus Wave-System)
2. **AttackNearestMonsterGoal** (Prio 2): Greife Monster in 15-Block-Radius an
3. **DefendCoreGoal** (Prio 3): Wenn Core HP < 50%, laufe zu Core und verteidige

**Target-Logik:**
- **Score-basiert:** `Score = distanceToNPC * 0.4 + distanceToCore * 0.6`
- Monster näher am Core = höhere Priorität

**Equipment (visuell):**
- Waffe: Holzschwert (Standard), Eisenschwert (Schmied/Bauer)
- Rüstung: Keine (außer Schmied: Leder-Rüstung)

---

### Supporter-NPCs (Heiler, Builder, Alchemist)
**Kämpfen NICHT!**

**AI-Goals (Nacht):**
1. **Heiler:** `HealNearbyNPCsGoal` (2 HP/5 Sek, 10 Blöcke, Spieler > NPCs)
2. **Builder:** `RepairCoreGoal` (1 HP/10 Sek, kostet 1 Repair Kit)
3. **Alchemist:** `DistributePotionsGoal` (Strength I an Kämpfer, 15 Blöcke)

**Retreat-Verhalten:**
- Bei Gefahr (Monster in 5 Blöcken): Laufe zu Core (kein Kampf!)

---

### Monster-Integration
Das **existierende Wave-System** bleibt unverändert:
- 5 Wellen pro Nacht
- Spawn-Locations (35-55 Blöcke vom Spieler)
- Tier-basierte Schwierigkeit (Chaos-Level)

**NPCs reagieren auf Wellen:**
- Laufen automatisch zu Spawn-Locations
- Greifen Monster an (siehe AttackNearestMonsterGoal)

---

## 💀 Revival-System

### Permadeath-Mechanik
Wenn ein NPC nachts stirbt:
1. **Grab-Marker:** Skeleton Skull am Todesort
2. **Revival-Queue:** NPC wird zur Warteschlange hinzugefügt
3. **Tagsüber:** Heiler beleben NPCs wieder (Reihenfolge: First-In-First-Out)
4. **Kein Revival bis nächsten Tag:** NPC ist permanent tot (Permadeath)

### Revival-Prozess
**Heiler-Anzahl → Revival-Speed:**
- **1 Heiler:** 1 NPC alle **5 Minuten** (6000 Ticks)
- **2 Heiler:** 1 NPC alle **3 Minuten** (3600 Ticks)
- **3+ Heiler:** 1 NPC alle **2 Minuten** (2400 Ticks)

**Kosten:**
- **3 Essen** pro Revival (aus Ressourcen-Vorrat)
- Wenn nicht genug Essen: NPC bleibt in Queue (nächster Tag)

**Visueller Feedback:**
- **Revival-Partikel:** TOTEM_OF_UNDYING + HAPPY_VILLAGER (30 Partikel)
- **Sound:** TOTEM_USE + BELL
- **Broadcast:** `§a💚 [ViewerName] wurde wiederbelebt! 💚`

**Daten:**
- `revival-queue.json`: Liste von verstorbenen NPCs (UUID, Name, Klasse, Todeszeit)
- NPCs behalten ihre Klasse nach Revival

---

### Permadeath
Wenn ein NPC **bis zum nächsten Tag nicht wiederbelebt wird:**
1. **Entfernung** aus allen Daten (`npcs.json`, `revival-queue.json`)
2. **Grab bleibt:** Skeleton Skull als Erinnerung
3. **Viewer muss neu spawnen:** Kann nicht mehr für diesen Stream spawnen/Klasse wechseln

---

## 🍖 Hunger & Food-System

### Simpel & Effektiv
Kein komplexes Hunger-Depletion-System, sondern ein **einfacher Buff-Mechanismus**.

### Mechanik
**Tagsüber:**
- Koch verarbeitet Nahrungsmittel zu Essen (2 Nahrung → 1 Essen)
- Essen wird im **Ressourcen-Vorrat** gespeichert

**Nachts (bei Sonnenuntergang):**
1. **Check:** Ist genug Essen vorhanden? (1 Essen pro Kämpfer-NPC)
2. **Ja:** Kämpfer bekommen **+50% Max HP** für die gesamte Nacht
   - Beispiel: 20 HP → 30 HP (Buff endet bei Sonnenaufgang)
3. **Nein:** Kein Buff (Standard-HP)

**Konsumierung:**
- Essen wird beim Buff-Aktivieren **verbraucht** (aus Vorrat abgezogen)
- 1 Essen = 1 NPC

### Balance-Beispiel
```
10 Kämpfer-NPCs + 3 Supporter-NPCs = 13 NPCs total

Essen-Bedarf pro Nacht: 10 Essen (nur Kämpfer)
Produktion: 3 Bauer (45 Nahrung) + 2 Koch (22 Essen/Tag)

Ergebnis: 22 Essen/Tag - 10 Essen/Nacht = +12 Essen Überschuss
→ Puffer für Revival (3 Essen pro Revival)
```

### Visueller Feedback
- **Name-Tag mit Buff:** `§a[❤ +50%] §fViewerName` (nachts)
- **Partikel:** HAPPY_VILLAGER beim Buff-Aktivieren
- **Sound:** ENTITY_PLAYER_BURP (lustig!)

---

## 📄 JSON-Command-Interface

### Existierendes System erweitern
Das aktuelle File-Watcher-System (`chaos-commands/`) bleibt, wird aber erweitert.

### Neue Commands

#### **1. spawn_worker** (Ersetzt create_villager & spawn_defender)
Spawnt einen Twitch-Viewer als NPC mit gewählter Klasse.

```json
{
  "command": "spawn_worker",
  "viewer_name": "ViewerName123",
  "class": "stone_miner",
  "player": "PlayerName"
}
```

**Parameter:**
- `viewer_name` (string, required): Twitch-Username des Viewers
- `class` (string, required): Klasse (siehe unten)
- `player` (string, optional): Spawnt beim Spieler, sonst am Village Core

**Klassen:**
- `stone_miner`, `iron_miner`, `gold_miner`
- `farmer`, `cook`, `blacksmith`, `alchemist`
- `healer`, `builder`

**Verhalten:**
- Spawnt NPC am Village Core (oder beim Spieler)
- NPC läuft sofort zum Arbeitsplatz (falls definiert)
- Wird in `npcs.json` gespeichert (UUID, Name, Klasse, Stats)

**Duplikat-Check:**
- Wenn Viewer bereits als NPC existiert: Fehlermeldung im Chat
- Viewer kann nur 1 NPC pro Stream haben

---

#### **2. change_class** (Neu)
Ändert die Klasse eines existierenden NPCs.

```json
{
  "command": "change_class",
  "viewer_name": "ViewerName123",
  "new_class": "farmer"
}
```

**Parameter:**
- `viewer_name` (string, required): Twitch-Username
- `new_class` (string, required): Neue Klasse

**Cooldown:**
- **3 In-Game Tage** (60 Minuten Realzeit)
- Gespeichert in `class-changes.json` (ViewerName → Timestamp)

**Verhalten:**
- NPC bleibt am selben Ort
- AI-Goals werden neu gesetzt (neuer Arbeitsplatz)
- Equipment wird aktualisiert
- Stats bleiben gleich (kein Level-Reset)

**Visueller Feedback:**
- Partikel-Explosion (ENCHANT + SMOKE)
- Broadcast: `§e[ViewerName] ist jetzt [Klasse]!`

---

#### **3. set_workplace** (Neu - Command, nicht JSON)
Setzt den Arbeitsplatz für eine Klasse (nur Spieler, nicht Streamerbot).

```
/chaos setworkplace <klasse>
```

**Verhalten:**
- Spieler steht auf gewünschtem Block
- Speichert Position in `workplaces.json`
- Marker: Banner mit Klassen-Farbe wird platziert

**Beispiel:**
```
/chaos setworkplace stone_miner
→ "Arbeitsplatz für Stein-Sammler gesetzt bei X: 100, Y: 64, Z: 200"
```

---

## 🖥️ UI-System (Economy-Dashboard)


Umbau des existierenden `DefenderCommandScreen` zu einem **Economy-Dashboard**.

**Hotkey:** `M` (bereits registriert in `ChaosClient.java`)

**Layout:**
```
╔═══════════════════════════════════════════════════════════╗
║           🏰 ECONOMY DASHBOARD                            ║
╠═══════════════════════════════════════════════════════════╣
║                                                           ║
║  📊 RESSOURCEN                  👥 NPCs (13 total)        ║
║  ─────────────────              ──────────────────        ║
║  🪨 Stein: 45 (+20/Tag)         🪨 Stein-Sammler: 2      ║
║  ⛏️ Eisen: 12 (+5/Tag)          ⛏️ Eisen-Sammler: 1      ║
║  💰 Gold: 8 (+3/Tag)            💰 Gold-Sammler: 1       ║
║  🌾 Nahrung: 30 (+45/Tag)       🌾 Bauer: 3              ║
║                                 🍳 Koch: 2               ║
║  🧱 Zement: 10                  ⚒️ Schmied: 1            ║
║  🔫 Munition: 25                🧪 Alchemist: 0          ║
║  🔧 Repair Kit: 3               💚 Heiler: 1             ║
║  🍖 Essen: 18 (-10/Nacht)       🔧 Builder: 1            ║
║  🧪 Trank: 2                                             ║
║                                                           ║
║  🏰 VILLAGE CORE                🌙 NACHT-INFO            ║
║  ─────────────────              ──────────────────        ║
║  HP: 450/500 [████████░░] 90%  Nächste Wave: Wave 3     ║
║                                 Cooldown: 45 Sek         ║
║                                                           ║
║  💀 REVIVAL-QUEUE (2 NPCs)                                ║
║  ─────────────────────────                                ║
║  1. ViewerName1 (Bauer) - 2:30 Min                       ║
║  2. ViewerName2 (Koch) - 5:00 Min                        ║
║                                                           ║
║                    [Schließen (ESC)]                      ║
╚═══════════════════════════════════════════════════════════╝
```

**Features:**
- **Auto-Update:** Aktualisiert sich jede Sekunde (via Packet von Server)
- **Farb-Codierung:** Positive Zahlen grün, Negative rot
- **Progress-Bars:** Für Core HP, Ressourcen-Vorrat
- **Klassen-Icons:** Emoji/Symbole für visuelle Klarheit
auch eine ansicht von allen momentanen npcs wäre schon bei denen ich sehe wie viel hp, schaden und kills und zuordnung vom job

**Technische Umsetzung:**
- Server sendet `EconomyDataPacket` (S2C) mit allen Daten
- Client rendert GUI (wie `DefenderCommandScreen`)
- Kein Input (nur Anzeige, später erweiterbar)

---



## ⚖️ Balance & Zahlen

### NPC-zu-Ressourcen-Ratio
**Ziel:** 10-15 NPCs sollten ausreichen für stabile Economy.

**Empfohlene Verteilung (15 NPCs):**
```
3x Stein-Sammler   = 30 Stein/Tag  → 12 Zement/Tag
2x Eisen-Sammler   = 10 Eisen/Tag  → 16 Munition/Tag
2x Gold-Sammler    = 6 Gold/Tag    → 3 Repair Kits/Tag
4x Bauer           = 60 Nahrung/Tag → 30 Essen/Tag
2x Koch            = Verarbeitet 60 Nahrung → 30 Essen/Tag
1x Schmied         = Verarbeitet alle Rohstoffe
1x Heiler          = 1 Revival alle 5 Min (12 Revivals/Tag)
1x Builder         = Repariert Core (max 50 HP/Tag = 50 Repair Kits)
```

**Ressourcen-Verbrauch (15 NPCs, 12 Kämpfer):**
- **Essen pro Nacht:** 12 Essen (Kämpfer-Buff)
- **Revival-Kosten:** 3 Essen pro Revival (ca. 6-9 Essen/Tag bei 2-3 Deaths)
- **Total Essen/Tag:** 12 + 9 = 21 Essen
- **Produktion:** 30 Essen/Tag → **+9 Essen Überschuss** ✅

**Core-Reparatur:**
- Builder repariert max **50 HP/Tag** (bei genug Repair Kits)
- Produktion: 3 Repair Kits/Tag = **3 HP/Tag** (reicht für leichte Schäden)

**Türme (später):**
- Munition-Verbrauch: 10 Munition/Nacht (5 Türme á 2 Munition)
- Produktion: 16 Munition/Tag → **+6 Munition Überschuss** ✅

---

### Essen-Buff Balance
**Vorschlag:** +50% Max HP für Kämpfer nachts

**Begründung:**
- **Ohne Buff:** Kämpfer haben 20 HP → sterben schnell (2-3 Hits von Zombies)
- **Mit Buff:** 30 HP → überleben 4-5 Hits → mehr Chancen
- **Incentive:** Spieler muss Bauer + Koch managen (sonst schwache Nacht)

**Alternative Buffs (später erweiterbar):**
- +50% HP (Standard) ✅
- +20% Damage (optional)
- +10% Speed (optional)

---

### Revival-Speed Balance
**Ziel:** Permadeath soll Spannung erzeugen, aber nicht zu hart sein.

**Heiler-Anzahl-Scaling:**
- **1 Heiler (5 Min/Revival):** Langsam, aber schaffbar (max 12 Revivals/Tag)
- **2 Heiler (3 Min/Revival):** Mittel (max 20 Revivals/Tag)
- **3+ Heiler (2 Min/Revival):** Schnell (max 30 Revivals/Tag)

**Bei 2-3 Deaths pro Nacht:**
- 1 Heiler reicht aus
- Bei mehr Deaths: Spieler muss mehr Heiler spawnen (Resource-Management!)

---

### Arbeitsplatz-Radius
**10 Blöcke** ist ein guter Kompromiss:
- Groß genug für natürliche Bewegungen
- Klein genug um NPCs "gruppiert" zu halten
- Performance-freundlich (keine weiten Path-Finds)

---

## 🏗️ Technische Architektur

### Code-Struktur (Server-Side)

```
src/main/java/com/chaosstream/
├── ChaosMod.java                   # Haupt-Mod-Entrypoint (BEHALTEN)
├── ChaosManager.java               # Chaos-Level (BEHALTEN)
├── FileWatcher.java                # JSON-Commands (BEHALTEN, erweitern)
├── CommandHandler.java             # Brigadier-Commands (BEHALTEN, erweitern)
├── WaveManager.java                # Wave-System (BEHALTEN, unverändert)
├── SpawnUtils.java                 # Entity-Spawning (BEHALTEN)
├── SoundEffects.java               # Sounds (BEHALTEN)
│
├── npc/                            # NEU: NPC-System
│   ├── WorkerNPC.java              # Daten-Klasse (Name, Klasse, Stats, UUID)
│   ├── NPCManager.java             # Singleton: NPC-Tracking, Spawning, Persistenz
│   ├── NPCClass.java               # Enum: 9 Klassen mit Stats
│   ├── NPCGoals.java               # AI-Goals (Work, Combat, Support)
│   ├── NPCSpawner.java             # Spawning-Logik (Villager-Entity)
│   └── NPCStats.java               # Stats-Calculator (HP, Damage, Speed)
│
├── economy/                        # NEU: Ressourcen-System
│   ├── ResourceManager.java        # Singleton: Ressourcen-Vorrat, Produktion
│   ├── ResourceType.java           # Enum: 9 Ressourcen-Typen
│   ├── ProductionChain.java        # Verarbeitungs-Logik (Koch, Schmied, Alchemist)
│   └── WorkplaceManager.java       # Arbeitsplatz-Tracking (Klasse → BlockPos)
│
├── revival/                        # NEU: Revival-System
│   ├── RevivalQueue.java           # Warteschlange für tote NPCs
│   ├── RevivalManager.java         # Revival-Logik (Heiler-Speed, Kosten)
│   └── DeathTracker.java           # Trackt NPC-Deaths
│
├── combat/                         # NEU: Kampf-System
│   ├── CombatManager.java          # Kampf-Logik (Target-Selection, Damage)
│   ├── FoodBuffSystem.java         # Essen-Buff (HP-Boost nachts)
│   └── AlchemistBuffSystem.java    # Trank-Buff (Strength I)
│
├── network/                        # BEHALTEN & ERWEITERN
│   ├── NetworkHandler.java         # Packet-Registry
│   ├── EconomyDataPacket.java      # S2C: Economy-Daten für UI
│   └── WorkerCommandPacket.java    # C2S: Commands (später)
│
└── village/                        # BEHALTEN
    └── VillageManager.java         # Village Core HP (existiert bereits)
```

---

### Daten-Persistenz

**Neue JSON-Dateien:**
1. **npcs.json** - Alle lebenden NPCs
   ```json
   {
     "npcs": [
       {
         "uuid": "12345678-1234-1234-1234-123456789abc",
         "viewer_name": "ViewerName123",
         "class": "stone_miner",
         "health": 20,
         "position": {"x": 100, "y": 64, "z": 200},
         "spawn_time": 1234567890
       }
     ]
   }
   ```

2. **workplaces.json** - Arbeitsplätze
   ```json
   {
     "workplaces": {
       "stone_miner": {"x": 50, "y": 64, "z": 100},
       "iron_miner": {"x": 30, "y": 50, "z": 80},
       "farmer": {"x": 120, "y": 64, "z": 150}
     }
   }
   ```

3. **resources.json** - Ressourcen-Vorrat
   ```json
   {
     "resources": {
       "stone": 45,
       "iron": 12,
       "gold": 8,
       "raw_food": 30,
       "cement": 10,
       "ammo": 25,
       "repair_kit": 3,
       "cooked_food": 18,
       "potions": 2
     }
   }
   ```

4. **revival-queue.json** - Tote NPCs
   ```json
   {
     "queue": [
       {
         "uuid": "dead-npc-uuid",
         "viewer_name": "ViewerName1",
         "class": "farmer",
         "death_time": 1234567890
       }
     ]
   }
   ```

5. **class-changes.json** - Cooldown-Tracking
   ```json
   {
     "viewers": {
       "ViewerName123": {
         "last_change": 1234567890,
         "cooldown_ends": 1234571490
       }
     }
   }
   ```

**Existierende Dateien:**
- `chaos-data.json` (Chaos-Level) - BEHALTEN
- `defender-data.json` - **ENTFERNEN** (altes System)
- `stream-stats.json` - BEHALTEN (für OBS-Overlay)

---

### Performance-Optimierungen

**Problem:** 20-50 NPCs mit AI-Goals können laggen!

**Lösungen:**
1. **Path-Update-Intervall:** Nur alle 100 Ticks (5 Sekunden) statt jedes Tick
2. **Goal-Prioritäten:** Wichtige Goals (Combat) > Unwichtige (Wander)
3. **Lazy-Loading:** Ressourcen-Verarbeitung nur alle 2-3 Minuten
4. **Chunk-Loading:** NPCs despawnen nur wenn Chunk unloaded (kein Respawn nötig)
5. **Batch-Processing:** Revival-Queue 1x pro Minute checken, nicht jedes Tick

---

## 🗺️ Implementierungs-Roadmap

### Phase 1: Basis-Infrastruktur (Core-System)
**Ziel:** NPC-Klassen, Spawning, Arbeitsplätze

**Tasks:**
1. ✅ Erstelle `npc/` Package mit:
   - `NPCClass.java` (Enum mit 9 Klassen)
   - `WorkerNPC.java` (Daten-Klasse)
   - `NPCManager.java` (Singleton, Tracking, Persistenz)
   - `NPCSpawner.java` (Spawning-Logik)

2. ✅ JSON-Command: `spawn_worker`
   - Erweitere `FileWatcher.java` um neuen Command
   - Spawne Villager-Entity mit Custom-Name + Equipment
   - Speichere in `npcs.json`

3. ✅ Arbeitsplatz-System:
   - `WorkplaceManager.java` (Klasse → BlockPos)
   - Command: `/chaos setworkplace <class>`
   - Speichere in `workplaces.json`

4. ✅ AI-Goals (Tag):
   - `WalkToWorkplaceGoal` (Laufe zu Arbeitsplatz)
   - `WanderAroundWorkplaceGoal` (Wandere in 10-Block-Radius)

**Test:** Spawne 5 NPCs, setze Arbeitsplätze, beobachte Verhalten

---

### Phase 2: Ressourcen-System
**Ziel:** Produktion, Verarbeitung, Speicherung

**Tasks:**
1. ✅ Erstelle `economy/` Package:
   - `ResourceType.java` (Enum mit 9 Typen)
   - `ResourceManager.java` (Singleton, Vorrat, Produktion)
   - `workplaces.json` Persistenz

2. ✅ Ressourcen-Generierung:
   - Bei Sonnenaufgang: Sammler generieren Ressourcen (passiv)
   - Verarbeiter (Koch, Schmied): Alle 2 Min Ressourcen umwandeln

3. ✅ Produktions-Ketten:
   - `ProductionChain.java` (Logik für Koch, Schmied, Alchemist)
   - Check: Genug Input-Ressourcen? → Verarbeite

4. ✅ UI-Daten-Export:
   - Erstelle `economy-dashboard.json` (wie `stream-stats.json`)
   - Update alle 1 Sekunde

**Test:** 3 Bauer + 1 Koch → Nach 1 Tag sollte Essen vorhanden sein

---

### Phase 3: Tag/Nacht-Zyklus & Hunger
**Ziel:** Essen-Buff, Tag/Nacht-Verhalten

**Tasks:**
1. ✅ Tag/Nacht-Detection:
   - In `ChaosMod.java` (onServerTick): Check `world.getTimeOfDay()`
   - Event: `onDayStart()`, `onNightStart()`

2. ✅ Essen-Buff-System:
   - `FoodBuffSystem.java` (combat/ Package)
   - Bei Nacht: Check Essen-Vorrat → Aktiviere Buff (+50% HP)
   - Bei Tag: Entferne Buff

3. ✅ AI-Goals (Nacht):
   - `MoveToSpawnLocationGoal` (Laufe zu Wave-Spawn)
   - `AttackNearestMonsterGoal` (Greife Monster an)

**Test:** Spawne 5 Kämpfer, starte Nacht, checke HP-Buff

---

### Phase 4: Kampf-System
**Ziel:** NPCs greifen Monster an

**Tasks:**
1. ✅ Erstelle `combat/` Package:
   - `CombatManager.java` (Target-Selection, Score-basiert)
   - `NPCGoals.java`: `AttackNearestMonsterGoal`

2. ✅ Integration mit Wave-System:
   - NPCs laufen zu Spawn-Locations (aus `WaveManager`)
   - Greifen automatisch an

3. ✅ Supporter-Verhalten (Nacht):
   - Heiler: `HealNearbyNPCsGoal`
   - Builder: `RepairCoreGoal`
   - Alchemist: `DistributePotionsGoal`

**Test:** Starte Nacht-Wave, beobachte Kampf-Verhalten

---

### Phase 5: Revival-System
**Ziel:** Permadeath, Revival-Queue, Heiler

**Tasks:**
1. ✅ Erstelle `revival/` Package:
   - `RevivalQueue.java` (FIFO-Queue)
   - `RevivalManager.java` (Heiler-Speed, Kosten)
   - `DeathTracker.java` (Entity-Death-Event)

2. ✅ Death-Handling:
   - Bei NPC-Tod: Füge zu Revival-Queue hinzu
   - Spawne Grab-Marker (Skeleton Skull)
   - Entferne aus `npcs.json`

3. ✅ Revival-Logik (Tag):
   - Heiler arbeitet Queue ab (alle X Minuten)
   - Check: Genug Essen? → Revival
   - Respawne NPC am Core

4. ✅ Permadeath:
   - Bei Tag-Ende: Noch in Queue? → Permanent tot
   - Entferne aus allen Daten

**Test:** Töte 3 NPCs nachts, beobachte Revival tagsüber

---

### Phase 6: UI-System
**Ziel:** Economy-Dashboard (In-Game oder Overlay)

**Option A: In-Game GUI**
1. ✅ Erweitere `client/` Package:
   - Rename `DefenderCommandScreen.java` → `EconomyDashboard.java`
   - Zeige Ressourcen, NPCs, Core HP, Revival-Queue

2. ✅ Networking:
   - `EconomyDataPacket.java` (S2C): Server → Client
   - Update alle 1 Sekunde

**Option B: Externes Overlay**
1. ✅ `economy-dashboard.json` (bereits in Phase 2)
2. ✅ Erstelle `economy-overlay.html` (wie `stream-overlay.html`)
3. ✅ OBS Browser-Source Setup

**Test:** Öffne UI, checke ob Daten korrekt angezeigt werden

---

### Phase 7: Klassen-Wechsel & Polish
**Ziel:** Berufs-Wechsel, Cooldowns, Bug-Fixes

**Tasks:**
1. ✅ JSON-Command: `change_class`
   - Check Cooldown (3 Tage)
   - Ändere NPC-Klasse (Equipment, Goals)

2. ✅ Cooldown-System:
   - `class-changes.json` (Viewer → Timestamp)
   - Check bei Command

3. ✅ Bug-Fixes & Optimierungen:
   - Performance-Tuning (Path-Updates, Goal-Prioritäten)
   - Balance-Adjustments (Ressourcen-Raten)

4. ✅ Dokumentation:
   - Update `README.md`
   - Erstelle `ECONOMY-SYSTEM-GUIDE.md` (für Spieler)

**Test:** Kompletter Durchlauf (1 In-Game Tag + Nacht)

---

## ✅ Akzeptanz-Kriterien

### Minimale funktionierende Version (MVP):
- ✅ 9 NPC-Klassen spawnen via JSON-Command
- ✅ NPCs laufen zu Arbeitsplätzen und wandern
- ✅ Ressourcen werden generiert (passiv + aktiv)
- ✅ Tag/Nacht-Zyklus: Arbeiten vs. Kämpfen
- ✅ Essen-Buff funktioniert
- ✅ NPCs greifen Monster an
- ✅ Revival-System mit Permadeath
- ✅ UI zeigt Ressourcen & NPCs an

### Erweiterte Features (später):
- ⏳ Türme (Bau-System, Munition-Verbrauch)
- ⏳ Mod/VIP/Sub-Vorteile (Stats + Kosmetik)
- ⏳ Interaktives UI (NPCs per Klick zuweisen)
- ⏳ Formations-Commands (Group-Control)
- ⏳ Statistiken (Damage-Tracking, Leaderboards)

---

## 🎉 Fazit

Dieses Konzept beschreibt ein **vollständig funktionierendes Economy-Tower-Defense-System** mit:
- ✅ **9 NPC-Klassen** (Sammler, Verarbeiter, Supporter)
- ✅ **Ressourcen-System** mit Produktions-Ketten
- ✅ **Tag/Nacht-Zyklus** (Arbeiten vs. Kämpfen)
- ✅ **Revival-System** mit Permadeath-Spannung
- ✅ **Hunger-System** (Essen-Buff)
- ✅ **UI-Dashboard** (Ressourcen-Übersicht)
- ✅ **Performance-Optimiert** für 20-50 NPCs
- ✅ **Erweiterbar** für zukünftige Features

Das System ist **simpel gehalten** (minimalistischer Kampf, passives Arbeiten), aber **skalierbar** für spätere Komplexität (Türme, interaktive UI, Stats).

---

**Nächster Schritt:** Implementierung starten (Phase 1)! 🚀
