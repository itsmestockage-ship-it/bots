package me.bots;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.File;
import java.util.*;

/** Built-in kits plus kits you save from your own inventory. Slots: 0-35 inventory, 36 boots, 37 legs, 38 chest, 39 helmet, 40 offhand. */
public final class KitStore {
    private static final Map<String, Map<Integer, ItemStack>> BUILTIN = new LinkedHashMap<>();

    private static ItemStack it(Material m, int n, Object... ench) {
        ItemStack s = new ItemStack(m, n);
        for (int i = 0; i + 1 < ench.length; i += 2) s.addUnsafeEnchantment((Enchantment) ench[i], (Integer) ench[i + 1]);
        return s;
    }
    private static void armor(Map<Integer, ItemStack> k, String tier, int prot) {
        k.put(39, it(Material.valueOf(tier + "_HELMET"), 1, Enchantment.PROTECTION, prot, Enchantment.UNBREAKING, 3));
        k.put(38, it(Material.valueOf(tier + "_CHESTPLATE"), 1, Enchantment.PROTECTION, prot, Enchantment.UNBREAKING, 3));
        k.put(37, it(Material.valueOf(tier + "_LEGGINGS"), 1, Enchantment.PROTECTION, prot, Enchantment.UNBREAKING, 3));
        k.put(36, it(Material.valueOf(tier + "_BOOTS"), 1, Enchantment.PROTECTION, prot, Enchantment.UNBREAKING, 3, Enchantment.FEATHER_FALLING, 4));
    }
    private static void add(String name, Map<Integer, ItemStack> k) { BUILTIN.put(name, k); }

    static {
        // ---- Existing/simple kits ----
        Map<Integer, ItemStack> k = new HashMap<>();
        armor(k, "DIAMOND", 3);
        k.put(0, it(Material.DIAMOND_SWORD, 1, Enchantment.SHARPNESS, 3)); k.put(1, it(Material.BOW, 1, Enchantment.POWER, 3));
        k.put(2, it(Material.GOLDEN_APPLE, 12)); k.put(3, it(Material.COOKED_BEEF, 32)); k.put(4, it(Material.LAVA_BUCKET, 1));
        k.put(5, it(Material.WATER_BUCKET, 1)); k.put(6, it(Material.COBBLESTONE, 64)); k.put(7, it(Material.DIAMOND_PICKAXE, 1, Enchantment.EFFICIENCY, 2));
        k.put(8, it(Material.DIAMOND_AXE, 1)); k.put(9, it(Material.ARROW, 64)); k.put(10, it(Material.OAK_PLANKS, 64)); k.put(11, it(Material.WATER_BUCKET, 1));
        k.put(12, it(Material.FISHING_ROD, 1)); k.put(13, it(Material.CRAFTING_TABLE, 1)); k.put(40, it(Material.SHIELD, 1));
        add("uhc", k);

        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5)); k.put(1, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5));
        k.put(2, it(Material.GOLDEN_APPLE, 16)); k.put(3, it(Material.ENDER_PEARL, 16)); k.put(4, it(Material.NETHERITE_PICKAXE, 1)); k.put(5, it(Material.COBBLESTONE, 64));
        k.put(6, it(Material.COBWEB, 16)); k.put(7, it(Material.COOKED_BEEF, 32)); k.put(8, it(Material.WATER_BUCKET, 1)); k.put(40, it(Material.SHIELD, 1));
        add("sword-shield", k);

        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5)); k.put(1, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5));
        k.put(2, it(Material.GOLDEN_APPLE, 12)); k.put(3, it(Material.ENDER_PEARL, 8)); k.put(4, it(Material.NETHERITE_PICKAXE, 1)); k.put(5, it(Material.COBBLESTONE, 64));
        k.put(7, it(Material.COOKED_BEEF, 32)); k.put(40, it(Material.SHIELD, 1));
        add("axe-rush", k);

        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.MACE, 1, Enchantment.DENSITY, 5, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1)); k.put(1, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5));
        k.put(2, it(Material.GOLDEN_APPLE, 12)); k.put(3, it(Material.ENDER_PEARL, 8)); k.put(4, it(Material.NETHERITE_PICKAXE, 1)); k.put(5, it(Material.COBBLESTONE, 64)); k.put(6, it(Material.WIND_CHARGE, 64));
        k.put(7, it(Material.COOKED_BEEF, 32)); k.put(8, it(Material.WATER_BUCKET, 1));
        add("mace-smasher", k);

        k = new HashMap<>(); armor(k, "IRON", 2);
        k.put(0, it(Material.BOW, 1, Enchantment.POWER, 5)); k.put(1, it(Material.IRON_SWORD, 1)); k.put(2, it(Material.GOLDEN_APPLE, 6)); k.put(4, it(Material.IRON_PICKAXE, 1));
        k.put(5, it(Material.COBBLESTONE, 64)); k.put(7, it(Material.COOKED_BEEF, 24)); k.put(9, it(Material.ARROW, 64)); k.put(10, it(Material.ARROW, 64));
        add("archer", k);

        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.DIAMOND_SWORD, 1, Enchantment.SHARPNESS, 3)); k.put(2, it(Material.GOLDEN_APPLE, 20)); k.put(4, it(Material.DIAMOND_PICKAXE, 1));
        k.put(5, it(Material.COBBLESTONE, 64)); k.put(7, it(Material.COOKED_BEEF, 32)); k.put(40, it(Material.SHIELD, 1));
        add("tank", k);

        k = new HashMap<>(); armor(k, "IRON", 0);
        k.put(0, it(Material.IRON_SWORD, 1)); k.put(2, it(Material.GOLDEN_APPLE, 3)); k.put(4, it(Material.IRON_PICKAXE, 1)); k.put(5, it(Material.COBBLESTONE, 32));
        k.put(7, it(Material.COOKED_BEEF, 16)); k.put(40, it(Material.SHIELD, 1));
        add("starter", k);

        k = new HashMap<>(); armor(k, "LEATHER", 0);
        k.put(0, it(Material.WOODEN_SWORD, 1)); k.put(4, it(Material.WOODEN_PICKAXE, 1)); k.put(7, it(Material.BREAD, 8));
        add("noob", k);

        // ---- PvPHQ / MCPvP style kits (1.21.4 compatible names) ----
        // Sword: clean duel kit.
        k = new HashMap<>(); armor(k, "DIAMOND", 4);
        k.put(0, it(Material.DIAMOND_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.FIRE_ASPECT, 2));
        k.put(1, it(Material.ENDER_PEARL, 16));
        k.put(2, it(Material.GOLDEN_APPLE, 8));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        add("sword", k);

        // Axe: axe+shield duel.
        k = new HashMap<>(); armor(k, "DIAMOND", 4);
        k.put(0, it(Material.DIAMOND_AXE, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(1, it(Material.DIAMOND_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(2, it(Material.GOLDEN_APPLE, 8));
        k.put(3, it(Material.ENDER_PEARL, 8));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        k.put(40, it(Material.SHIELD, 1));
        add("axe", k);

        // Netherite Pot (nethpot): common pot layout.
        k = new HashMap<>(); armor(k, "NETHERITE", 1);
        k.put(0, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.FIRE_ASPECT, 2));
        k.put(1, it(Material.ENDER_PEARL, 16));
        k.put(2, it(Material.GOLDEN_APPLE, 8));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.POTION, 1)); // placeholder replaced below? keep normal; pots below
        add("nethpot", k);

        // Diamond Pot.
        k = new HashMap<>(); armor(k, "DIAMOND", 1);
        k.put(0, it(Material.DIAMOND_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.FIRE_ASPECT, 2));
        k.put(1, it(Material.ENDER_PEARL, 16));
        k.put(2, it(Material.GOLDEN_APPLE, 8));
        k.put(7, it(Material.COOKED_BEEF, 64));
        add("diamondpot", k);

        // SMP (netherite SMP style).
        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.FIRE_ASPECT, 2));
        k.put(1, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.EFFICIENCY, 5));
        k.put(2, it(Material.GOLDEN_APPLE, 16));
        k.put(3, it(Material.ENDER_PEARL, 16));
        k.put(4, it(Material.COBWEB, 16));
        k.put(5, it(Material.EXPERIENCE_BOTTLE, 64));
        k.put(6, it(Material.NETHERITE_PICKAXE, 1, Enchantment.EFFICIENCY, 5, Enchantment.UNBREAKING, 3));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        k.put(40, it(Material.TOTEM_OF_UNDYING, 1));
        add("smp", k);

        // Diamond SMP.
        k = new HashMap<>(); armor(k, "DIAMOND", 4);
        k.put(0, it(Material.DIAMOND_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.FIRE_ASPECT, 2));
        k.put(1, it(Material.DIAMOND_AXE, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(2, it(Material.GOLDEN_APPLE, 16));
        k.put(3, it(Material.ENDER_PEARL, 16));
        k.put(4, it(Material.COBWEB, 8));
        k.put(5, it(Material.EXPERIENCE_BOTTLE, 64));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        k.put(40, it(Material.SHIELD, 1));
        add("diamondsmp", k);

        // Cart PvP kit.
        k = new HashMap<>(); armor(k, "NETHERITE", 2);
        k.put(36, it(Material.NETHERITE_BOOTS, 1, Enchantment.PROTECTION, 2, Enchantment.BLAST_PROTECTION, 4, Enchantment.UNBREAKING, 3, Enchantment.FEATHER_FALLING, 4));
        k.put(0, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(1, it(Material.BOW, 1, Enchantment.FLAME, 1, Enchantment.POWER, 4, Enchantment.UNBREAKING, 3, Enchantment.INFINITY, 1));
        k.put(2, it(Material.CROSSBOW, 1, Enchantment.QUICK_CHARGE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        k.put(3, it(Material.GOLDEN_APPLE, 16));
        k.put(4, it(Material.ENDER_PEARL, 16));
        k.put(5, it(Material.RAIL, 64));
        k.put(6, it(Material.TNT_MINECART, 16));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        k.put(9, it(Material.ARROW, 1));
        k.put(10, it(Material.FLINT_AND_STEEL, 1));
        k.put(11, it(Material.COBWEB, 16));
        k.put(40, it(Material.TOTEM_OF_UNDYING, 1));
        add("cart", k);

        // Crystal PvP kit.
        k = new HashMap<>(); armor(k, "NETHERITE", 2);
        k.put(36, it(Material.NETHERITE_BOOTS, 1, Enchantment.PROTECTION, 2, Enchantment.BLAST_PROTECTION, 4, Enchantment.UNBREAKING, 3));
        k.put(37, it(Material.NETHERITE_LEGGINGS, 1, Enchantment.PROTECTION, 2, Enchantment.BLAST_PROTECTION, 4, Enchantment.UNBREAKING, 3));
        k.put(0, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(1, it(Material.END_CRYSTAL, 64));
        k.put(2, it(Material.OBSIDIAN, 64));
        k.put(3, it(Material.RESPAWN_ANCHOR, 64));
        k.put(4, it(Material.GLOWSTONE, 64));
        k.put(5, it(Material.ENDER_PEARL, 16));
        k.put(6, it(Material.GOLDEN_APPLE, 64));
        k.put(7, it(Material.EXPERIENCE_BOTTLE, 64));
        k.put(8, it(Material.TOTEM_OF_UNDYING, 1));
        k.put(40, it(Material.TOTEM_OF_UNDYING, 1));
        add("crystal", k);

        // Mace PvP (PvPHQ/mace meta, no elytra forced).
        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.MACE, 1, Enchantment.DENSITY, 5, Enchantment.BREACH, 4, Enchantment.WIND_BURST, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        k.put(1, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(2, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(3, it(Material.ENDER_PEARL, 16));
        k.put(4, it(Material.WIND_CHARGE, 64));
        k.put(5, it(Material.GOLDEN_APPLE, 16));
        k.put(6, it(Material.WATER_BUCKET, 1));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.ENDER_PEARL, 16));
        k.put(40, it(Material.TOTEM_OF_UNDYING, 1));
        add("mace", k);

        // Elytra mace (separate kit name for /givekit).
        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(38, it(Material.ELYTRA, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        k.put(0, it(Material.MACE, 1, Enchantment.DENSITY, 5, Enchantment.BREACH, 4, Enchantment.WIND_BURST, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        k.put(1, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3));
        k.put(2, it(Material.FIREWORK_ROCKET, 64));
        k.put(3, it(Material.WIND_CHARGE, 64));
        k.put(4, it(Material.ENDER_PEARL, 16));
        k.put(5, it(Material.GOLDEN_APPLE, 16));
        k.put(6, it(Material.NETHERITE_CHESTPLATE, 1, Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3)); // swap armor
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        k.put(40, it(Material.TOTEM_OF_UNDYING, 1));
        add("elytramace", k);

        // Unstable SMP style (stacked but not absurdly impossible).
        k = new HashMap<>(); armor(k, "NETHERITE", 4);
        k.put(0, it(Material.NETHERITE_SWORD, 1, Enchantment.SHARPNESS, 5, Enchantment.UNBREAKING, 3, Enchantment.FIRE_ASPECT, 2, Enchantment.LOOTING, 3));
        k.put(1, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5, Enchantment.EFFICIENCY, 5, Enchantment.UNBREAKING, 3));
        k.put(2, it(Material.MACE, 1, Enchantment.DENSITY, 5, Enchantment.UNBREAKING, 3));
        k.put(3, it(Material.ENDER_PEARL, 16));
        k.put(4, it(Material.GOLDEN_APPLE, 32));
        k.put(5, it(Material.WIND_CHARGE, 64));
        k.put(6, it(Material.EXPERIENCE_BOTTLE, 64));
        k.put(7, it(Material.COOKED_BEEF, 64));
        k.put(8, it(Material.WATER_BUCKET, 1));
        k.put(9, it(Material.COBWEB, 16));
        k.put(10, it(Material.OBSIDIAN, 64));
        k.put(11, it(Material.END_CRYSTAL, 16));
        k.put(40, it(Material.TOTEM_OF_UNDYING, 1));
        add("unstable", k);
    }

    static {
        // Add common potions to existing combat kits.
        for (String n : new String[]{"sword-shield", "axe-rush", "mace-smasher", "tank"}) {
            Map<Integer, ItemStack> k = BUILTIN.get(n);
            if (k == null) continue;
            k.put(18, Kits.pot(org.bukkit.potion.PotionType.FIRE_RESISTANCE)); k.put(19, Kits.pot(org.bukkit.potion.PotionType.STRONG_SWIFTNESS));
            k.put(20, Kits.pot(org.bukkit.potion.PotionType.STRONG_STRENGTH)); k.put(21, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(22, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING)); k.put(23, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(24, Kits.pot(org.bukkit.potion.PotionType.INVISIBILITY));
        }
        // PvPHQ/MCPvP style pot kits.
        fillPotKit("nethpot");
        fillPotKit("diamondpot");
        // SMP/unstable buff+heal pots.
        for (String n : new String[]{"smp", "diamondsmp", "unstable", "mace"}) {
            Map<Integer, ItemStack> k = BUILTIN.get(n);
            if (k == null) continue;
            k.put(27, Kits.pot(org.bukkit.potion.PotionType.STRONG_STRENGTH));
            k.put(28, Kits.pot(org.bukkit.potion.PotionType.STRONG_SWIFTNESS));
            k.put(29, Kits.pot(org.bukkit.potion.PotionType.FIRE_RESISTANCE));
            k.put(30, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(31, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(32, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(33, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
        }
    }

    private static void fillPotKit(String name) {
        Map<Integer, ItemStack> k = BUILTIN.get(name);
        if (k == null) return;
        // Common pot PvP hotbar/inventory: speed+str+fire res+many instant health.
        k.put(9, Kits.pot(org.bukkit.potion.PotionType.STRONG_SWIFTNESS));
        k.put(10, Kits.pot(org.bukkit.potion.PotionType.STRONG_STRENGTH));
        k.put(11, Kits.pot(org.bukkit.potion.PotionType.FIRE_RESISTANCE));
        int slot = 18;
        for (int i = 0; i < 18 && slot < 36; i++) {
            if (k.containsKey(slot)) { slot++; i--; continue; }
            k.put(slot++, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
        }
        k.put(8, it(Material.ENDER_PEARL, 16));
        k.put(7, it(Material.COOKED_BEEF, 64));
    }

    private static File dir() { File d = new File(Bots.I.getDataFolder(), "kits"); d.mkdirs(); return d; }
    public static String clean(String n) { return n.toLowerCase().replaceAll("[^a-z0-9_-]", ""); }
    public static boolean isBuiltin(String n) { return BUILTIN.containsKey(n.toLowerCase()); }

    public static List<String> names() {
        List<String> out = new ArrayList<>(BUILTIN.keySet());
        String[] f = dir().list();
        if (f != null) { Arrays.sort(f); for (String s : f) if (s.endsWith(".yml")) { String n = s.substring(0, s.length() - 4); if (!out.contains(n)) out.add(n); } }
        return out;
    }

    public static Map<Integer, ItemStack> get(String name) {
        name = clean(name);
        if (BUILTIN.containsKey(name)) return BUILTIN.get(name);
        File f = new File(dir(), name + ".yml");
        if (!f.exists()) return null;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        ConfigurationSection sec = y.getConfigurationSection("items");
        Map<Integer, ItemStack> out = new HashMap<>();
        if (sec != null) for (String key : sec.getKeys(false)) { ItemStack s = sec.getItemStack(key); if (s != null) out.put(Integer.parseInt(key), s); }
        return out;
    }

    public static boolean save(String name, Player from) {
        name = clean(name);
        if (name.isEmpty() || isBuiltin(name)) return false;
        YamlConfiguration y = new YamlConfiguration();
        PlayerInventory inv = from.getInventory();
        for (int i = 0; i <= 40; i++) { ItemStack s = inv.getItem(i); if (s != null && s.getType() != Material.AIR) y.set("items." + i, s); }
        try { y.save(new File(dir(), name + ".yml")); return true; } catch (Exception e) { return false; }
    }
    public static boolean delete(String name) {
        name = clean(name);
        if (isBuiltin(name)) return false;
        return new File(dir(), name + ".yml").delete();
    }

    public static void apply(Player p, Map<Integer, ItemStack> kit) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        for (Map.Entry<Integer, ItemStack> e : kit.entrySet()) inv.setItem(e.getKey(), e.getValue().clone());
        inv.setHeldItemSlot(0);
    }
}
