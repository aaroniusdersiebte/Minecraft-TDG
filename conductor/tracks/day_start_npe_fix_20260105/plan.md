# Plan: Day Start NPE Fix (ArmorBuffSystem)

Fixing a `NullPointerException` in `ArmorBuffSystem.deactivateArmorBuffs` that occurs intermittently at day start.

## Phase 1: Investigation & Test Reproduction [checkpoint: 2602460]
- [x] Task: Investigate `ArmorBuffSystem.java` and `NPCManager.java` to understand the data flow and tracking of buffed NPCs.
- [x] Task: Create a reproduction unit test that simulates a null key or missing NPC in `ArmorBuffSystem`.
- [x] Task: Conductor - User Manual Verification 'Phase 1: Investigation & Test Reproduction' (Protocol in workflow.md)

## Phase 2: Implementation of Defensive Fixes [checkpoint: 4d3ffaa]
- [x] Task: Implement null checks in `NPCManager.getEntity` to handle null keys gracefully.
- [x] Task: Implement safety checks in `ArmorBuffSystem.deactivateArmorBuffs` to skip processing if an NPC cannot be resolved.
- [x] Task: Verify fixes using the reproduction test created in Phase 1.
- [x] Task: Conductor - User Manual Verification 'Phase 2: Implementation of Defensive Fixes' (Protocol in workflow.md)

## Phase 3: Synchronization & Cleanup [checkpoint: 35f0ff3]
- [x] Task: Implement logic to automatically remove NPCs from `ArmorBuffSystem` when they die or are removed from `NPCManager`.
- [x] Task: Add unit tests to verify that cleanup logic works correctly and prevents stale references.
- [x] Task: Run full test suite (`./gradlew test`) to ensure no regressions.
- [x] Task: Conductor - User Manual Verification 'Phase 3: Synchronization & Cleanup' (Protocol in workflow.md)
