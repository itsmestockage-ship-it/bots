package me.bots;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/** Click-through menus: /bot opens the main menu. Left click = next value, right click = previous. */
public final class Menus implements Listener {
    enum Screen { MAIN, SPAWN, LIST, BOT, SETTINGS }

    static final class Holder implements InventoryHolder {
        final Screen screen; final String bot; Inventory inv;
        Holder(Screen s, String bot) { this.screen = s; this.bot = bot; }
        @Override public Inventory getInventory() { return inv; }
    }

    private static final Map<UUID, Bots.SpawnReq> REQS = new HashMap<>();
    private static Bots.SpawnReq req(Player p) { return REQS.computeIfAbsent(p.getUniqueId(), k -> new Bots.SpawnReq()); }

    // ---------------------------------------------------------------- helpers
    static ItemStack it(Material m, String name, String... lore) {
        ItemStack s = new ItemStack(m);
        ItemMeta im = s.getItemMeta();
        im.displayName(Component.text(name, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (String x : lore) l.add(Component.text(x, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            im.lore(l);
        }
        s.setItemMeta(im);
        return s;
    }
    private static Inventory make(Screen s, String bot, int size, String title) {
        Holder h = new Holder(s, bot);
        Inventory inv = Bukkit.createInventory(h, size, Component.text(title));
        h.inv = inv;
        ItemStack bg = it(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < size; i++) inv.setItem(i, bg);
        return inv;
    }
    static <E extends Enum<E>> E cycle(E[] vals, E cur, boolean back) {
        int i = cur == null ? -1 : cur.ordinal();      // -1 = RANDOM
        i += back ? -1 : 1;
        if (i < -1) i = vals.length - 1;
        if (i >= vals.length) i = -1;
        return i == -1 ? null : vals[i];
    }
    private static String nm(Enum<?> e) { return e == null ? "RANDOM" : e.name(); }
    private static String onOff(boolean b) { return b ? "ON" : "OFF"; }
    private static final String HINT = "Left click: next   Right click: previous";

    // ---------------------------------------------------------------- screens
    public static void openMain(Player p) {
        Inventory inv = make(Screen.MAIN, null, 27, "Bots");
        inv.setItem(11, it(Material.IRON_SWORD, "Spawn bots", "Choose skill, gear, kit and behaviour"));
        inv.setItem(13, it(Material.COMPASS, "Manage bots", "Active bots: " + count()));
        inv.setItem(15, it(Material.REDSTONE, "Settings", "Block editing, bot vs bot fighting"));
        inv.setItem(22, it(Material.BARRIER, "Close"));
        p.openInventory(inv);
    }
    private static int count() { int n = 0; for (BotPlayer b : Bots.BOTS.values()) if (b != null) n++; return n; }

    static void openSpawn(Player p) {
        Bots.SpawnReq r = req(p);
        Inventory inv = make(Screen.SPAWN, null, 36, "Spawn bots");
        inv.setItem(10, it(Material.EXPERIENCE_BOTTLE, "Skill: " + nm(r.skill), "How good at PvP they are", HINT));
        inv.setItem(11, it(Material.IRON_CHESTPLATE, "Gear: " + nm(r.gear), "Armor and weapon tier", HINT));
        inv.setItem(12, it(Material.IRON_SWORD, "Kit: " + nm(r.kind), "Sword, axe, archer or mace", HINT));
        inv.setItem(13, it(Material.SHIELD, "Behaviour: " + nm(r.disp), "Hostile hunts you, neutral fights back,", "pacifist runs away", HINT));
        inv.setItem(14, it(Material.PAPER, "Amount: " + r.count, HINT));
        inv.setItem(31, it(Material.EMERALD, "SPAWN", "RANDOM = a different roll for every bot"));
        inv.setItem(27, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openList(Player p) {
        Inventory inv = make(Screen.LIST, null, 54, "Active bots");
        int i = 0;
        for (BotPlayer b : Bots.BOTS.values()) {
            if (b == null || i >= 45) continue;
            BotBrain br = b.brain;
            inv.setItem(i++, it(Material.PLAYER_HEAD, b.botName, "Skill: " + br.skill, "Gear: " + br.gear, "Kit: " + br.kind, "Behaviour: " + br.disp, "Click to manage"));
        }
        inv.setItem(49, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openBot(Player p, String name) {
        BotPlayer b = Bots.BOTS.get(name.toLowerCase());
        if (b == null) { openList(p); return; }
        BotBrain br = b.brain;
        Inventory inv = make(Screen.BOT, name, 27, name);
        inv.setItem(4, it(Material.PLAYER_HEAD, name, "Health: " + (int) b.getBukkitEntity().getHealth()));
        inv.setItem(10, it(Material.TNT, "Remove bot"));
        inv.setItem(11, it(Material.ENDER_EYE, "Teleport to bot"));
        inv.setItem(12, it(Material.ENDER_PEARL, "Bring bot to me"));
        inv.setItem(13, it(Material.EXPERIENCE_BOTTLE, "Skill: " + br.skill, HINT));
        inv.setItem(14, it(Material.IRON_CHESTPLATE, "Gear: " + br.gear, HINT));
        inv.setItem(15, it(Material.IRON_SWORD, "Kit: " + br.kind, HINT));
        inv.setItem(16, it(Material.SHIELD, "Behaviour: " + br.disp, HINT));
        inv.setItem(21, it(Material.LEATHER_BOOTS, "Peaceful walk mode: " + onOff(br.walk), "Wanders around and never fights"));
        inv.setItem(22, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openSettings(Player p) {
        Inventory inv = make(Screen.SETTINGS, null, 27, "Settings");
        inv.setItem(11, it(Material.IRON_PICKAXE, "Block editing: " + onOff(Bots.allowBlockEdit), "Lets bots dig and build to reach you"));
        inv.setItem(13, it(Material.DIAMOND_SWORD, "Bots fight each other: " + onOff(Bots.fightBots)));
        inv.setItem(15, it(Material.TNT, "Remove ALL bots"));
        inv.setItem(22, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }

    // ---------------------------------------------------------------- clicks
    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot(); boolean back = e.isRightClick();
        switch (h.screen) {
            case MAIN -> {
                if (slot == 11) openSpawn(p); else if (slot == 13) openList(p); else if (slot == 15) openSettings(p); else if (slot == 22) p.closeInventory();
            }
            case SPAWN -> {
                Bots.SpawnReq r = req(p);
                switch (slot) {
                    case 10 -> r.skill = cycle(Skill.values(), r.skill, back);
                    case 11 -> r.gear = cycle(Gear.values(), r.gear, back);
                    case 12 -> r.kind = cycle(Kind.values(), r.kind, back);
                    case 13 -> r.disp = cycle(Disposition.values(), r.disp, back);
                    case 14 -> { int[] opts = {1, 2, 3, 5, 10, 20}; int i = 0; for (int k = 0; k < opts.length; k++) if (opts[k] == r.count) i = k; i = (i + (back ? opts.length - 1 : 1)) % opts.length; r.count = opts[i]; }
                    case 27 -> { openMain(p); return; }
                    case 31 -> {
                        Bots.SpawnReq copy = new Bots.SpawnReq();
                        copy.skill = r.skill; copy.gear = r.gear; copy.kind = r.kind; copy.disp = r.disp; copy.count = r.count;
                        Bots.spawn(Cmd.spawnPoint(p), copy);
                        p.closeInventory(); return;
                    }
                    default -> { return; }
                }
                openSpawn(p);
            }
            case LIST -> {
                if (slot == 49) { openMain(p); return; }
                int i = 0;
                for (BotPlayer b : Bots.BOTS.values()) { if (b == null) continue; if (i++ == slot) { openBot(p, b.botName); return; } }
            }
            case BOT -> {
                BotPlayer b = Bots.BOTS.get(h.bot.toLowerCase());
                if (b == null) { openList(p); return; }
                BotBrain br = b.brain;
                switch (slot) {
                    case 10 -> { Bots.remove(b); openList(p); return; }
                    case 11 -> { p.teleport(b.getBukkitEntity().getLocation()); return; }
                    case 12 -> { b.getBukkitEntity().teleport(p.getLocation()); return; }
                    case 13 -> { br.skill = cycle(Skill.values(), br.skill, back); if (br.skill == null) br.skill = Skill.AVERAGE; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                    case 14 -> { br.gear = cycle(Gear.values(), br.gear, back); if (br.gear == null) br.gear = Gear.NONE; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                    case 15 -> { br.kind = cycle(Kind.values(), br.kind, back); if (br.kind == null) br.kind = Kind.SWORD; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                    case 16 -> { br.disp = cycle(Disposition.values(), br.disp, back); if (br.disp == null) br.disp = Disposition.HOSTILE; }
                    case 21 -> br.walk = !br.walk;
                    case 22 -> { openList(p); return; }
                    default -> { return; }
                }
                openBot(p, h.bot);
            }
            case SETTINGS -> {
                switch (slot) {
                    case 11 -> Bots.allowBlockEdit = !Bots.allowBlockEdit;
                    case 13 -> Bots.fightBots = !Bots.fightBots;
                    case 15 -> { for (BotPlayer b : new ArrayList<>(Bots.BOTS.values())) if (b != null) Bots.remove(b); }
                    case 22 -> { openMain(p); return; }
                    default -> { return; }
                }
                openSettings(p);
            }
        }
    }
}
