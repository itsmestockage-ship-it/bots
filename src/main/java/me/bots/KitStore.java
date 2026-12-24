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
        k.put(39, it(Material.valueOf(tier + "_HELMET"), 1, Enchantment.PROTECTION, prot));
        k.put(38, it(Material.valueOf(tier + "_CHESTPLATE"), 1, Enchantment.PROTECTION, prot));
        k.put(37, it(Material.valueOf(tier + "_LEGGINGS"), 1, Enchantment.PROTECTION, prot));
        k.put(36, it(Material.valueOf(tier + "_BOOTS"), 1, Enchantment.PROTECTION, prot));
    }
    private static void add(String name, Map<Integer, ItemStack> k) { BUILTIN.put(name, k); }

    static {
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
        k.put(0, it(Material.MACE, 1)); k.put(1, it(Material.NETHERITE_AXE, 1, Enchantment.SHARPNESS, 5)); k.put(2, it(Material.GOLDEN_APPLE, 12));
        k.put(3, it(Material.ENDER_PEARL, 8)); k.put(4, it(Material.NETHERITE_PICKAXE, 1)); k.put(5, it(Material.COBBLESTONE, 64)); k.put(6, it(Material.WIND_CHARGE, 64));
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
    }

    static {
        for (String n : new String[]{"sword-shield", "axe-rush", "mace-smasher", "tank"}) {
            Map<Integer, ItemStack> k = BUILTIN.get(n);
            k.put(18, Kits.pot(org.bukkit.potion.PotionType.FIRE_RESISTANCE)); k.put(19, Kits.pot(org.bukkit.potion.PotionType.STRONG_SWIFTNESS));
            k.put(20, Kits.pot(org.bukkit.potion.PotionType.STRONG_STRENGTH)); k.put(21, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(22, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING)); k.put(23, Kits.pot(org.bukkit.potion.PotionType.STRONG_HEALING));
            k.put(24, Kits.pot(org.bukkit.potion.PotionType.INVISIBILITY));
        }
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
