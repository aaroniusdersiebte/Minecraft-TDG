#!/bin/bash

# Chaos Stream Mod - Rebalance Test Scenario
# This script sets up a Chaos 50 scenario for testing night wave balance.

COMMANDS_DIR="./chaos-commands"

# Ensure directory exists
mkdir -p "$COMMANDS_DIR"

echo "=== Chaos Stream Mod: Rebalance Test Setup ==="

# 1. Set Chaos to 50 (via add_chaos reset first)
echo '{"command":"reset_chaos"}' > "$COMMANDS_DIR/01_reset.json"
sleep 1
echo '{"command":"add_chaos", "amount":50, "source":"rebalance_test"}' > "$COMMANDS_DIR/02_set50.json"
echo "[OK] Chaos set to 50."

# 2. Spawn 5 Test Workers
echo '{"command":"spawn_worker", "viewer_name":"TestMiner", "class":"stone_miner"}' > "$COMMANDS_DIR/03_spawn1.json"
echo '{"command":"spawn_worker", "viewer_name":"TestFarmer", "class":"farmer"}' > "$COMMANDS_DIR/04_spawn2.json"
echo '{"command":"spawn_worker", "viewer_name":"TestHealer", "class":"healer"}' > "$COMMANDS_DIR/05_spawn3.json"
echo '{"command":"spawn_worker", "viewer_name":"TestGuard1", "class":"blacksmith"}' > "$COMMANDS_DIR/06_spawn4.json"
echo '{"command":"spawn_worker", "viewer_name":"TestGuard2", "class":"blacksmith"}' > "$COMMANDS_DIR/07_spawn5.json"
echo "[OK] 5 Test Workers queued."

echo ""
echo "TEST INSTRUCTIONS:"
echo "1. Log into the Minecraft server."
echo "2. Set your position as village core: /chaos setvillage"
echo "3. Wait for the workers to arrive."
echo "4. Start the night: /chaos night"
echo "5. OBSERVE:"
echo "   - Wave 1 should have 2 mobs per location."
echo "   - Cooldown between waves should be 90 seconds."
echo "   - NPCs should survive better against the nerfed Tier 2/3 mobs."
echo ""
echo "Verification complete? Type 'yes' in the Gemini CLI."
