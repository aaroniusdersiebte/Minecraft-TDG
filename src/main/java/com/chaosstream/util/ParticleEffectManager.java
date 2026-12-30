package com.chaosstream.util;

import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;

import java.util.UUID;

/**
 * Manager für Partikel-Effekte von NPCs
 * Ersetzt das leuchtende X-Ray (Glowing) durch dezentere Partikel
 */
public class ParticleEffectManager {
    private static ParticleEffectManager instance;

    private ParticleEffectManager() {}

    public static ParticleEffectManager getInstance() {
        if (instance == null) {
            instance = new ParticleEffectManager();
        }
        return instance;
    }

    /**
     * Tick-Methode für Partikel (wird jeden Tick aufgerufen, interne Drosselung)
     */
    public void tick(MinecraftServer server) {
        // Partikel-Budget (MO5): NPC-Dauerfunken auf low aus, auf medium halber Takt
        if (!ParticleBudget.ambientEnabled()) return;
        long globalTick = server.getTicks();
        NPCManager npcManager = NPCManager.getInstance();
        
        for (WorkerNPC worker : npcManager.getAllWorkers()) {
            if (worker.getState() != WorkerNPC.WorkerState.ACTIVE) continue;

            CustomWorkerEntity entity = npcManager.getEntity(worker.getEntityUUID());
            if (entity == null || !entity.isAlive()) continue;

            ServerWorld world = (ServerWorld) entity.getWorld();
            
            // OPTIMIERUNG: Nur Partikel berechnen/senden, wenn ein Spieler in der Nähe ist (48 Blöcke)
            // Das spart massiv CPU und Netzwerk-Bandbreite bei vielen NPCs.
            if (world.getClosestPlayer(entity, 48.0) == null) {
                continue;
            }
            
            // Puls-Logik: 40 Ticks Zyklus (2 Sek)
            int pulseCycle = 40 * ParticleBudget.ambientIntervalMultiplier();
            long offset = Math.abs(worker.getUuid().getMostSignificantBits()) % pulseCycle;
            long phase = (globalTick + offset) % pulseCycle;

            // Der "Abschuss" passiert genau bei Phase 0
            if (phase == 0) {
                spawnFirework(world, entity, worker);
            } 
            // Ein paar nachfolgende "Funken" während der ersten 5 Ticks
            else if (phase < 5) {
                if (world.random.nextFloat() < 0.4f) {
                    spawnSingleSpark(world, entity, worker);
                }
            }
        }
    }

    /**
     * Schießt eine Salve von Partikeln nach oben
     */
    private void spawnFirework(ServerWorld world, CustomWorkerEntity entity, WorkerNPC worker) {
        double x = entity.getX();
        double y = entity.getY() + 0.1; // Start am Fuß/Boden für "Hochschießen"-Look
        double z = entity.getZ();

        int count = 5; // 5 Partikel pro Salve
        
        for (int i = 0; i < count; i++) {
            // Zufälliger Winkel leicht nach außen, aber hauptsächlich nach oben
            double vx = (world.random.nextDouble() - 0.5) * 0.15;
            double vy = 0.25 + world.random.nextDouble() * 0.2; // Kraftvoll nach oben
            double vz = (world.random.nextDouble() - 0.5) * 0.15;

            // Wähle Partikel basierend auf Status
            if (worker.isFollowing()) {
                world.spawnParticles(ParticleTypes.END_ROD, x, y + 1.0, z, 0, vx, vy, vz, 1.0);
            }
            if (worker.hasArmorBuff() || worker.hasAlchemistBuff()) {
                world.spawnParticles(ParticleTypes.GLOW, x, y + 1.0, z, 0, vx, vy, vz, 1.0);
            }
            if (worker.hasPushBoost()) {
                world.spawnParticles(ParticleTypes.WITCH, x, y + 1.0, z, 0, vx, vy, vz, 1.0);
            }
        }
    }

    /**
     * Spawnt einen einzelnen, langsameren Partikel als "Nachglühen"
     */
    private void spawnSingleSpark(ServerWorld world, CustomWorkerEntity entity, WorkerNPC worker) {
        double vx = (world.random.nextDouble() - 0.5) * 0.05;
        double vy = 0.1 + world.random.nextDouble() * 0.1;
        double vz = (world.random.nextDouble() - 0.5) * 0.05;

        if (worker.isFollowing()) {
            world.spawnParticles(ParticleTypes.END_ROD, entity.getX(), entity.getY() + 1.2, entity.getZ(), 0, vx, vy, vz, 1.0);
        } else if (worker.hasArmorBuff() || worker.hasAlchemistBuff()) {
            world.spawnParticles(ParticleTypes.GLOW, entity.getX(), entity.getY() + 1.2, entity.getZ(), 0, vx, vy, vz, 1.0);
        }
    }
}
