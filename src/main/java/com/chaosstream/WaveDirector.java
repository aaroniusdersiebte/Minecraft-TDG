package com.chaosstream;

import com.chaosstream.baseupgrade.BaseUpgradeManager;
import com.chaosstream.baseupgrade.WallTier;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Wave-Direktor: wird EINMAL pro Wave-Start konsultiert (keine Tick-Kosten) und macht
 * die Wellen reaktiv auf den Spielverlauf statt rein zufällig:
 *
 * 1. Spawn-Seiten-Wahl: bewertet 4 Sektoren um den Core (Türme + Verteidiger pro Sektor)
 *    und biast die Spawn-Locations auf den schwächsten Sektor.
 * 2. Zusammensetzungs-Steuerung: Wandintegrität + Verteidiger-Anzahl beeinflussen die
 *    Wahrscheinlichkeit für Kommandant/Belagerungs-Brute-Rollen (siehe WaveManager.maybeSpawnSpecialRoles).
 *
 * HINWEIS: Ein Ein/Aus-Schalter über ChaosSettingsManager war geplant, aber diese Klasse
 * existiert im Repository aktuell nur als vorkompilierte .class-Datei (Quelltext fehlt) -
 * siehe Analyse-Notiz im Abschlussbericht. Der Direktor läuft daher fest aktiviert;
 * ein Toggle kann ergänzt werden sobald die Quelldatei wiederhergestellt ist.
 */
public final class WaveDirector {

    /** Ergebnis der Sektor-Analyse: Richtung + Winkelbereich des schwächsten Sektors. */
    public record WeakestSector(String directionName, double angleMinRad, double angleMaxRad) {}

    /** Ergebnis der Zusammensetzungs-Analyse: Bias-Multiplikatoren für Rollen-Chancen. */
    public record CompositionBias(double commanderMultiplier, double bruteMultiplier, double rammbockMultiplier) {}

    private static final int TOWER_SCAN_RADIUS = 100;
    private static final int TOWER_WEIGHT = 2;
    private static final int DEFENDER_WEIGHT = 1;

    private WaveDirector() {}

    /**
     * Bewertet 4 Sektoren (Nord/Ost/Süd/West) um den Core nach Verteidigungsstärke
     * (Türme + aktive, nicht-folgende Worker-NPCs) und gibt den schwächsten zurück.
     */
    public static WeakestSector findWeakestSector(BlockPos corePos) {
        int[] scores = new int[4]; // 0=N, 1=E, 2=S, 3=W

        TowerManager towerManager = ChaosMod.getTowerManager();
        if (towerManager != null) {
            for (Tower tower : towerManager.getAllTowers()) {
                BlockPos pos = tower.getPosition();
                if (pos.getSquaredDistance(corePos) > (double) TOWER_SCAN_RADIUS * TOWER_SCAN_RADIUS) continue;
                scores[sectorOf(corePos, pos)] += TOWER_WEIGHT;
            }
        }

        NPCManager npcManager = NPCManager.getInstance();
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE || worker.isFollowing()) continue;
            BlockPos pos = worker.getLastPosition();
            if (pos == null) continue;
            if (pos.getSquaredDistance(corePos) > (double) TOWER_SCAN_RADIUS * TOWER_SCAN_RADIUS) continue;
            scores[sectorOf(corePos, pos)] += DEFENDER_WEIGHT;
        }

        int weakestIdx = 0;
        for (int i = 1; i < 4; i++) {
            if (scores[i] < scores[weakestIdx]) weakestIdx = i;
        }

        return switch (weakestIdx) {
            case 0 -> new WeakestSector("NORDEN", -Math.PI / 4, Math.PI / 4);
            case 1 -> new WeakestSector("OSTEN", Math.PI / 4, 3 * Math.PI / 4);
            case 2 -> new WeakestSector("SÜDEN", 3 * Math.PI / 4, 5 * Math.PI / 4);
            default -> new WeakestSector("WESTEN", 5 * Math.PI / 4, 7 * Math.PI / 4);
        };
    }

    /**
     * Ordnet eine Position relativ zum Core einem Sektor zu (0=N, 1=E, 2=S, 3=W).
     * Nutzt Minecraft-Koordinaten: -Z = Nord, +X = Ost, +Z = Süd, -X = West.
     */
    private static int sectorOf(BlockPos corePos, BlockPos pos) {
        double dx = pos.getX() - corePos.getX();
        double dz = pos.getZ() - corePos.getZ();
        double angle = Math.atan2(dx, -dz); // 0 = Nord, PI/2 = Ost, ...
        if (angle < 0) angle += 2 * Math.PI;

        if (angle >= 7 * Math.PI / 4 || angle < Math.PI / 4) return 0; // Nord
        if (angle < 3 * Math.PI / 4) return 1; // Ost
        if (angle < 5 * Math.PI / 4) return 2; // Süd
        return 3; // West
    }

    /**
     * Bewertet die aktuelle Verteidigungslage für die Zusammensetzungs-Steuerung:
     * - Beschädigte Wand → mehr Belagerungs-Brutes (die Wände schneller durchbrechen)
     * - Viele aktive Verteidiger → mehr Kommandanten (lohnt sich, den Mobs Buffs zu geben)
     * - Niedriges Wand-Tier → mehr Rammböcke (die gegen Obsidian ohnehin wirkungslos sind)
     */
    public static CompositionBias assessComposition(ServerWorld world) {
        boolean wallDamaged = WallBlueprintManager.getInstance().findNextMissingBlock(world) != null;

        int defenderCount = 0;
        for (WorkerNPC worker : NPCManager.getInstance().getAllWorkers()) {
            if (worker.getState() == WorkerNPC.WorkerState.ACTIVE && !worker.isFollowing()) {
                defenderCount++;
            }
        }

        double bruteMultiplier = wallDamaged ? 1.6 : 0.7;
        double commanderMultiplier = defenderCount >= 5 ? 1.5 : (defenderCount <= 1 ? 0.5 : 1.0);

        WallTier wallTier = WallTier.fromIndex(BaseUpgradeManager.getInstance().getWallTierIndex());
        double rammbockMultiplier = switch (wallTier) {
            case STONE -> 1.6;
            case IRON -> 1.2;
            case OBSIDIAN -> 0.3;
        };

        return new CompositionBias(commanderMultiplier, bruteMultiplier, rammbockMultiplier);
    }
}
