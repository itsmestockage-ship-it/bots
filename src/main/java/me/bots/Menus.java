package me.bots;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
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
    enum Screen { MAIN, SPAWN, MASS, LIST, BOT, CONTROL, HUNT_PICK, SETTINGS, KITS }

    static final class Holder implements InventoryHolder {
        final Screen screen; final String bot, ctx; Inventory inv;
        Holder(Screen s, String bot, String ctx) { this.screen = s; this.bot = bot; this.ctx = ctx; }
        @Override public Inventory getInventory() { return inv; }
    }

    private static final Map<UUID, Bots.SpawnReq> REQS = new HashMap<>();
    private static final Map<UUID, MassOpts> MASS = new HashMap<>();
    private static Bots.SpawnReq req(Player p) { return REQS.computeIfAbsent(p.getUniqueId(), k -> new Bots.SpawnReq()); }
    private static MassOpts mass(Player p) { return MASS.computeIfAbsent(p.getUniqueId(), k -> new MassOpts()); }
    private static final class MassOpts {
        int count = 10, radius = 16;
        Disposition disp; String kitName; CombatStyle style;
    }
    private static final String HINT = "Left click: next   Right click: previous";
    private static final int[] SET_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };
    private static final int[] AMOUNTS = {1, 2, 3, 5, 10, 20, 35, 50};
    private static final int[] MASS_AMOUNTS = {5, 10, 20, 35, 50};
    private static final int[] RADII = {6, 12, 20, 32};

    // ---------------------------------------------------------------- helpers
    static ItemStack it(Material m, String name, String... lore) { return it(m, NamedTextColor.WHITE, name, lore); }
    static ItemStack it(Material m, NamedTextColor color, String name, String... lore) {
        ItemStack s = new ItemStack(m);
        ItemMeta im = s.getItemMeta();
        im.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (String x : lore) if (!x.isEmpty()) l.add(Component.text(x, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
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
    private static void header(Inventory inv, int slot, Material m, String label) {
        inv.setItem(slot, it(m, NamedTextColor.GOLD, label));
    }
    private static void divider(Inventory inv, int row) {
        ItemStack pane = it(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 9; i++) inv.setItem(row * 9 + i, pane);
    }
    static <E extends Enum<E>> E cycle(E[] vals, E cur, boolean back) {
        int i = cur == null ? -1 : cur.ordinal();      // -1 = RANDOM
        i += back ? -1 : 1;
        if (i < -1) i = vals.length - 1;
        if (i >= vals.length) i = -1;
        return i == -1 ? null : vals[i];
    }
    private static <T> T pick(List<T> opts, T cur, boolean back) {
        int i = Math.max(0, opts.indexOf(cur));
        i = (i + (back ? opts.size() - 1 : 1)) % opts.size();
        return opts.get(i);
    }
    private static int pickInt(int[] opts, int cur, boolean back) {
        int i = 0;
        for (int k = 0; k < opts.length; k++) if (opts[k] == cur) i = k;
        return opts[(i + (back ? opts.length - 1 : 1)) % opts.length];
    }
    private static String nm(Enum<?> e) { return e == null ? "RANDOM" : e.name(); }
    private static int count() { int n = 0; for (BotPlayer b : Bots.BOTS.values()) if (b != null) n++; return n; }

    // ---------------------------------------------------------------- screens
    /** Organised main menu: spawn / manage / equipment / system rows. */
    public static void openMain(Player p) {
        Inventory inv = make(Screen.MAIN, null, null, 54, "Bots - Control Panel");
        divider(inv, 0);
        inv.setItem(4, it(Material.BEACON, NamedTextColor.GOLD, "Bots", "Active bots: " + count(), "Armed traps: " + Traps.armedCount()));

        header(inv, 9, Material.LIME_STAINED_GLASS_PANE, "SPAWN");
        inv.setItem(10, it(Material.IRON_SWORD, NamedTextColor.GREEN, "Spawn custom bot", "Choose skill, gear, role, behaviour, kit and style"));
        inv.setItem(12, it(Material.EMERALD, NamedTextColor.GREEN, "Quick random bot", "One fully random bot in front of you"));
        inv.setItem(14, it(Material.EMERALD_BLOCK, NamedTextColor.GREEN, "Mass spawn", "Spawn a whole squad in formation"));
        inv.setItem(16, it(Material.SPAWNER, NamedTextColor.GREEN, "Spawn 10 mixed", "Ten random bots at once"));

        header(inv, 18, Material.CYAN_STAINED_GLASS_PANE, "MANAGE & COMMAND");
        inv.setItem(19, it(Material.COMPASS, NamedTextColor.AQUA, "Manage bots", "Active bots: " + count(), "Click a bot to manage or command it"));
        inv.setItem(21, it(Material.WRITABLE_BOOK, NamedTextColor.AQUA, "Bot commands", "Guard, roam an area, hunt, follow or dig for you"));
        boolean paused = Settings.on("paused");
        inv.setItem(23, it(paused ? Material.LIME_DYE : Material.CLOCK, paused ? "Resume bots" : "Pause bots", paused ? "Bots are frozen" : "Freeze all bot AI"));
        inv.setItem(25, it(Material.TNT, NamedTextColor.RED, "Remove all bots"));

        header(inv, 27, Material.YELLOW_STAINED_GLASS_PANE, "KITS");
        inv.setItem(28, it(Material.CHEST, NamedTextColor.GOLD, "Kits", "Built-in and saved loadouts"));
        inv.setItem(30, it(Material.WRITABLE_BOOK, NamedTextColor.GOLD, "Save my inventory as a kit", "Type a kit name in chat"));

        header(inv, 36, Material.RED_STAINED_GLASS_PANE, "SYSTEM");
        inv.setItem(37, it(Material.COMPARATOR, NamedTextColor.RED, "Settings", "Turn every feature on or off"));
        inv.setItem(39, it(Material.PLAYER_HEAD, "Skin pool", "Click to show skin download stats"));
        inv.setItem(41, it(Material.STONE_PRESSURE_PLATE, "Traps", "Armed flat-ground traps: " + Traps.armedCount() + " / " + Traps.count()));
        inv.setItem(44, it(Material.BARRIER, "Close"));
        p.openInventory(inv);
    }

    static void openSpawn(Player p) {
        Bots.SpawnReq r = req(p);
        Inventory inv = make(Screen.SPAWN, null, null, 45, "Spawn bots");
        header(inv, 9, Material.LIME_STAINED_GLASS_PANE, "LOADOUT");
        inv.setItem(10, it(Material.EXPERIENCE_BOTTLE, "Skill: " + nm(r.skill), "How good at PvP they are", HINT));
        inv.setItem(11, it(Material.IRON_CHESTPLATE, "Gear: " + nm(r.gear), "Armor and weapon quality", HINT));
        inv.setItem(12, it(Material.IRON_SWORD, "Role: " + nm(r.kind), "Sword, axe, archer or mace", HINT));
        inv.setItem(13, it(Material.SHIELD, "Behaviour: " + nm(r.disp), "Hostile hunts, neutral fights back,", "pacifist runs away", HINT));
        inv.setItem(14, it(Material.CHEST, "Kit: " + (r.kitName == null ? "RANDOM LOADOUT" : r.kitName.toUpperCase()), "Built-in or saved kit", HINT));
        inv.setItem(15, it(Material.PAPER, "Amount: " + r.count, HINT));
        inv.setItem(16, it(r.style == null ? Material.COMPASS : r.style.icon,
                "Style: " + (r.style == null ? "RANDOM MODERN" : r.style.label),
                r.style == null ? "Random modern PvP style for each bot" : r.style.desc, HINT));
        inv.setItem(31, it(Material.EMERALD_BLOCK, NamedTextColor.GREEN, "SPAWN",
                "RANDOM = a different roll for every bot", "Spawns " + r.count + " bot(s)"));
        inv.setItem(35, it(Material.SPAWNER, NamedTextColor.GREEN, "Mass spawn options", "Rows of bots in formation"));
        inv.setItem(36, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }

    /** Mass spawn: count, disposition, kit, style, with a formation preview. */
    static void openMass(Player p) {
        MassOpts m = mass(p);
        Inventory inv = make(Screen.MASS, null, null, 45, "Mass spawn");
        header(inv, 9, Material.LIME_STAINED_GLASS_PANE, "SQUAD SETTINGS");
        inv.setItem(10, it(Material.PAPER, NamedTextColor.GREEN, "Count: " + m.count, HINT));
        inv.setItem(11, it(Material.SHIELD, "Behaviour: " + nm(m.disp), "RANDOM = a mix per bot", HINT));
        inv.setItem(12, it(Material.CHEST, "Kit: " + (m.kitName == null ? "RANDOM LOADOUT" : m.kitName.toUpperCase()), HINT));
        inv.setItem(13, it(m.style == null ? Material.COMPASS : m.style.icon,
                "Style: " + (m.style == null ? "RANDOM MODERN" : m.style.label), HINT));
        inv.setItem(14, it(Material.FIREWORK_ROCKET, "Formation", "Rows of five ahead of you"));
        for (int i = 0; i < Math.min(20, m.count); i++) inv.setItem(20 + i, it(Material.PLAYER_HEAD, "Bot " + (i + 1)));
        inv.setItem(31, it(Material.EMERALD_BLOCK, NamedTextColor.GREEN, "SPAWN " + m.count + " BOTS", "Up to 50 at a time"));
        inv.setItem(36, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }

    static void openList(Player p) {
        Inventory inv = make(Screen.LIST, null, null, 54, "Active bots (" + count() + ")");
        for (int i = 0; i < 9; i++) inv.setItem(i, it(Material.CYAN_STAINED_GLASS_PANE, NamedTextColor.GOLD, "BOTS"));
        int slot = 9;
        for (BotPlayer b : Bots.BOTS.values()) {
            if (b == null || slot >= 45) continue;
            BotBrain br = b.brain;
            inv.setItem(slot++, it(Material.PLAYER_HEAD, b.botName,
                    "Skill: " + br.skill + "   Gear: " + br.gear,
                    "Role: " + br.kind + "   Behaviour: " + br.disp,
                    "Style: " + br.combatStyle.label,
                    "Order: " + br.orderLabel(),
                    "Health: " + (int) b.getBukkitEntity().getHealth() + "/20",
                    "Click to manage & command"));
        }
        inv.setItem(49, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }
    static void openBot(Player p, String name) {
        BotPlayer b = Bots.BOTS.get(name.toLowerCase());
        if (b == null) { openList(p); return; }
        BotBrain br = b.brain;
        Inventory inv = make(Screen.BOT, name, null, 36, name);
        inv.setItem(4, it(Material.PLAYER_HEAD, NamedTextColor.AQUA, name,
                "Health: " + (int) b.getBukkitEntity().getHealth() + "/20", "Armor: " + b.getArmorValue(),
                "Kit: " + (b.kitName == null ? "random" : b.kitName), "Order: " + br.orderLabel()));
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
        inv.setItem(22, it(Material.WRITABLE_BOOK, NamedTextColor.AQUA, "Command this bot", "Guard, roam, hunt, follow, dig for you"));
        inv.setItem(31, it(Material.ARROW, "Back"));
        p.openInventory(inv);
    }

    /** Per-bot command centre. */
    static void openControl(Player p, String name) {
        BotPlayer b = Bots.BOTS.get(name.toLowerCase());
        if (b == null) { openList(p); return; }
        BotBrain br = b.brain;
        MassOpts m = mass(p);
        Inventory inv = make(Screen.CONTROL, name, null, 45, "Command " + name);
        inv.setItem(4, it(Material.PLAYER_HEAD, NamedTextColor.AQUA, name, "Current order: " + br.orderLabel()));
        header(inv, 9, Material.CYAN_STAINED_GLASS_PANE, "ORDERS");
        inv.setItem(10, it(Material.BEACON, NamedTextColor.GREEN, "Guard here", "Stays near your position and attacks intruders"));
        inv.setItem(11, it(Material.GOLD_BLOCK, NamedTextColor.GREEN, "Guard block I look at", "Protects the block you are aiming at"));
        inv.setItem(12, it(Material.COMPASS, "Roam around me (radius " + m.radius + ")", "Patrols a set area, right-click to change radius"));
        inv.setItem(17, it(Material.GLOWSTONE, "Roam around block I look at", "Patrols the area around the block you target"));
        inv.setItem(13, it(Material.DIAMOND_SWORD, NamedTextColor.RED, "Hunt a player or bot", "Pick who this bot should chase"));
        inv.setItem(14, it(Material.LEASH, "Follow me", "Trails behind you like a companion"));
        inv.setItem(15, it(Material.IRON_PICKAXE, "Dig for me", "Mines the block you look at, follows you"));
        inv.setItem(16, it(Material.BARRIER, NamedTextColor.RED, "Clear orders", "Back to normal AI"));
        inv.setItem(22, it(Material.PAPER, "Order radius: " + m.radius, HINT));
        inv.setItem(40, it(Material.ARROW, "Back to " + name));
        p.openInventory(inv);
    }

    /** Target picker for the HUNT order (online players and bots). */
    static void openHuntPick(Player p, String botName) {
        Inventory inv = make(Screen.HUNT_PICK, botName, null, 54, "Hunt target for " + botName);
        for (int i = 0; i < 9; i++) inv.setItem(i, it(Material.RED_STAINED_GLASS_PANE, NamedTextColor.GOLD, "PICK TARGET"));
        int slot = 9;
        for (Player op : Bukkit.getOnlinePlayers()) {
            if (slot >= 45) break;
            if (op.getName().equalsIgnoreCase(botName)) continue;
            inv.setItem(slot++, it(Material.PLAYER_HEAD, NamedTextColor.RED, op.getName(),
                    Bots.isBot(op) ? "Bot" : "Player", "Click to order " + botName + " to hunt"));
        }
        inv.setItem(49, it(Material.ARROW, "Back"));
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
                    case 12 -> { Bots.spawn(Cmd.spawnPoint(p), new Bots.SpawnReq()); p.closeInventory(); }
                    case 14 -> openMass(p);
                    case 16 -> Cmd.massSpawn(p, 10, null, null, null);
                    case 19, 21 -> openList(p);
                    case 23 -> { Settings.toggle("paused"); openMain(p); }
                    case 25 -> { for (BotPlayer b : new ArrayList<>(Bots.BOTS.values())) if (b != null) Bots.remove(b); openMain(p); }
                    case 28 -> openKits(p, "browse");
                    case 30 -> { Bots.KIT_PROMPTS.add(p.getUniqueId()); p.closeInventory(); p.sendMessage("Type a name for your kit in chat (or type 'cancel')."); }
                    case 37 -> openSettings(p);
                    case 39 -> { p.closeInventory(); p.sendMessage(SkinPool.stats()); }
                    case 44 -> p.closeInventory();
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
                        r.kitName = pick(opts, r.kitName, back);
                    }
                    case 15 -> r.count = pickInt(AMOUNTS, r.count, back);
                    case 16 -> r.style = cycle(CombatStyle.values(), r.style, back);
                    case 35 -> { openMass(p); return; }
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
            case MASS -> {
                MassOpts m = mass(p);
                switch (slot) {
                    case 10 -> m.count = pickInt(MASS_AMOUNTS, m.count, back);
                    case 11 -> m.disp = cycle(Disposition.values(), m.disp, back);
                    case 12 -> {
                        List<String> opts = new ArrayList<>(); opts.add(null); opts.addAll(KitStore.names());
                        m.kitName = pick(opts, m.kitName, back);
                    }
                    case 13 -> m.style = cycle(CombatStyle.values(), m.style, back);
                    case 31 -> { Cmd.massSpawn(p, m.count, m.disp, m.kitName, m.style); p.closeInventory(); return; }
                    case 36 -> { openMain(p); return; }
                    default -> { return; }
                }
                openMass(p);
            }
            case LIST -> {
                if (slot == 49) { openMain(p); return; }
                if (slot < 9 || slot >= 45) return;
                int i = 0;
                for (BotPlayer b : Bots.BOTS.values()) { if (b == null) continue; if (i++ == slot - 9) { openBot(p, b.botName); return; } }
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
                    case 22 -> { openControl(p, b.botName); return; }
                    case 31 -> { openList(p); return; }
                    default -> { return; }
                }
                openBot(p, h.bot);
            }
            case CONTROL -> {
                BotPlayer b = Bots.BOTS.get(h.bot.toLowerCase());
                if (b == null) { openList(p); return; }
                BotBrain br = b.brain;
                MassOpts m = mass(p);
                switch (slot) {
                    case 10 -> {
                        Location anchor = p.getLocation();
                        Block tb = p.getTargetBlock(null, 20);
                        if (tb != null && tb.getType().isSolid()) anchor = tb.getLocation().add(0.5, 1, 0.5);
                        br.setOrder(BotBrain.Order.GUARD, anchor, null, null, null, m.radius);
                    }
                    case 11 -> {
                        Block tb = p.getTargetBlock(null, 20);
                        if (tb == null || !tb.getType().isSolid()) { p.sendMessage("Look at a solid block to guard."); return; }
                        br.setOrder(BotBrain.Order.GUARD, tb.getLocation().add(0.5, 1, 0.5), null, null, null, m.radius);
                    }
                    case 12 -> br.setOrder(BotBrain.Order.ROAM_AREA, p.getLocation(), null, null, null, m.radius);
                    case 17 -> {
                        Block tb = p.getTargetBlock(null, 40);
                        Location anchor = tb == null ? p.getLocation() : tb.getLocation().add(0.5, 1, 0.5);
                        br.setOrder(BotBrain.Order.ROAM_AREA, anchor, null, null, null, m.radius);
                    }
                    case 13 -> { openHuntPick(p, b.botName); return; }
                    case 14 -> br.setOrder(BotBrain.Order.FOLLOW, null, null, null, p, 0);
                    case 15 -> br.setOrder(BotBrain.Order.DIG_FOR, null, null, null, p, 0);
                    case 16 -> br.clearOrder();
                    case 22 -> { m.radius = pickInt(RADII, m.radius, back); openControl(p, b.botName); return; }
                    case 40 -> { openBot(p, b.botName); return; }
                    default -> { return; }
                }
                p.sendMessage(b.botName + " order: " + br.orderLabel());
                openControl(p, b.botName);
            }
            case HUNT_PICK -> {
                if (slot == 49) { openControl(p, h.bot); return; }
                if (slot < 9 || slot >= 45) return;
                BotPlayer b = Bots.BOTS.get(h.bot.toLowerCase());
                if (b == null) { openList(p); return; }
                int i = 0;
                for (Player op : Bukkit.getOnlinePlayers()) {
                    if (op.getName().equalsIgnoreCase(h.bot)) continue;
                    if (i++ == slot - 9) {
                        b.brain.setOrder(BotBrain.Order.HUNT, null, op.getUniqueId(), op.getName(), null, 0);
                        p.sendMessage(b.botName + " is now hunting " + op.getName() + ".");
                        openControl(p, b.botName); return;
                    }
                }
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
