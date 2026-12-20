package me.bots;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

public final class Kits {
    public static void give(Player p, Kind k, Gear g, Skill s) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        boolean good = s == Skill.GOOD || s == Skill.PRO;
        String weaponTier = switch (g) { case NONE -> "WOODEN"; case LEATHER -> "STONE"; case IRON -> "IRON"; case DIAMOND -> "DIAMOND"; case NETHERITE -> "NETHERITE"; };
        if (g != Gear.NONE) {
            String a = g.name();
            inv.setHelmet(armor(a + "_HELMET", good));
            inv.setChestplate(armor(a + "_CHESTPLATE", good));
            inv.setLeggings(armor(a + "_LEGGINGS", good));
            inv.setBoots(armor(a + "_BOOTS", good));
        }
        switch (k) {
            case SWORD -> inv.setItem(0, weapon(weaponTier + "_SWORD", good));
            case AXE -> inv.setItem(0, weapon(weaponTier + "_AXE", good));
            case ARCHER -> { inv.setItem(0, new ItemStack(Material.BOW)); inv.setItem(9, new ItemStack(Material.ARROW, 64)); }
            case MACE -> { inv.setItem(0, new ItemStack(Material.MACE)); inv.setItem(1, new ItemStack(Material.WIND_CHARGE, 24)); }
        }
        if (k != Kind.ARCHER && g != Gear.NONE) inv.setItemInOffHand(new ItemStack(Material.SHIELD));
        if (s != Skill.NOOB) inv.setItem(2, new ItemStack(Material.GOLDEN_APPLE, good ? 8 : 3));
        if (s.pearls) inv.setItem(3, new ItemStack(Material.ENDER_PEARL, 8));
        inv.setItem(4, new ItemStack(Material.valueOf((g == Gear.NONE ? "WOODEN" : g == Gear.NETHERITE ? "NETHERITE" : g == Gear.DIAMOND ? "DIAMOND" : "IRON") + "_PICKAXE")));
        inv.setItem(5, new ItemStack(Material.COBBLESTONE, s == Skill.NOOB ? 12 : 64));
        if (g.ordinal() >= Gear.IRON.ordinal()) inv.setItem(7, new ItemStack(Material.COOKED_BEEF, 16));
        inv.setHeldItemSlot(0);
    }
    private static ItemStack armor(String m, boolean enchant) {
        ItemStack i = new ItemStack(Material.valueOf(m));
        if (enchant) i.addUnsafeEnchantment(Enchantment.PROTECTION, 3);
        return i;
    }
    private static ItemStack weapon(String m, boolean enchant) {
        ItemStack i = new ItemStack(Material.valueOf(m));
        if (enchant) i.addUnsafeEnchantment(Enchantment.SHARPNESS, 3);
        return i;
    }
}
