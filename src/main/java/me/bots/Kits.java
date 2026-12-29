package me.bots;

import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Builds a randomized loadout: mixed armor pieces, trims, enchants, worn gear, varied hotbars. */
public final class Kits {
    private static final String[] ARMOR = {"LEATHER", "GOLDEN", "CHAINMAIL", "IRON", "DIAMOND", "NETHERITE"};
    private static final String[] WEAPON = {"WOODEN", "STONE", "GOLDEN", "IRON", "DIAMOND", "NETHERITE"};
    private static final String[] PIECES = {"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS"};

    private static int armorBase(Gear g) { return switch (g) { case NONE -> -1; case LEATHER -> 0; case IRON -> 3; case DIAMOND -> 4; case NETHERITE -> 5; }; }
    private static int weaponBase(Gear g) { return switch (g) { case NONE -> 0; case LEATHER -> 1; case IRON -> 3; case DIAMOND -> 4; case NETHERITE -> 5; }; }

    public static void give(Player p, Kind k, Gear g, Skill s) { give(p, k, g, s, CombatStyle.CLASSIC); }
    public static void give(Player p, Kind k, Gear g, Skill s, CombatStyle style) {
        Random r = new Random();
        PlayerInventory inv = p.getInventory();
        inv.clear();
        int sk = s.ordinal();   // 0..3

        // ---- armor: every piece rolls on its own, so sets are mixed ----
        TrimMaterial tm = null; TrimPattern tp = null;
        if (r.nextDouble() < 0.30 + sk * 0.08) { tm = pick(Registry.TRIM_MATERIAL, r); tp = pick(Registry.TRIM_PATTERN, r); }
        int base = armorBase(g);
        for (int i = 0; i < 4; i++) {
            int tier;
            if (base < 0) { if (r.nextDouble() > 0.15) continue; tier = 0; }
            else {
                double x = r.nextDouble();
                if (x < 0.06 && i != 1) continue;                       // sometimes a piece is missing (never the chestplate)
                tier = base + (x < 0.55 ? 0 : x < 0.75 ? -1 : x < 0.85 ? 1 : -2 + r.nextInt(4));
                tier = Math.max(0, Math.min(5, tier));
            }
            ItemStack piece = new ItemStack(Material.valueOf(ARMOR[tier] + "_" + PIECES[i]));
            ItemMeta meta = piece.getItemMeta();
            if (meta instanceof LeatherArmorMeta lm && r.nextBoolean()) lm.setColor(Color.fromRGB(r.nextInt(0xFFFFFF)));
            if (meta instanceof ArmorMeta am && tm != null && r.nextDouble() < 0.8) am.setTrim(new ArmorTrim(tm, tp));
            if (meta instanceof Damageable dm && s != Skill.PRO) dm.setDamage((int) (piece.getType().getMaxDurability() * r.nextDouble() * 0.55));
            piece.setItemMeta(meta);
            enchantArmor(piece, i, sk, r);
            switch (i) { case 0 -> inv.setHelmet(piece); case 1 -> inv.setChestplate(piece); case 2 -> inv.setLeggings(piece); default -> inv.setBoots(piece); }
        }

        // ---- weapons: every role carries several weapon types and swaps between them in a fight ----
        int wb = weaponBase(g);
        int wt = Math.max(0, Math.min(5, wb + (r.nextDouble() < 0.7 ? 0 : r.nextBoolean() ? -1 : 1)));
        String tier = WEAPON[wt];
        boolean good = sk >= 2, wind = false;
        switch (k) {
            case SWORD -> {
                inv.setItem(0, weapon(tier + "_SWORD", sk, r));
                if (r.nextDouble() < 0.30 + sk * 0.18) inv.setItem(1, weapon(tier + "_AXE", sk, r));
                if (sk >= 3 && r.nextDouble() < 0.10) { inv.setItem(8, new ItemStack(Material.MACE)); wind = true; }
            }
            case AXE -> {
                inv.setItem(0, weapon(tier + "_AXE", sk, r));
                if (r.nextDouble() < 0.85) inv.setItem(1, weapon(tier + "_SWORD", sk, r));
                if (sk >= 3 && r.nextDouble() < 0.06) { inv.setItem(8, new ItemStack(Material.MACE)); wind = true; }
            }
            case ARCHER -> {
                ItemStack bow = new ItemStack(Material.BOW);
                if (sk >= 2 && r.nextBoolean()) bow.addUnsafeEnchantment(Enchantment.POWER, 1 + r.nextInt(4));
                inv.setItem(0, bow); inv.setItem(1, weapon(tier + "_SWORD", sk, r)); inv.setItem(9, new ItemStack(Material.ARROW, 32 + r.nextInt(33)));
            }
            case MACE -> {
                inv.setItem(0, new ItemStack(Material.MACE)); inv.setItem(1, weapon(tier + "_SWORD", sk, r));
                if (r.nextDouble() < 0.5) inv.setItem(8, weapon(tier + "_AXE", sk, r));
                wind = true;
            }
        }
        if (wind) inv.setItem(6, new ItemStack(Material.WIND_CHARGE, 8 + r.nextInt(17)));

        // ---- offhand ----
        if (k != Kind.ARCHER && g != Gear.NONE) {
            double x = r.nextDouble();
            if (x < 0.92) inv.setItemInOffHand(new ItemStack(Material.SHIELD));
            else if (sk >= 3 && g.ordinal() >= 4 && x < 0.94) inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING)); // very rare
        }

        // ---- supplies: noobs are often under-supplied, pros are stocked ----
        if (s == Skill.NOOB) { if (r.nextDouble() < 0.45) inv.setItem(2, new ItemStack(Material.GOLDEN_APPLE, 1)); } else if (s == Skill.AVERAGE) { if (r.nextDouble() < 0.85) inv.setItem(2, new ItemStack(Material.GOLDEN_APPLE, 1 + r.nextInt(2))); } else inv.setItem(2, new ItemStack(Material.GOLDEN_APPLE, 2 + r.nextInt(sk == 3 ? 5 : 3)));
        if (sk >= 2 && (s.pearls || r.nextDouble() < 0.06)) inv.setItem(3, new ItemStack(Material.ENDER_PEARL, 1 + r.nextInt(sk == 3 ? 4 : 2))); else if (sk == 1 && r.nextDouble() < 0.10) inv.setItem(3, new ItemStack(Material.ENDER_PEARL, 1));
        String[] picks = {"WOODEN", "STONE", "IRON", "DIAMOND"};
        inv.setItem(4, new ItemStack(Material.valueOf(picks[Math.min(3, Math.max(0, wt - 1 + r.nextInt(2)))] + "_PICKAXE")));
        Material[] blocks = {Material.COBBLESTONE, Material.DIRT, Material.OAK_PLANKS, Material.STONE, Material.NETHERRACK};
        inv.setItem(5, new ItemStack(blocks[r.nextInt(blocks.length)], s == Skill.NOOB ? 8 + r.nextInt(16) : 32 + r.nextInt(33)));
        Material[] foods = {Material.COOKED_BEEF, Material.COOKED_PORKCHOP, Material.BREAD, Material.COOKED_CHICKEN, Material.COOKED_MUTTON};
        if (r.nextDouble() < 0.85) inv.setItem(7, new ItemStack(foods[r.nextInt(foods.length)], 8 + r.nextInt(17)));
        if (sk <= 1 && r.nextDouble() < 0.45) {   // weaker players carry cobwebs to throw down when chased
            int ws = inv.getItem(3) == null ? 3 : inv.getItem(6) == null ? 6 : inv.getItem(8) == null ? 8 : -1;
            if (ws >= 0) inv.setItem(ws, new ItemStack(Material.COBWEB, 6 + r.nextInt(11)));
        }
        if (sk >= 1 && inv.getItem(8) == null && r.nextDouble() < (sk >= 2 ? 0.85 : 0.35)) inv.setItem(8, new ItemStack(Material.WATER_BUCKET));

        // ---- potions (kept in the inventory; bots pull them into the hotbar when they need them)
        int ps = 18;
        if (sk >= 2) {
            inv.setItem(ps++, pot(PotionType.FIRE_RESISTANCE));
            inv.setItem(ps++, pot(sk == 3 ? PotionType.STRONG_SWIFTNESS : PotionType.SWIFTNESS));
            inv.setItem(ps++, pot(sk == 3 ? PotionType.STRONG_STRENGTH : PotionType.STRENGTH));
            int heals = sk == 3 ? 2 + r.nextInt(3) : 1 + r.nextInt(2);
            for (int i = 0; i < heals; i++) inv.setItem(ps++, pot(sk == 3 ? PotionType.STRONG_HEALING : PotionType.HEALING));
        }
        if (r.nextDouble() < 0.25 + sk * 0.10) inv.setItem(ps++, pot(PotionType.INVISIBILITY));
        if (sk <= 1 && r.nextDouble() < 0.25) inv.setItem(ps++, pot(PotionType.SWIFTNESS));

        // ---- modern combat style loadouts (based on real cart/elytra-mace/xbow kit patterns) ----
        if (style != null) {
            if (style.isMace()) {
                inv.setItem(0, new ItemStack(Material.MACE));
                putFirstFree(inv, new ItemStack(Material.WIND_CHARGE, 16 + r.nextInt(24)));
                if (inv.getItemInOffHand() == null || inv.getItemInOffHand().getType().isAir()) inv.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            }
            if (style == CombatStyle.CART_PVP) {
                ItemStack bow = new ItemStack(Material.BOW);
                bow.addUnsafeEnchantment(Enchantment.FLAME, 1);
                if (sk >= 2) bow.addUnsafeEnchantment(Enchantment.POWER, sk >= 3 ? 3 : 2);
                bow.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
                putFirstFree(inv, bow);
                putFirstFree(inv, new ItemStack(Material.ARROW, 32));
                putFirstFree(inv, new ItemStack(Material.RAIL, 24));
                putFirstFree(inv, new ItemStack(Material.TNT_MINECART, 4 + r.nextInt(3)));
                putFirstFree(inv, new ItemStack(Material.WATER_BUCKET));
                putFirstFree(inv, new ItemStack(Material.COBWEB, 4 + r.nextInt(4)));
            }
            if (style == CombatStyle.XBOW_CART) {
                ItemStack xbow = new ItemStack(Material.CROSSBOW);
                if (sk >= 1) xbow.addUnsafeEnchantment(Enchantment.QUICK_CHARGE, 1 + Math.min(2, sk - 1));
                xbow.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
                putFirstFree(inv, xbow);
                putFirstFree(inv, new ItemStack(Material.ARROW, 48));
                putFirstFree(inv, new ItemStack(Material.RAIL, 24));
                putFirstFree(inv, new ItemStack(Material.TNT_MINECART, 3 + r.nextInt(3)));
                putFirstFree(inv, new ItemStack(Material.FLINT_AND_STEEL));
                putFirstFree(inv, new ItemStack(Material.WATER_BUCKET));
            }
            if (style == CombatStyle.INSTA_CART) {
                ItemStack bow = new ItemStack(Material.BOW);
                bow.addUnsafeEnchantment(Enchantment.FLAME, 1);
                bow.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
                putFirstFree(inv, bow);
                putFirstFree(inv, new ItemStack(Material.ARROW, 32));
                putFirstFree(inv, new ItemStack(Material.RAIL, 32));
                putFirstFree(inv, new ItemStack(Material.TNT_MINECART, 3 + r.nextInt(2)));
                putFirstFree(inv, new ItemStack(Material.WIND_CHARGE, 8 + r.nextInt(8)));
                putFirstFree(inv, new ItemStack(Material.WATER_BUCKET));
            }
            if (style.isTrapper()) {
                putFirstFree(inv, new ItemStack(Material.COBBLESTONE, 32 + r.nextInt(32)));
                putFirstFree(inv, new ItemStack(Material.COBWEB, 8 + r.nextInt(8)));
                putFirstFree(inv, new ItemStack(Material.STONE_PRESSURE_PLATE, 2));
                putFirstFree(inv, new ItemStack(Material.LEVER, 2));
                putFirstFree(inv, new ItemStack(Material.OAK_FENCE, 4));
            }
            if (style.usesElytra()) {
                putFirstFree(inv, new ItemStack(Material.WIND_CHARGE, 24 + r.nextInt(24)));
                putFirstFree(inv, new ItemStack(Material.FIREWORK_ROCKET, 16));
            }
        }
        inv.setHeldItemSlot(0);
    }

    /** Puts an item in the first free hotbar/inventory slot (used for style-specific gear). */
    private static void putFirstFree(PlayerInventory inv, ItemStack item) {
        int[] slots = {2, 3, 6, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 0, 1, 4, 5, 7};
        for (int s : slots) {
            ItemStack cur = inv.getItem(s);
            if (cur == null || cur.getType() == Material.AIR) { inv.setItem(s, item); return; }
        }
        inv.setItem(8, item);
    }

    /** Gives elytra gear for launch/glide styles. Elytra is kept in inventory (not worn all the time) so bots swap chestplate <-> elytra. */
    public static void giveElytraGear(Player p, boolean enabled) {
        if (!enabled) return;
        PlayerInventory inv = p.getInventory();
        boolean hasElytra = false;
        for (ItemStack s : inv.getContents()) if (s != null && s.getType() == Material.ELYTRA) { hasElytra = true; break; }
        if (!hasElytra) {
            ItemStack elytra = new ItemStack(Material.ELYTRA);
            elytra.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
            putFirstFree(inv, elytra);
        }
        int charges = 0;
        for (ItemStack s : inv.getContents()) if (s != null && s.getType() == Material.WIND_CHARGE) charges += s.getAmount();
        if (charges < 8) putFirstFree(inv, new ItemStack(Material.WIND_CHARGE, 16 - Math.min(8, charges)));
    }

    static ItemStack pot(PotionType t) {
        ItemStack s = new ItemStack(Material.SPLASH_POTION);
        PotionMeta pm = (PotionMeta) s.getItemMeta();
        pm.setBasePotionType(t);
        s.setItemMeta(pm);
        return s;
    }

    private static void enchantArmor(ItemStack i, int slot, int sk, Random r) {
        if (sk == 0 && r.nextDouble() < 0.7) return;
        int lvl = Math.max(1, Math.min(4, sk + 1 + r.nextInt(2) - (sk == 0 ? 1 : 0)));
        double x = r.nextDouble();
        Enchantment e = x < 0.70 ? Enchantment.PROTECTION : x < 0.80 ? Enchantment.BLAST_PROTECTION : x < 0.90 ? Enchantment.PROJECTILE_PROTECTION : Enchantment.FIRE_PROTECTION;
        i.addUnsafeEnchantment(e, lvl);
        if (sk >= 1 && r.nextBoolean()) i.addUnsafeEnchantment(Enchantment.UNBREAKING, 1 + r.nextInt(3));
        if (slot == 3 && sk >= 1 && r.nextBoolean()) i.addUnsafeEnchantment(Enchantment.FEATHER_FALLING, 1 + r.nextInt(4));
    }
    private static ItemStack weapon(String mat, int sk, Random r) {
        ItemStack i = new ItemStack(Material.valueOf(mat));
        if (sk >= 1 && r.nextDouble() < 0.4 + sk * 0.2) i.addUnsafeEnchantment(Enchantment.SHARPNESS, Math.max(1, sk + r.nextInt(2)));
        if (sk >= 2 && mat.endsWith("_SWORD") && r.nextDouble() < 0.25) i.addUnsafeEnchantment(Enchantment.FIRE_ASPECT, 1);
        if (sk >= 2 && r.nextDouble() < 0.5) i.addUnsafeEnchantment(Enchantment.UNBREAKING, 1 + r.nextInt(3));
        return i;
    }
    private static <T extends org.bukkit.Keyed> T pick(Registry<T> reg, Random r) {
        List<T> l = new ArrayList<>();
        reg.forEach(l::add);
        return l.get(r.nextInt(l.size()));
    }

    /** Copies a real player's armor, hotbar and offhand onto a bot. */
    public static void cloneFrom(Player src, Player bot) {
        PlayerInventory a = src.getInventory(), b = bot.getInventory();
        b.clear();
        b.setArmorContents(clone(a.getArmorContents()));
        for (int i = 0; i < 36; i++) { ItemStack it = a.getItem(i); if (it != null) b.setItem(i, it.clone()); }
        b.setItemInOffHand(a.getItemInOffHand().clone());
        b.setHeldItemSlot(0);
    }
    private static ItemStack[] clone(ItemStack[] in) {
        ItemStack[] out = new ItemStack[in.length];
        for (int i = 0; i < in.length; i++) out[i] = in[i] == null ? null : in[i].clone();
        return out;
    }
    public static Kind inferKind(Player src) {
        String n = src.getInventory().getItemInMainHand().getType().name();
        return n.contains("AXE") && !n.contains("PICKAXE") ? Kind.AXE : n.equals("MACE") ? Kind.MACE : n.contains("BOW") ? Kind.ARCHER : Kind.SWORD;
    }

    public static Kind inferKindFromHotbar(Player p) {
        for (int i = 0; i < 9; i++) {
            ItemStack it = p.getInventory().getItem(i);
            if (it == null) continue;
            String n = it.getType().name();
            if (n.equals("MACE")) return Kind.MACE;
            if (n.endsWith("_SWORD")) return Kind.SWORD;
            if (n.endsWith("_AXE")) return Kind.AXE;
            if (n.endsWith("BOW")) return Kind.ARCHER;
        }
        return Kind.SWORD;
    }
}


