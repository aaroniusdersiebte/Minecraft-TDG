# Specification: NPC Visuals, Door Logic, and Defensive Retreat AI

## Overview
This track aims to improve NPC visual feedback by replacing glowing effects with performance-friendly particles, fixing an inconsistency in iron door automation for players, and refining the "Flee to Safety" AI to allow for defensive combat when enemies are in close proximity.

## Functional Requirements

### 1. Shield Particle Visualization
- **Goal:** Replace the current "xray" (glowing) effect for shields/buffs with a particle effect.
- **Trigger:** Active for NPCs at night (when they have the Armor/Shield buff) or when they are currently following a player.
- **Effect:**
    - Use a performance-friendly vanilla particle (e.g., `WAX_ON` or `END_ROD`).
    - The effect should be "always visible" but not overly intense or performance-heavy.
    - Should distinguish between the "Night Shield" and "Follower" states if possible (e.g., subtle color variation or particle density).
- **Removal:** Remove the existing glowing effect (Outline/X-Ray) associated with these states to avoid visual clutter.

### 2. Player-Iron Door Automation
- **Goal:** Ensure iron doors (part of the defense wall) close automatically for players, matching the current NPC behavior.
- **Behavior:** When a player opens an iron door (or the mod opens it for them), the door should automatically close after a short delay (e.g., 2-3 seconds) once the player has passed through or moved away.
- **Scope:** Specifically targeting the doors managed by the mod's security/wall logic.

### 3. Defensive Retreat AI (Flee to Safety)
- **Goal:** Allow NPCs in the "FleeToSafety" state (HP < 30%, retreating to core) to defend themselves against nearby threats.
- **Behavior:** 
    - While the NPC is at the core healing, it should remain in a "Defensive Stance".
    - If an enemy comes within a **5-6 block radius**, the NPC should attack that enemy.
    - Once the immediate threat is gone or moves out of range, the NPC should immediately prioritize healing/staying at the core until the health threshold (70%) is reached.
- **Constraint:** This should prevent the "freeze bug" where NPCs stand passive while being attacked at the core.

## Non-Functional Requirements
- **Performance:** Particle effects must be optimized to ensure high entity counts don't lag the server/client.
- **Reliability:** Door closing logic must be robust to prevent "stuck" open doors that compromise base security.

## Acceptance Criteria
- [ ] NPCs display particles instead of glowing outlines when buffed at night or following.
- [ ] Iron doors used by the player close automatically within 3 seconds of use.
- [ ] NPCs retreating to the core will engage enemies within 6 blocks and return to healing once the enemy is dead or out of range.
- [ ] No "freeze" behavior observed during NPC retreat/healing phase.

## Out of Scope
- Adding new types of doors or complex lock systems.
- Overhauling the entire combat AI system beyond this specific defensive stance.
