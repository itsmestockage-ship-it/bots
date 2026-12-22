package me.bots;

import net.minecraft.world.InteractionHand;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** Simplified crafting: turns logs into planks and sticks, and makes missing wooden tools. */
final class Crafter {
    static int count(PlayerInventory inv, Tag<Material> tag) {
        int n = 0;
        for (ItemStack s : inv.getContents()) if (s != null && tag.isTagged(s.getType())) n += s.getAmount();
        return n;
    }
    static int count(PlayerInventory inv, Material m) {
        int n = 0;
        for (ItemStack s : inv.getContents()) if (s != null && s.getType() == m) n += s.getAmount();
        return n;
    }
    static int wood(Player me) { return count(me.getInventory(), Tag.LOGS) + count(me.getInventory(), Tag.PLANKS); }

    private static boolean has(PlayerInventory inv, String suffix) {
        for (ItemStack s : inv.getContents()) if (s != null && s.getType().name().endsWith(suffix)) return true;
        return false;
    }
    private static boolean take(PlayerInventory inv, Tag<Material> tag, int n) {
        if (count(inv, tag) < n) return false;
        int left = n;
        for (ItemStack s : inv.getContents()) {
            if (s == null || !tag.isTagged(s.getType()) || left <= 0) continue;
            int rm = Math.min(left, s.getAmount()); s.setAmount(s.getAmount() - rm); left -= rm;
        }
        return true;
    }

    /** Crafts whatever the bot is missing. Returns true if it made something. */
    static boolean craft(BotPlayer bot) {
        Player me = bot.getBukkitEntity();
        PlayerInventory inv = me.getInventory();
        boolean made = false;
        // logs -> planks (keep it from hoarding too many)
        for (ItemStack s : inv.getContents()) {
            if (s != null && Tag.LOGS.isTagged(s.getType()) && s.getAmount() > 0) {
                Material plank;
                try { plank = Material.valueOf(s.getType().name().replace("_LOG", "_PLANKS").replace("_STEM", "_PLANKS").replace("_HYPHAE", "_PLANKS")); }
                catch (IllegalArgumentException e) { plank = Material.OAK_PLANKS; }
                if (!Tag.PLANKS.isTagged(plank)) plank = Material.OAK_PLANKS;
                int amt = s.getAmount(); s.setAmount(0);
                inv.addItem(new ItemStack(plank, amt * 4));
                made = true;
            }
        }
        if (count(inv, Material.STICK) < 4 && take(inv, Tag.PLANKS, 2)) { inv.addItem(new ItemStack(Material.STICK, 4)); made = true; }
        if (!has(inv, "_AXE") && count(inv, Material.STICK) >= 2 && take(inv, Tag.PLANKS, 3)) { inv.removeItem(new ItemStack(Material.STICK, 2)); inv.addItem(new ItemStack(Material.WOODEN_AXE)); made = true; }
        if (!has(inv, "_PICKAXE") && count(inv, Material.STICK) >= 2 && take(inv, Tag.PLANKS, 3)) { inv.removeItem(new ItemStack(Material.STICK, 2)); inv.addItem(new ItemStack(Material.WOODEN_PICKAXE)); made = true; }
        if (!has(inv, "_SWORD") && !has(inv, "_AXE") && count(inv, Material.STICK) >= 1 && take(inv, Tag.PLANKS, 2)) { inv.removeItem(new ItemStack(Material.STICK, 1)); inv.addItem(new ItemStack(Material.WOODEN_SWORD)); made = true; }
        if (made) {
            bot.swing(InteractionHand.MAIN_HAND);
            me.getWorld().playSound(me.getLocation(), Sound.BLOCK_WOOD_PLACE, 1f, 1.2f);
        }
        return made;
    }
}
