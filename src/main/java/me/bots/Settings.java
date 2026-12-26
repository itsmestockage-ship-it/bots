package me.bots;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.LinkedHashMap;
import java.util.Map;

/** Every feature that can be switched on or off. They show up in the Settings menu and are saved in config.yml. */
public final class Settings {
    public static final class Toggle {
        public final String key, name, desc; public final Material icon; public final boolean def; public boolean value;
        Toggle(String key, String name, String desc, Material icon, boolean def) {
            this.key = key; this.name = name; this.desc = desc; this.icon = icon; this.def = def; this.value = def;
        }
    }
    public static final Map<String, Toggle> ALL = new LinkedHashMap<>();
    private static void add(String key, String name, String desc, Material icon, boolean def) { ALL.put(key, new Toggle(key, name, desc, icon, def)); }

    static {
        add("block-edit", "Block editing", "Bots dig and place blocks to reach targets", Material.IRON_PICKAXE, true);
        add("fight-bots", "Bots fight each other", "Hostile bots also attack other bots", Material.DIAMOND_SWORD, false);
        add("death-ban", "Death ban", "A bot that dies is kicked: leave message, wither sound nearby, no respawn", Material.WITHER_SKELETON_SKULL, false);
        add("drop-on-death", "Drop items on death", "Dead bots drop their gear", Material.CHEST, false);
        add("death-messages", "Death messages", "Show chat messages when bots die", Material.OAK_SIGN, false);
        add("spawn-protection", "Spawn protection", "Bots are invulnerable for 3 seconds after spawning", Material.TOTEM_OF_UNDYING, true);
        add("idle-life", "Idle activities", "Bots look around, wander, fidget and pick up items", Material.LEATHER_BOOTS, true);
        add("chop-trees", "Chop trees", "Bots low on wood cut down nearby trees", Material.IRON_AXE, true);
        add("crafting", "Crafting", "Bots craft planks, sticks and wooden tools", Material.CRAFTING_TABLE, true);
        add("hide", "Hide from players", "Weak bots crouch behind cover when they see players", Material.COBBLESTONE_STAIRS, true);
        add("dig-down", "Pacifists dig down", "Fleeing pacifists dig a hole, seal it and wait", Material.DIAMOND_SHOVEL, true);
        add("web-spam", "Web spam", "Weak, low-health bots place cobwebs when chased", Material.COBWEB, true);
        add("wind-charges", "Wind charge tricks", "Bots use wind charges to launch, escape or climb", Material.WIND_CHARGE, true);
        add("pearls", "Ender pearls", "Skilled bots throw pearls to close distance", Material.ENDER_PEARL, true);
        add("lose-track", "Bots can lose track of you", "Moling, sneaking or hiding can make a bot lose you (depends on skill)", Material.ENDER_EYE, true);
        add("water-escape", "Flee into water", "Fleeing bots swim away through lakes and rivers", Material.WATER_BUCKET, true);
        add("desperate-pacifists", "Desperate pacifists", "Cornered or badly hurt pacifists fight back", Material.WOODEN_SWORD, true);
        add("fear-violence", "Fear violence", "Pacifists flee or hide after seeing a bot get attacked", Material.SKELETON_SKULL, true);
        add("potions", "Potions", "Bots pot up before fights, heal with potions and use escape potions", Material.SPLASH_POTION, true);
        add("mole-escape", "Tunnel escape", "Fleeing bots dig a 1x1 tunnel into a hill and patch it shut behind them", Material.IRON_SHOVEL, true);
        add("combat-styles", "Modern PvP styles", "Random bots specialise in cart, mace, elytra mace and trapper PvP", Material.MINECART, true);
        add("traps", "5x5 ground traps", "Trappers plant pressure-plate traps in loaded chunks and pull them when you step in", Material.STONE_PRESSURE_PLATE, true);
        add("bandits", "Bandit camps", "Camps spawn in the world; bandits hunt you on sight unless you are invisible", Material.CAMPFIRE, true);
        add("natural-spawning", "Natural bot spawning", "Bots roam the world with random dispositions, skills and gear", Material.OAK_SAPLING, true);
        add("elytras", "Elytra roaming", "Roaming and stacked bots glide with elytras and dive with maces", Material.ELYTRA, true);
        add("debug", "Combat debug", "Ops see damage, crit and cooldown numbers for bot hits", Material.SPYGLASS, false);
        add("paused", "Pause all bots", "Freezes every bot's AI", Material.CLOCK, false);
    }

    public static boolean on(String key) { Toggle t = ALL.get(key); return t != null && t.value; }

    public static void load(FileConfiguration c) {
        for (Toggle t : ALL.values()) t.value = c.getBoolean("settings." + t.key, t.def);
    }
    public static boolean toggle(String key) {
        Toggle t = ALL.get(key);
        if (t == null) return false;
        t.value = !t.value;
        Bots.I.getConfig().set("settings." + key, t.value);
        Bots.I.saveConfig();
        return t.value;
    }
}
