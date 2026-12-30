package com.chaosstream;

import com.chaosstream.config.BalanceConfig;
import com.chaosstream.config.BalanceRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * NBT-Flag-Item-Helper für Wachtürme, analog TowerItemHelper. Watchtower ist kein
 * TowerType (kein Angriff/Ammo), daher eigenständiger Helper statt Erweiterung von TowerItemHelper.
 */
public class WatchtowerItemHelper {
    private static final String WATCHTOWER_ITEM_KEY = "WatchtowerItem";

    /** MP8: Kosten aus chaos-balance.json ("costs.watchtower") */
    public static ItemStack[] getCosts() {
        return BalanceRegistry.itemCost(BalanceConfig.get(), "costs.watchtower");
    }

    public static ItemStack createWatchtowerItem() {
        ItemStack item = new ItemStack(Items.SPYGLASS);

        NbtCompound nbt = item.getOrCreateNbt();
        nbt.putBoolean(WATCHTOWER_ITEM_KEY, true);

        item.setCustomName(Text.literal("Wachturm Kit")
                .formatted(Formatting.GOLD, Formatting.BOLD));

        return item;
    }

    public static boolean isWatchtowerItem(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return false;
        }

        NbtCompound nbt = item.getNbt();
        return nbt != null && nbt.getBoolean(WATCHTOWER_ITEM_KEY);
    }

    public static String getCostDescription() {
        return Arrays.stream(getCosts())
                .map(cost -> cost.getCount() + "x " + cost.getItem().getName().getString())
                .collect(Collectors.joining(", "));
    }
}
