# Track Specification: Rebalance Night Waves and NPC Survival

## Goal
The primary goal is to make the night waves fairer and more manageable for the player and their NPCs. Currently, the waves are too difficult, leading to immediate NPC elimination. We need to adjust the difficulty scaling, spawn rates, and mob stats to provide a challenging but survivable experience.

## Context
- **Current State:** Night waves spawn too many and too powerful mobs, overwhelming defenses instantly.
- **Desired State:** Night waves scale more gradually. Mobs are powerful but manageable with strategic NPC placement and tower defense. NPCs have a fair chance of survival if supported.

## Requirements

### 1. Adjust Chaos Scaling and Spawn Rates
- **Problem:** The number of mobs and their tier scales too aggressively with Chaos Level.
- **Solution:**
    - Reduce the base spawn multiplier or flatten the scaling curve in `ChaosManager`.
    - Increase the `SPAWN_CHECK_INTERVAL` or `waveDelay` in `WaveManager` to give players more breathing room between spawns.
    - Cap the maximum number of mobs per wave at lower Chaos levels.

### 2. Retune Mob Tiers
- **Problem:** High-tier mobs (Tier 3-5) might be appearing too early or have stats that are too high for the current NPC power level.
- **Solution:**
    - Review `SpawnHandler` or `WaveManager` logic for mob tier selection.
    - Delay the introduction of Diamond/Netherite armored mobs to higher Chaos levels.
    - Reduce the attribute modifiers (Damage, HP) for Tier 2 and Tier 3 mobs.

### 3. Buff NPC Survivability (Optional/Secondary)
- **Problem:** NPCs might be too fragile.
- **Solution:**
    - Slightly increase base HP or armor for Worker NPCs in `WorkerNPC` or `StatContainer`.
    - Ensure `DefenseGoals` or `FleeGoals` are triggering correctly (already partly implemented, but verify effectiveness).

### 4. Improve Wave Feedback
- **Problem:** Players might get overwhelmed without enough warning.
- **Solution:**
    - Ensure the "Warning Phase" sound and title are clear and provide enough lead time.

## Verification Plan
- **Manual Testing:**
    - Set Chaos Level to 0, 50, 100, 200 via commands.
    - Trigger night.
    - Observe spawn counts and mob types.
    - Verify that a team of ~5-10 NPCs can survive a Tier 1/2 wave with player help.
