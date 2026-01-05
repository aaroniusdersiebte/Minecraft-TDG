# Track Plan: Rebalance Night Waves and NPC Survival

## Phase 1: Analyze and Adjust Scaling Logic [checkpoint: n/a]
- [x] Task: Analyze current scaling logic in `ChaosManager.java` and `WaveManager.java`.
- [x] Task: Reduce spawn multiplier scaling in `ChaosManager.java` (e.g., lower max multiplier or slower growth).
- [x] Task: Adjust wave frequency and mob caps in `WaveManager.java`.
- [x] Task: Conductor - User Manual Verification 'Analyze and Adjust Scaling Logic' (Protocol in workflow.md)

## Phase 2: Retune Mob Tiers and Stats
- [x] Task: Review `SpawnHandler.java` for mob tier definitions.
- [x] Task: Nerf Tier 2 and Tier 3 mob stats (HP, Armor) or delay their Chaos thresholds.
- [x] Task: Conductor - User Manual Verification 'Retune Mob Tiers and Stats' (Protocol in workflow.md)

## Phase 3: Verify and Fine-tune [checkpoint: n/a]
- [x] Task: Create a test scenario (using commands) to simulate a night wave at Chaos 50.
- [x] Task: Observe NPC performance and adjust base stats if necessary (`WorkerNPC.java`).
- [~] Task: Conductor - User Manual Verification 'Verify and Fine-tune' (Protocol in workflow.md)
