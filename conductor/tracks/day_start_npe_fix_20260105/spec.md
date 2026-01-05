# Specification: Day Start NPE Fix (ArmorBuffSystem)

## Overview
Fix a `NullPointerException` that occurs intermittently at the start of the in-game day. The crash happens in `ArmorBuffSystem.deactivateArmorBuffs` when it attempts to retrieve an entity from `NPCManager` using a null key.

## Functional Requirements
- **Crash Prevention:** Implement null checks in `ArmorBuffSystem.deactivateArmorBuffs` and `NPCManager.getEntity` to ensure the server does not crash if a key or entity is missing.
- **Root Cause Investigation:** Analyze how `ArmorBuffSystem` tracks buffed NPCs and why it might contain a null key or a key that `NPCManager` cannot resolve.
- **Synchronization:** Ensure that when an NPC is removed or dies, it is properly cleaned up from `ArmorBuffSystem` to prevent stale references.

## Non-Functional Requirements
- **Robustness:** The mod should fail gracefully rather than crashing the entire Minecraft server.
- **Performance:** Synchronization logic should not negatively impact server tick performance.

## Acceptance Criteria
- [ ] The server no longer crashes at day start even if NPC data is inconsistent.
- [ ] `ArmorBuffSystem` correctly identifies and ignores null or invalid NPC references.
- [ ] (Optional) The specific scenario leading to the null key is identified and fixed.

## Out of Scope
- Major refactoring of the NPC system.
- Adding new armor types or buff mechanics.
