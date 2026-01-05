# Plan: NPC Visuals, Door Logic, and Defensive Retreat AI

This plan covers replacing glowing effects with particles, fixing player-iron door automation, and allowing defensive combat during NPC retreats.

## Phase 1: Shield Particle Visualization
Replace the current glowing outline effects with performance-friendly particle effects for NPCs.

- [x] Task: Conductor - Create Test for Shield Particles (Verify effect triggers and glowing removal)
- [x] Task: Identify and remove existing Glowing/X-Ray logic in `FollowerManager`, `ArmorBuffSystem`, and `GlowingTeamManager`
- [x] Task: Implement particle-based visualization in `WorkerNPC` or a dedicated renderer class
    - Trigger `WAX_ON` or `END_ROD` particles when night shield or follower status is active.
- [x] Task: Add logic to distinguish between follower (e.g., golden particles/tint) and night shield (e.g., tech/magic particles)
- [x] Task: Conductor - User Manual Verification 'Phase 1: Shield Particle Visualization' (Protocol in workflow.md)

## Phase 2: Player-Iron Door Automation
Extend the `AutoOpenIronDoorGoal` logic or create a separate manager to handle automatic door closing for players.

- [x] Task: Conductor - Create Test for Player Door Automation (Verify door closes after player interaction)
- [x] Task: Create `PlayerDoorManager` or update `VillageManager` to track iron doors opened by players
- [x] Task: Implement automatic closing logic (2-3 second delay after player moves away)
    - Reuse logic from `AutoOpenIronDoorGoal.closeDistantDoors` if applicable.
- [x] Task: Ensure the logic is performance-friendly (e.g., using a proximity check or timed task)
- [x] Task: Conductor - User Manual Verification 'Phase 2: Player-Iron Door Automation' (Protocol in workflow.md)

## Phase 3: Defensive Retreat AI (Defensive Stance)
Modify `FleeToSafetyGoal` and `CombatGoals` to allow NPCs to defend themselves when near the core.

- [x] Task: Conductor - Create Test for Defensive Retreat (Verify NPC attacks within 6 blocks while at core)
- [x] Task: Update `FleeToSafetyGoal.RESTING` state to allow targeting nearby enemies (within 6 blocks)
    - Ensure `Control.MOVE` is not compromised to prevent them from leaving the core area.
- [x] Task: Update `CombatGoals` or `AttackGoal` to check if the worker is in `RESTING` flee state and limit chase distance to 6 blocks.
- [x] Task: Verify NPC returns to `RESTING` (healing) behavior immediately after the target is out of range or dead.
- [x] Task: Conductor - User Manual Verification 'Phase 3: Defensive Retreat AI' (Protocol in workflow.md)
