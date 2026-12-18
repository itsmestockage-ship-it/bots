package me.bots;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

public final class Kits {
    public static void give(Player p, BotBrain.Kind k, Difficulty d) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        String tier = switch (d) { case HARD -> "NETHERITE"; case NORMAL -> "DIAMOND"; default -> "IRON"; };
        inv.setHelmet(new ItemStack(Material.valueOf(tier + "_HELMET")));
        inv.setChestplate(new ItemStack(Material.valueOf(tier + "_CHESTPLATE")));
        inv.setLeggings(new ItemStack(Material.valueOf(tier + "_LEGGINGS")));
        inv.setBoots(new ItemStack(Material.valueOf(tier + "_BOOTS")));
        switch (k) {
            case SWORD -> { inv.setItem(0, new ItemStack(Material.valueOf(tier + "_SWORD"))); inv.setItemInOffHand(new ItemStack(Material.SHIELD)); }
            case AXE   -> { inv.setItem(0, new ItemStack(Material.valueOf(tier + "_AXE")));   inv.setItemInOffHand(new ItemStack(Material.SHIELD)); }
            case ARCHER -> { inv.setItem(0, new ItemStack(Material.BOW)); inv.setItem(9, new ItemStack(Material.ARROW, 64)); }
            case MACE  -> { inv.setItem(0, new ItemStack(Material.MACE)); inv.setItem(1, new ItemStack(Material.WIND_CHARGE, 32)); }
        }
        if (d != Difficulty.EASY) inv.setItem(2, new ItemStack(Material.GOLDEN_APPLE, 6));
        if (d == Difficulty.HARD) inv.setItem(3, new ItemStack(Material.ENDER_PEARL, 8));
        inv.setHeldItemSlot(0);
    }
}
