# Plan: Vertical Targeting Restriction (Cave Fix)

This plan implements a strict vertical distance check (±5 blocks) to prevent NPCs from targeting enemies in caves or on high cliffs, improving their focus on relevant threats.

## Phase 1: Research and Test Setup [complete]
- [x] Task: Identify all NPC targeting goals and the "Core Sense" implementation in the codebase.
- [x] Task: Create a unit test suite to verify vertical distance filtering for entities.
- [x] Task: Conductor - User Manual Verification 'Research and Test Setup' (Protocol in workflow.md)

## Phase 2: Implementation of Vertical Limits [complete]
- [x] Task: Implement vertical Y-axis check in the generic targeting logic for `CustomWorkerEntity`.
- [x] Task: Update the "Core Sense" logic to ignore enemies outside the ±5 block vertical range from the Core.
- [x] Task: Verify that NPCs still target enemies within the ±5 block range (e.g., on stairs).
- [x] Task: Conductor - User Manual Verification 'Implementation of Vertical Limits' (Protocol in workflow.md)

- [x] Task: Conductor - User Manual Verification 'Final Integration and Quality Gates' (Protocol in workflow.md)

## Phase 3: Final Integration and Quality Gates [complete]
- [x] Task: Run full test suite to ensure no regressions in NPC combat behavior.
