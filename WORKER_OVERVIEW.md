# Worker Ubersicht - Chaos Stream Mod

Hier ist eine schnelle Ubersicht aller 12 Worker-Klassen, ihrer Aufgaben und Stats.

## Sammler (6 Klassen - Rohstoffe)

| Klasse | Output (pro Zyklus) | Rohstoff | Tag-Aufgabe | Nacht-Aufgabe |
|--------|---------------------|----------|-------------|---------------|
| **Stein-Sammler** | 10 Stein | STONE | Mine (Wandern) | Kampfen (Nahkampf) |
| **Eisen-Sammler** | 5 Eisen | IRON | Mine (Wandern) | Kampfen (Nahkampf) |
| **Gold-Sammler** | 3 Gold | GOLD | Mine (Wandern) | Kampfen (Nahkampf) |
| **Bauer** | 15 Nahrung | RAW_FOOD | Feld (Wandern) | Kampfen (Nahkampf) |
| **Pilz-Sammler** | 5 Pilze | MUSHROOM | Sammeln (Wandern) | Kampfen (Nahkampf) |
| **Holz-Sammler** | 10 Holz | WOOD | Holzfallen (Wandern) | Kampfen (Nahkampf) |

## Verarbeiter (4 Klassen - Produktion)

| Klasse | Rezepte | Tag-Aufgabe | Nacht-Aufgabe |
|--------|---------|-------------|---------------|
| **Koch** | 2 Nahrung -> 1 Essen | Kochen (Auto) | Kampfen (Nahkampf) |
| **Schmied** | 5 Eisen -> 1 Rustung<br>5 Holz -> 5 Munition | Schmieden (Auto) | **Turme nachladen** (Kampft NICHT) |
| **Alchemist** | 5 Pilze -> 1 Schadens-Trank | Brauen (Auto) | Support (Kampft NICHT) |
| **Bastler** | 5 Stein -> 2 Zement<br>2 Gold -> 1 Repair-Kit | Basteln (Auto) | Kampfen (Nahkampf) |

## Supporter (2 Klassen - Dienstleistung)

| Klasse | Funktion | Tag-Aufgabe | Nacht-Aufgabe |
|--------|----------|-------------|---------------|
| **Heiler** | Heilt Spieler/NPCs | **Wiederbelebung** (Tote) | Heilen (Lebende) |
| **Baumeister** | Baut/Repariert Mauern | Mauern reparieren | Core reparieren |

---

## Ressourcen-Ubersicht (12 Typen)

### Rohstoffe (6)
| Ressource | Gesammelt von | Verarbeitet zu |
|-----------|---------------|----------------|
| STONE (Stein) | Stein-Sammler | Zement (Bastler) |
| IRON (Eisen) | Eisen-Sammler | Rustung (Schmied) |
| GOLD | Gold-Sammler | Repair-Kit (Bastler) |
| RAW_FOOD (Nahrung) | Bauer | Essen (Koch) |
| MUSHROOM (Pilze) | Pilz-Sammler | Schadens-Trank (Alchemist) |
| WOOD (Holz) | Holz-Sammler | Munition (Schmied) |

### Verarbeitete Ressourcen (6)
| Ressource | Hergestellt von | Verbraucht fur |
|-----------|-----------------|----------------|
| CEMENT (Zement) | Bastler | Mauer-Bau |
| AMMO (Munition) | Schmied | Turme |
| REPAIR_KIT | Bastler | Mauer-Reparatur (Baumeister) |
| COOKED_FOOD (Essen) | Koch | NPC-Buff bei Nacht |
| ARMOR (Rustung) | Schmied | +20 HP Buff bei Nacht |
| DAMAGE_POTION (Schadens-Trank) | Alchemist | +25% DMG Buff bei Nacht |

---

## Produktionsketten

```
STEIN (Stein-Sammler) --> ZEMENT (Bastler) --> Mauer

HOLZ (Holz-Sammler) --> MUNITION (Schmied) --> Turme

EISEN (Eisen-Sammler) --> RUSTUNG (Schmied) --> +20 HP/NPC (Nacht)

NAHRUNG (Bauer) --> ESSEN (Koch) --> NPC-Buff (Nacht)

GOLD (Gold-Sammler) --> REPAIR_KIT (Bastler) --> Mauer-Reparatur

PILZE (Pilz-Sammler) --> SCHADENS-TRANK (Alchemist) --> +25% DMG (Nacht)
```

---

## Nacht-Buff-System

Bei Nachtanbruch werden automatisch Buffs aktiviert:

| Buff | Ressource | Effekt | Aktivierung |
|------|-----------|--------|-------------|
| **Essen-Buff** | COOKED_FOOD | Alle NPCs erhalten Buff | 1 Essen pro NPC |
| **Rustungs-Buff** | ARMOR | +20 HP pro NPC | 1 Rustung pro NPC |
| **Schadens-Buff** | DAMAGE_POTION | +25% Schaden fur ALLE NPCs | 1+ Trank vorhanden |

---

## Wichtige Hinweise

- **Zyklus:** Ressourcen werden **alle 2 Minuten** generiert
- **Kampf-NPCs:** Alle Sammler + Koch + Bastler kampfen nachts
- **Support-NPCs:** Heiler, Baumeister, Schmied & Alchemist bleiben nachts in der Base
- **Revival-Reset:** Nicht wiederbelebte NPCs werden bei Nachtanbruch permanent geloscht
- **Turm-Reload:** Schmied ladt Turme nach (<40% Munition = Priority)

---

## Spawn-Commands (Minecraft)

```
/chaos spawn_worker <class>
```

Verfugbare Klassen:
- `stone_miner`, `iron_miner`, `gold_miner`, `farmer`
- `mushroom_collector`, `wood_collector`
- `cook`, `blacksmith`, `alchemist`, `blaster` (Bastler)
- `healer`, `builder`

## Streamerbot-Integration

JSON-Command zum Spawnen:
```json
{"command":"spawn_worker","viewer_name":"ViewerName","class":"stone_miner"}
```
