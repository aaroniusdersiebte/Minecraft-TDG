package com.chaosstream;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import com.chaosstream.npc.entity.CustomWorkerEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TowerAttackLogic {
    private final TowerManager towerManager;

    // PERFORMANCE: Target-Cache pro Turm + Scan-Throttling
    // (vorher: getEntitiesByClass pro Turm JEDEN Tick, auch ohne Ziele in der Nähe)
    private final Map<Tower, HostileEntity> cachedTargets = new HashMap<>();
    private final Map<Tower, Long> nextScanTime = new HashMap<>();
    private static final int SCAN_INTERVAL = 5; // Ticks zwischen Ziel-Scans pro Turm
    private static final int CACHE_CLEANUP_INTERVAL = 1200; // Stale Einträge alle 60s räumen

    // PERFORMANCE: Save-Debouncing (vorher: Disk-Write bei jeder Munitionsänderung)
    private boolean saveDirty = false;
    private static final int SAVE_INTERVAL = 600; // 30 Sekunden

    public TowerAttackLogic(TowerManager towerManager) {
        this.towerManager = towerManager;
    }

    /**
     * Process attacks for all towers
     * Called every server tick
     */
    public void tick(ServerWorld world) {
        long now = world.getTime();

        // Stale Cache-Einträge (abgerissene Türme) periodisch räumen
        if (now % CACHE_CLEANUP_INTERVAL == 0) {
            cachedTargets.clear();
            nextScanTime.clear();
        }

        for (Tower tower : towerManager.getAllTowers()) {
            // Tick cooldown
            tower.tickCooldown();

            // Check if tower can attack
            if (!tower.canAttack()) {
                continue;
            }

            // Check ammo before attacking
            if (!tower.hasAmmo()) {
                showEmptyAmmoEffect(world, tower);
                continue;
            }

            // Support-Türme (Heiler/Rüstung) buffen statt anzugreifen
            if (tower.getType().getCategory() == TowerCategory.SUPPORT) {
                processSupportPulse(world, tower);
                continue;
            }

            // Find target (gecacht + throttled)
            HostileEntity target = getTarget(world, tower, now);
            if (target == null) {
                continue;
            }

            // Attack target
            attackTarget(world, tower, target);

            // Consume ammo after successful attack
            tower.consumeAmmo();
            saveDirty = true;

            // Reset cooldown
            tower.resetCooldown();
        }

        // Debounced Save: nur alle SAVE_INTERVAL Ticks (Server-Stop speichert separat)
        if (saveDirty && now % SAVE_INTERVAL == 0) {
            saveDirty = false;
            towerManager.save();
        }
    }

    /**
     * Liefert das Ziel für einen Turm: revalidiert den Cache, scannt sonst
     * höchstens alle SCAN_INTERVAL Ticks neu.
     */
    private HostileEntity getTarget(ServerWorld world, Tower tower, long now) {
        // Cache-Hit: Ziel lebt noch und ist in Reichweite?
        HostileEntity cached = cachedTargets.get(tower);
        if (cached != null) {
            if (cached.isAlive() && !cached.isRemoved() && isInRange(tower, cached)) {
                return cached;
            }
            cachedTargets.remove(tower);
        }

        // Scan-Throttle
        Long next = nextScanTime.get(tower);
        if (next != null && now < next) {
            return null;
        }
        nextScanTime.put(tower, now + SCAN_INTERVAL);

        HostileEntity found = findNearestTarget(world, tower);
        if (found != null) {
            cachedTargets.put(tower, found);
        }
        return found;
    }

    private boolean isInRange(Tower tower, HostileEntity target) {
        BlockPos towerPos = tower.getPosition();
        double range = getEffectiveRange(tower);
        return target.squaredDistanceTo(
            towerPos.getX() + 0.5, towerPos.getY() + 2.0, towerPos.getZ() + 0.5) <= range * range;
    }

    /**
     * Basis-Reichweite aus TowerType inkl. Stufen-Bonus (MG5), plus Wachturm-Bonus für Cannon-Türme in Wachturm-Nähe
     * (siehe WatchtowerManager.isWithinBuffRadius). Mutiert nicht das gemeinsame TowerType-Enum.
     */
    private double getEffectiveRange(Tower tower) {
        double base = tower.getEffectiveRange();
        if (tower.getType() != TowerType.CANNON) return base;

        WatchtowerManager watchtowerManager = ChaosMod.getWatchtowerManager();
        if (watchtowerManager != null && watchtowerManager.isWithinBuffRadius(tower.getPosition())) {
            return base + WatchtowerManager.CANNON_RANGE_BONUS;
        }
        return base;
    }

    /**
     * Visual feedback for empty tower
     */
    private void showEmptyAmmoEffect(ServerWorld world, Tower tower) {
        // Only show effect every 2 seconds to avoid spam
        if (world.getTime() % 40 != 0) return;

        BlockPos pos = tower.getPosition();

        // Gray smoke particles
        world.spawnParticles(
                ParticleTypes.SMOKE,
                pos.getX() + 0.5, pos.getY() + 5.0, pos.getZ() + 0.5,
                5, 0.3, 0.1, 0.3, 0.02
        );

        // Warning sound (clicking noise)
        world.playSound(
                null, pos,
                SoundEvents.BLOCK_DISPENSER_FAIL,
                SoundCategory.BLOCKS,
                com.chaosstream.util.SoundMix.v(0.5f), 1.5f
        );
    }

    /**
     * Find nearest hostile mob in range
     */
    private HostileEntity findNearestTarget(ServerWorld world, Tower tower) {
        BlockPos towerPos = tower.getPosition();
        double range = getEffectiveRange(tower);

        // Create search box
        Box searchBox = new Box(towerPos).expand(range);

        // Find all hostile entities in range
        List<HostileEntity> hostiles = world.getEntitiesByClass(
                HostileEntity.class,
                searchBox,
                entity -> entity.isAlive() && !entity.isRemoved()
        );

        // Find nearest
        HostileEntity nearest = null;
        double nearestDistance = Double.MAX_VALUE;

        for (HostileEntity hostile : hostiles) {
            double distance = hostile.squaredDistanceTo(
                    towerPos.getX() + 0.5,
                    towerPos.getY() + 2.0, // Aim from top of tower
                    towerPos.getZ() + 0.5
            );

            if (distance < nearestDistance && distance <= range * range) {
                nearest = hostile;
                nearestDistance = distance;
            }
        }

        return nearest;
    }

    /**
     * Puls für Support-Türme (Heiler/Rüstung): buffed Spieler + Worker-NPCs im Radius,
     * unabhängig von Monster-Zielen.
     */
    private void processSupportPulse(ServerWorld world, Tower tower) {
        TowerType type = tower.getType();
        BlockPos towerPos = tower.getPosition();
        Box auraBox = new Box(towerPos).expand(tower.getEffectiveRange());

        List<LivingEntity> allies = world.getEntitiesByClass(
                LivingEntity.class,
                auraBox,
                entity -> entity.isAlive() && (entity instanceof PlayerEntity || entity instanceof CustomWorkerEntity)
        );

        if (allies.isEmpty()) {
            return;
        }

        for (LivingEntity ally : allies) {
            if (type == TowerType.HEALER) {
                if (ally.getHealth() < ally.getMaxHealth()) {
                    ally.heal(tower.getEffectiveDamage());
                }
            } else if (type == TowerType.ARMORER) {
                ally.addStatusEffect(new StatusEffectInstance(
                        StatusEffects.RESISTANCE, tower.getEffectiveCooldown() + 20, getArmorerAmplifier(tower), false, false));
            }
        }

        spawnSupportPulseEffects(world, tower, type == TowerType.HEALER ? ParticleTypes.HEART : ParticleTypes.ENCHANTED_HIT);

        tower.consumeAmmo();
        saveDirty = true;
        tower.resetCooldown();
    }

    /**
     * Resistance-Stufe des Rüstungsturms: ab TowerLevelConfig.ARMORER_BONUS_AMPLIFIER_LEVEL +1
     */
    private int getArmorerAmplifier(Tower tower) {
        int amplifier = tower.getType().getEffectAmplifier();
        if (tower.getLevel() >= TowerLevelConfig.ARMORER_BONUS_AMPLIFIER_LEVEL) {
            amplifier++;
        }
        return amplifier;
    }

    /**
     * Visual feedback for a support tower pulse
     */
    private void spawnSupportPulseEffects(ServerWorld world, Tower tower, net.minecraft.particle.ParticleEffect particle) {
        BlockPos pos = tower.getPosition();
        world.spawnParticles(
                particle,
                pos.getX() + 0.5, pos.getY() + 4.0, pos.getZ() + 0.5,
                12, 1.0, 0.5, 1.0, 0.05
        );

        world.playSound(
                null, pos,
                SoundEvents.BLOCK_BEACON_AMBIENT,
                SoundCategory.BLOCKS,
                com.chaosstream.util.SoundMix.v(0.6f), 1.2f
        );
    }

    /**
     * Attack a target
     */
    private void attackTarget(ServerWorld world, Tower tower, HostileEntity target) {
        TowerType type = tower.getType();

        switch (type) {
            case ARCHER:
                fireArrow(world, tower, target);
                break;
            case CANNON:
                fireCannonball(world, tower, target);
                break;
        }
    }

    /** MG9: Karte "Brandtürme" setzt getroffene Gegner in Brand. */
    private static void igniteByCard(LivingEntity target) {
        int seconds = com.chaosstream.cards.CardEffects.flat(com.chaosstream.cards.CardEffect.TOWER_FIRE);
        if (seconds > 0) target.setOnFireFor(seconds);
    }

    /**
     * Fire an arrow from archer tower
     */
    private void fireArrow(ServerWorld world, Tower tower, HostileEntity target) {
        BlockPos towerPos = tower.getPosition();
        Vec3d startPos = new Vec3d(
                towerPos.getX() + 0.5,
                towerPos.getY() + 5.0, // Fire from one block above tower
                towerPos.getZ() + 0.5
        );

        // Create arrow
        ArrowEntity arrow = new ArrowEntity(world, startPos.x, startPos.y, startPos.z);
        arrow.setDamage(tower.getEffectiveDamage());
        arrow.setCritical(false);
        arrow.pickupType = ArrowEntity.PickupPermission.DISALLOWED;

        // Calculate direction to target
        Vec3d targetPos = target.getPos().add(0, target.getHeight() / 2, 0);
        Vec3d direction = targetPos.subtract(startPos).normalize();

        // Set arrow velocity
        double speed = 2.0;
        arrow.setVelocity(direction.x * speed, direction.y * speed, direction.z * speed);

        // Spawn arrow
        world.spawnEntity(arrow);
        igniteByCard(target);

        // Shooting particles (enchant + crit)
        for (int i = 0; i < 5; i++) {
            world.spawnParticles(
                    ParticleTypes.ENCHANT,
                    startPos.x,
                    startPos.y,
                    startPos.z,
                    1, 0.2, 0.2, 0.2, 0.1
            );
        }

        world.spawnParticles(
                ParticleTypes.CRIT,
                startPos.x,
                startPos.y,
                startPos.z,
                3, 0.1, 0.1, 0.1, 0.1
        );

        // Sound effect
        world.playSound(
                null,
                towerPos,
                SoundEvents.ENTITY_ARROW_SHOOT,
                SoundCategory.BLOCKS,
                com.chaosstream.util.SoundMix.v(1.0f),
                1.0f
        );
    }

    /**
     * Fire a cannonball (small fireball) from cannon tower
     */
    private void fireCannonball(ServerWorld world, Tower tower, HostileEntity target) {
        BlockPos towerPos = tower.getPosition();
        Vec3d startPos = new Vec3d(
                towerPos.getX() + 0.5,
                towerPos.getY() + 5.0, // Fire from one block above tower
                towerPos.getZ() + 0.5
        );

        // Calculate direction to target
        Vec3d targetPos = target.getPos().add(0, target.getHeight() / 2, 0);
        Vec3d direction = targetPos.subtract(startPos).normalize();

        // Create small fireball
        SmallFireballEntity fireball = new SmallFireballEntity(
                world,
                startPos.x,
                startPos.y,
                startPos.z,
                direction.x,
                direction.y,
                direction.z
        );

        // Spawn fireball
        world.spawnEntity(fireball);

        // On impact, deal damage and AoE
        // Note: SmallFireball has built-in explosion on impact
        // We'll deal direct damage via a custom system

        // Schedule damage application (after a short delay for travel time)
        world.getServer().execute(() -> {
            dealCannonDamage(world, tower, target);
        });

        // Shooting particles (smoke + flame)
        for (int i = 0; i < 8; i++) {
            world.spawnParticles(
                    ParticleTypes.SMOKE,
                    startPos.x,
                    startPos.y - 0.5,
                    startPos.z,
                    1, 0.3, 0.1, 0.3, 0.05
            );
        }

        for (int i = 0; i < 5; i++) {
            world.spawnParticles(
                    ParticleTypes.FLAME,
                    startPos.x,
                    startPos.y - 0.5,
                    startPos.z,
                    1, 0.2, 0.1, 0.2, 0.03
            );
        }

        // Sound effects
        world.playSound(
                null,
                towerPos,
                SoundEvents.ENTITY_GHAST_SHOOT,
                SoundCategory.BLOCKS,
                com.chaosstream.util.SoundMix.v(1.0f),
                0.8f
        );

        world.playSound(
                null,
                towerPos,
                SoundEvents.BLOCK_FIRE_AMBIENT,
                SoundCategory.BLOCKS,
                com.chaosstream.util.SoundMix.v(0.5f),
                1.2f
        );
    }

    /**
     * Deal cannon damage (with AoE)
     */
    private void dealCannonDamage(ServerWorld world, Tower tower, HostileEntity primaryTarget) {
        if (!primaryTarget.isAlive() || primaryTarget.isRemoved()) {
            return;
        }

        TowerType type = tower.getType();
        float damage = tower.getEffectiveDamage();

        // Damage primary target
        primaryTarget.damage(world.getDamageSources().explosion(null, null), damage);
        igniteByCard(primaryTarget);

        // AoE damage
        if (type.hasAoE()) {
            double aoeRadius = type.getAoeRadius();
            Box aoeBox = primaryTarget.getBoundingBox().expand(aoeRadius);

            List<LivingEntity> nearbyEntities = world.getEntitiesByClass(
                    LivingEntity.class,
                    aoeBox,
                    entity -> entity.isAlive() && !entity.isRemoved() && entity != primaryTarget
            );

            for (LivingEntity entity : nearbyEntities) {
                if (entity instanceof HostileEntity) {
                    entity.damage(world.getDamageSources().explosion(null, null), damage * 0.5f);
                    igniteByCard(entity);
                }
            }

            // AoE visual effect
            Vec3d targetPos = primaryTarget.getPos();
            world.spawnParticles(
                    ParticleTypes.EXPLOSION,
                    targetPos.x,
                    targetPos.y,
                    targetPos.z,
                    1, 0, 0, 0, 0
            );

            world.playSound(
                    null,
                    BlockPos.ofFloored(targetPos),
                    SoundEvents.ENTITY_GENERIC_EXPLODE,
                    SoundCategory.HOSTILE,
                    com.chaosstream.util.SoundMix.v(1.0f),
                    1.0f
            );
        }
    }
}
