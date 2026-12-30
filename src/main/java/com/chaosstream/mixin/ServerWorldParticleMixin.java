package com.chaosstream.mixin;

import com.chaosstream.util.ParticleBudget;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Partikel-Budget (MO5): skaliert die Menge aller serverseitig gesendeten Partikel
 * nach der Qualitätsstufe in chaos-settings.json.
 */
@Mixin(ServerWorld.class)
public abstract class ServerWorldParticleMixin {

    @Inject(method = "spawnParticles(Lnet/minecraft/particle/ParticleEffect;DDDIDDDD)I",
            at = @At("HEAD"), cancellable = true)
    private <T extends ParticleEffect> void chaosstream$dropDirectional(T particle, double x, double y, double z,
                                                                       int count, double dx, double dy, double dz,
                                                                       double speed, CallbackInfoReturnable<Integer> cir) {
        // count 0/1: Einzelpartikel (meist in Schleifen) → zufällig auslassen
        if (count <= 1 && !ParticleBudget.keep()) {
            cir.setReturnValue(0);
        }
    }

    @ModifyVariable(method = "spawnParticles(Lnet/minecraft/particle/ParticleEffect;DDDIDDDD)I",
                    at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int chaosstream$scaleCount(int count) {
        return ParticleBudget.scale(count);
    }
}
