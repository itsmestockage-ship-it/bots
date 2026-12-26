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
    enum Screen { MAIN, SPAWN, LIST, BOT, SETTINGS, KITS }

    static final class Holder implements InventoryHolder {
        final Screen screen; final String bot, ctx; Inventory inv;
        Holder(Screen s, String bot, String ctx) { this.screen = s; this.bot = bot; this.ctx = ctx; }
        @Override public Inventory getInventory() { return inv; }
    }

    private static final Map<UUID, Bots.SpawnReq> REQS = new HashMap<>();
    private static Bots.SpawnReq req(Player p) { return REQS.computeIfAbsent(p.getUniqueId(), k -> new Bots.SpawnReq()); }
    private static final String HINT = "Left click: next   Right click: previous";
    private static final int[] SET_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    // ---------------------------------------------------------------- helpers
    static ItemStack it(Material m, String name, String... lore) { return it(m, NamedTextColor.WHITE, name, lore); }
    static ItemStack it(Material m, NamedTextColor color, String name, String... lore) {
        ItemStack s = new ItemStack(m);
        ItemMeta im = s.getItemMeta();
        im.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (String x : lore) l.add(Component.text(x, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            im.lore(l);
        }
        s.setItemMeta(im);
        return s;
    }
    private static Inventory make(Screen s, String bot, String ctx, int size, String title) {
        Holder h = new Holder(s, bot, ctx);
        Inventory inv = Bukkit.createInventory(h, size, Component.text(title));
        h.inv = inv;
        ItemStack bg = it(Material.BLACK_STAINED_GLASS_PANE, " ");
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
    private static int count() { int n = 0; for (BotPlayer b : Bots.BOTS.values()) if (b != null) n++; return n; }

    // ---------------------------------------------------------------- screens
    public static void openMain(Player p) {
        Inventory inv = make(Screen.MAIN, null, null, 36, "Bots");
        inv.setItem(10, it(Material.IRON_SWORD, NamedTextColor.GREEN, "Spawn bots", "Choose skill, gear, role, behaviour and kit"));
        inv.setItem(12, it(Material.COMPASS, NamedTextColor.AQUA, "Manage bots", "Active bots: " + count()));
        inv.setItem(14, it(Material.CHEST, NamedTextColor.GOLD, "Kits", "Built-in kits (UHC and more)", "Save your own inventory as a kit"));
        inv.setItem(16, it(Material.COMPARATOR, NamedTextColor.RED, "Settings", "Turn every feature on or off"));
        inv.setItem(28, it(Material.EMERALD, NamedTextColor.GREEN, "Quick spawn", "One fully random bot in front of you"));
        boolean paused = Settings.on("paused");
        inv.setItem(30, it(paused ? Material.LIME_DYE : Material.CLOCK, paused ? "Resume bots" : "Pause bots", paused ? "Bots are frozen" : "Freeze all bot AI"));
        inv.setItem(32, it(Material.TNT, NamedTextColor.RED, "Remove all bots"));
        inv.setItem(34, it(Material.BARRIER, "Close"));
        p.openInventory(inv);
    }

    static void openSpawn(Player p) {
        Bots.SpawnReq r = req(p);
        Inventory inv = make(Screen.SPAWN, null, null, 45, "Spawn bots");
        inv.setItem(10, it(Material.EXPERIENCE_BOTTLE, "Skill: " + nm(r.skill), "How good at PvP they are", HINT));
        inv.setItem(11, it(Material.IRON_CHESTPLATE, "Gear: " + nm(r.gear), "Rough armor and weapon quality", HINT));
        inv.setItem(12, it(Material.IRON_SWORD, "Role: " + nm(r.kind), "Sword, axe, archer or mace", HINT));
        inv.setItem(13, it(Material.SHIELD, "Behaviour: " + nm(r.disp), "Hostile hunts you, neutral fights back,", "pacifist runs away", HINT));
        inv.setItem(14, it(Material.CHEST, "Kit: " + (r.kitName == null ? "RANDOM LOADOUT" : r.kitName.toUpperCase()), "Use a built-in or saved kit", HINT));
        inv.setItem(15, it(Material.PAPER, "Amount: " + r.count, HINT));
        inv.setItem(16, it(r.style == null ? Material.COMPASS : r.style.icon,
                "Style: " + (r.style == null ? "RANDOM MODERN" : r.style.label),
                r.style == null ? "Random modern PvP style for each bot" : r.style.desc, HINT));
        inv.setItem(31, it(Material.EMERALD_BLOCK, NamedTextColor.GREEN, "SPAWN", "RANDOM = a different roll for every bot"));
        inv.setItem(36, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openList(Player p) {
        Inventory inv = make(Screen.LIST, null, null, 54, "Active bots");
        int i = 0;
        for (BotPlayer b : Bots.BOTS.values()) {
            if (b == null || i >= 45) continue;
            BotBrain br = b.brain;
            inv.setItem(i++, it(Material.PLAYER_HEAD, b.botName, "Skill: " + br.skill, "Gear: " + br.gear, "Role: " + br.kind, "Behaviour: " + br.disp,
                    "Health: " + (int) b.getBukkitEntity().getHealth() + "/20", "Click to manage"));
        }
        inv.setItem(49, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openBot(Player p, String name) {
        BotPlayer b = Bots.BOTS.get(name.toLowerCase());
        if (b == null) { openList(p); return; }
        BotBrain br = b.brain;
        Inventory inv = make(Screen.BOT, name, null, 36, name);
        inv.setItem(4, it(Material.PLAYER_HEAD, NamedTextColor.AQUA, name, "Health: " + (int) b.getBukkitEntity().getHealth() + "/20", "Armor: " + b.getArmorValue(), "Kit: " + (b.kitName == null ? "random" : b.kitName)));
        inv.setItem(10, it(Material.TNT, NamedTextColor.RED, "Remove bot"));
        inv.setItem(11, it(Material.ENDER_EYE, "Teleport to bot"));
        inv.setItem(12, it(Material.ENDER_PEARL, "Bring bot to me"));
        inv.setItem(13, it(Material.EXPERIENCE_BOTTLE, "Skill: " + br.skill, HINT));
        inv.setItem(14, it(Material.IRON_CHESTPLATE, "Gear: " + br.gear, HINT));
        inv.setItem(15, it(Material.IRON_SWORD, "Role: " + br.kind, HINT));
        inv.setItem(16, it(Material.SHIELD, "Behaviour: " + br.disp, HINT));
        inv.setItem(17, it(br.combatStyle.icon, NamedTextColor.AQUA, "Style: " + br.combatStyle.label, br.combatStyle.desc, HINT));
        inv.setItem(19, it(Material.LEATHER_BOOTS, "Walk-only mode: " + (br.walk ? "ON" : "OFF"), "Wanders around and never fights"));
        inv.setItem(20, it(Material.GOLDEN_APPLE, "Heal and refill", "Full health, fresh loadout"));
        inv.setItem(21, it(Material.CHEST, NamedTextColor.GOLD, "Equip a kit", "Pick a kit for this bot"));
        inv.setItem(31, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openSettings(Player p) {
        Inventory inv = make(Screen.SETTINGS, null, null, 54, "Settings");
        int i = 0;
        for (Settings.Toggle t : Settings.ALL.values()) {
            if (i >= SET_SLOTS.length) break;
            ItemStack s = it(t.icon, t.value ? NamedTextColor.GREEN : NamedTextColor.RED, t.name + ": " + (t.value ? "ON" : "OFF"), t.desc, "Click to toggle");
            inv.setItem(SET_SLOTS[i++], s);
        }
        inv.setItem(49, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    /** ctx: "browse", "me", "all" or "bot:<name>". */
    static void openKits(Player p, String ctx) {
        Inventory inv = make(Screen.KITS, null, ctx, 54, ctx.startsWith("bot:") ? "Pick a kit for " + ctx.substring(4) : "Kits");
        List<String> names = KitStore.names();
        for (int i = 0; i < names.size() && i < 45; i++) {
            String n = names.get(i);
            Map<Integer, ItemStack> kit = KitStore.get(n);
            ItemStack first = kit == null ? null : kit.get(0);
            Material icon = first != null ? first.getType() : Material.CHEST;
            boolean builtin = KitStore.isBuiltin(n);
            if (ctx.equals("browse"))
                inv.setItem(i, it(icon, builtin ? NamedTextColor.GOLD : NamedTextColor.AQUA, n + (builtin ? " (built-in)" : " (yours)"),
                        "Left click: equip to you", "Right click: equip to all bots", "Shift + left: spawn a bot with it", builtin ? "" : "Shift + right: delete"));
            else inv.setItem(i, it(icon, builtin ? NamedTextColor.GOLD : NamedTextColor.AQUA, n, "Click to equip"));
        }
        if (ctx.equals("browse")) inv.setItem(45, it(Material.WRITABLE_BOOK, NamedTextColor.GREEN, "Save my inventory as a kit", "You will be asked to type a name in chat"));
        inv.setItem(49, it(Material.ARROW, "Back"));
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
                switch (slot) {
                    case 10 -> openSpawn(p);
                    case 12 -> openList(p);
                    case 14 -> openKits(p, "browse");
                    case 16 -> openSettings(p);
                    case 28 -> { Bots.spawn(Cmd.spawnPoint(p), new Bots.SpawnReq()); p.closeInventory(); }
                    case 30 -> { Settings.toggle("paused"); openMain(p); }
                    case 32 -> { for (BotPlayer b : new ArrayList<>(Bots.BOTS.values())) if (b != null) Bots.remove(b); openMain(p); }
                    case 34 -> p.closeInventory();
                    default -> {}
                }
            }
            case SPAWN -> {
                Bots.SpawnReq r = req(p);
                switch (slot) {
                    case 10 -> r.skill = cycle(Skill.values(), r.skill, back);
                    case 11 -> r.gear = cycle(Gear.values(), r.gear, back);
                    case 12 -> r.kind = cycle(Kind.values(), r.kind, back);
                    case 13 -> r.disp = cycle(Disposition.values(), r.disp, back);
                    case 14 -> {
                        List<String> opts = new ArrayList<>(); opts.add(null); opts.addAll(KitStore.names());
                        int i = Math.max(0, opts.indexOf(r.kitName));
                        i = (i + (back ? opts.size() - 1 : 1)) % opts.size();
                        r.kitName = opts.get(i);
                    }
                    case 15 -> { int[] opts = {1, 2, 3, 5, 10, 20}; int i = 0; for (int k = 0; k < opts.length; k++) if (opts[k] == r.count) i = k; i = (i + (back ? opts.length - 1 : 1)) % opts.length; r.count = opts[i]; }
                    case 16 -> r.style = cycle(CombatStyle.values(), r.style, back);
                    case 36 -> { openMain(p); return; }
                    case 31 -> {
                        Bots.SpawnReq copy = new Bots.SpawnReq();
                        copy.skill = r.skill; copy.gear = r.gear; copy.kind = r.kind; copy.disp = r.disp; copy.style = r.style;
                        copy.count = r.count; copy.kitName = r.kitName;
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
                    case 17 -> {
                        br.combatStyle = cycle(CombatStyle.values(), br.combatStyle, back);
                        if (br.combatStyle == null) br.combatStyle = CombatStyle.CLASSIC;
                        Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill, br.combatStyle);
                        if (br.combatStyle.usesElytra()) Kits.giveElytraGear(b.getBukkitEntity(), Settings.on("elytras"));
                        if (br.combatStyle.isTrapper()) Traps.plantInitial(b);
                    }
                    case 19 -> br.walk = !br.walk;
                    case 20 -> {
                        b.getBukkitEntity().setHealth(20); b.getBukkitEntity().setFoodLevel(20);
                        if (b.kitName != null) Bots.equip(b, b.kitName); else Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill);
                    }
                    case 21 -> { openKits(p, "bot:" + b.botName); return; }
                    case 31 -> { openList(p); return; }
                    default -> { return; }
                }
                openBot(p, h.bot);
            }
            case SETTINGS -> {
                if (slot == 49) { openMain(p); return; }
                int i = 0;
                for (Settings.Toggle t : Settings.ALL.values()) {
                    if (i >= SET_SLOTS.length) break;
                    if (SET_SLOTS[i++] == slot) {
                        Settings.toggle(t.key);
                        if (t.key.equals("bandits") && !t.value) Bandits.clear();
                        openSettings(p); return;
                    }
                }
            }
            case KITS -> {
                if (slot == 49) { if (h.ctx.startsWith("bot:")) openBot(p, h.ctx.substring(4)); else openMain(p); return; }
                if (slot == 45 && h.ctx.equals("browse")) {
                    Bots.KIT_PROMPTS.add(p.getUniqueId()); p.closeInventory();
                    p.sendMessage("Type a name for your kit in chat (or type 'cancel'). It saves everything in your inventory right now.");
                    return;
                }
                List<String> names = KitStore.names();
                if (slot >= names.size() || slot >= 45) return;
                String kn = names.get(slot);
                if (h.ctx.startsWith("bot:")) {
                    BotPlayer b = Bots.BOTS.get(h.ctx.substring(4).toLowerCase());
                    if (b != null) Bots.equip(b, kn);
                    openBot(p, h.ctx.substring(4)); return;
                }
                if (e.isShiftClick() && e.isRightClick()) { KitStore.delete(kn); }
                else if (e.isShiftClick()) { Bots.SpawnReq r = new Bots.SpawnReq(); r.kitName = kn; Bots.spawn(Cmd.spawnPoint(p), r); p.closeInventory(); return; }
                else if (e.isRightClick()) { for (BotPlayer b : new ArrayList<>(Bots.BOTS.values())) if (b != null) Bots.equip(b, kn); }
                else { Map<Integer, ItemStack> kit = KitStore.get(kn); if (kit != null) { KitStore.apply(p, kit); p.sendMessage("Equipped kit '" + kn + "'."); } }
                openKits(p, h.ctx);
            }
        }
    }
}
