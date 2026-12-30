package com.chaosstream.npc;

import com.chaosstream.TestBootstrap;
import net.minecraft.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NpcGearTest {

    @BeforeAll
    static void bootstrap() {
        TestBootstrap.init();
    }

    @Test
    void stufenNachLevel() {
        assertEquals(0, NpcGear.tier(1));
        assertEquals(0, NpcGear.tier(4));
        assertEquals(1, NpcGear.tier(5));
        assertEquals(2, NpcGear.tier(10));
        assertEquals(4, NpcGear.tier(20));
        assertEquals(4, NpcGear.tier(99));
    }

    @Test
    void ruestungKommtStueckweise() {
        assertEquals(NpcGear.Armor.NONE, NpcGear.chest(4));
        assertEquals(NpcGear.Armor.LEATHER, NpcGear.chest(5));
        assertEquals(NpcGear.Armor.NONE, NpcGear.boots(9));
        assertEquals(NpcGear.Armor.CHAINMAIL, NpcGear.boots(10));
        assertEquals(NpcGear.Armor.NONE, NpcGear.legs(14));
        assertEquals(NpcGear.Armor.IRON, NpcGear.legs(15));
        assertEquals(NpcGear.Armor.DIAMOND, NpcGear.chest(20));
    }

    @Test
    void waffeNachKlasseUndLevel() {
        assertEquals(Items.WOODEN_SWORD, NpcGear.handItem(NPCClass.FIGHTER, 1));
        assertEquals(Items.NETHERITE_AXE, NpcGear.handItem(NPCClass.BERSERKER, 20));
        assertEquals(Items.SHIELD, NpcGear.handItem(NPCClass.GUARDIAN, 20));
    }

    @Test
    void klasseAusAnzeigename() {
        for (NPCClass c : NPCClass.values()) {
            assertEquals(c, NpcGear.byDisplayName(c.getDisplayName()));
        }
        assertNull(NpcGear.byDisplayName(""));
    }
}
