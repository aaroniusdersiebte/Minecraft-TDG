# Specification: Vertical Targeting Restriction (Cave Fix)

## Overview
NPCs currently detect and target enemies through floors and ceilings, leading to them getting distracted by mobs in deep caves below the Core or their current position. This track implements a strict vertical height check to ensure NPCs only focus on threats on their current level.

## Functional Requirements
- **Global Vertical Limit:** Implement a vertical Y-axis distance check for all NPC targeting and combat logic.
- **Strict Threshold:** NPCs should only target enemies if the Y-distance between them and the target is less than or equal to **5 blocks**.
- **Core Sense Restriction:** Apply the same ±5 block vertical limit to the "Core Sense" logic. NPCs will only defend the Core from enemies that are on a similar elevation as the Core itself.
- **Line of Sight Integration:** Ensure this check works alongside existing Line of Sight (LoS) rules where applicable.

## Non-Functional Requirements
- **Performance:** Ensure the Y-distance check is performant as it will run during entity scanning/ticks.

## Acceptance Criteria
- [ ] NPCs ignore enemies in caves > 5 blocks below them.
- [ ] NPCs ignore enemies on hills > 5 blocks above them.
- [ ] NPCs ignore enemies near the Core if they are > 5 blocks above/below the Core's Y-coordinate.
- [ ] NPCs still successfully target enemies on stairs or slight slopes (within the 5-block limit).

## Out of Scope
- Modifying horizontal detection ranges.
- Changing pathfinding logic (other than preventing targeting).
