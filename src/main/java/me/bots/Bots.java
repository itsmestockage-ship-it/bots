package me.bots;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.bukkit.*;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class Bots extends JavaPlugin implements Listener {
    public static Bots I;
    public static final Map<String, BotPlayer> BOTS = new LinkedHashMap<>();
    public static final Map<UUID, Integer> SWINGS = new ConcurrentHashMap<>();
    public static final Map<UUID, Recorder> RECORDERS = new HashMap<>();
    public static final Set<UUID> KIT_PROMPTS = ConcurrentHashMap.newKeySet();
    public static final Map<UUID, Integer> NOISE = new ConcurrentHashMap<>();
    public static final Set<UUID> SHOW_QUIT = ConcurrentHashMap.newKeySet();

    /** True if this entity recently made noise (sprinting, breaking or placing blocks). Sneaking is quiet. */
    public static boolean noisy(LivingEntity e, int window) {
        if (e instanceof Player p && p.isSprinting() && !p.isSneaking()) return true;
        return Bukkit.getCurrentTick() - NOISE.getOrDefault(e.getUniqueId(), -99999) < window;
    }
    public static double aggro = 24;
    /** ~180 real Minecraft usernames (Mojang, Hermits, creators, PvP players); extended by config.yml, skins.txt and server players. */
    public static List<String> skinNames = List.of(
            // Mojang / originals
            "Notch", "jeb_", "Dinnerbone", "Grumm", "Searge", "slicedlime", "Cojomax99", "KingBugs",
            "ladyagny", "profmaven", "Kappe", "Mojang", "Mcphedran", "Frums", "C418", "Kumiho",
            // Hermitcraft / Mindcrack / redstone & build veterans
            "Xisuma", "MumboJumbo", "Grian", "GoodTimesWithScar", "Cubfan135", "FalseSymmetry",
            "Etho", "BdoubleO100", "VintageBeef", "Docm77", "TangoTek", "ImpulseSV", "Keralis",
            "Zedaph", "StressMonster101", "Xbcrafted", "EvilJester", "Welsnight", "iGoodie",
            "Zisteau", "PauseUnpause", "Guude", "GenerikB", "Nebris", "Millbee", "PyroPuncher",
            "Pakratt13", "Bluebaboon101", "SethBling", "MCGamer", "Aureylian", "Vechs", "KurtJMac",
            "BTC", "AvidyaZEN", "Hermitcraft", "Mindcrack", "Scar", "Jimmy", "Wels",
            // Dream SM P / SMP creators
            "Dream", "GeorgeNotFound", "Sapnap", "KarlJacobs", "Quackity", "BadBoyHalo", "Skeppy",
            "Technoblade", "TommyInnit", "Tubbo", "Ranboo", "Philza", "WilburSoot", "NikiNihachu",
            "JackManifold", "Fundy", "Eret", "Ponk", "Callahan", "AwesamSimon", "CaptainPuffy",
            "Purpled", "Slimecicle", "Hannahxxrose", "TinaKitten", "Michaelmcchill", "Antfrost",
            "FoolishGames", "ClementineEats", "DreamXD", "KreekCraft", "ItsFunneh",
            // Classic and modern Minecraft YouTubers / PvP
            "StampyLongNose", "CaptainSparklez", "Syndicate", "Vikkstar123", "Lachlan", "MrBeast",
            "h2oDelirious", "H2ODelirious", "IBallisticSquid", "LuiCalibre", "KryozGaming", "Mergio",
            "SamGladiator", "BajanCanadian", "JeromeASF", "TubesAndTrees", "TheDooo", "MrWarmth",
            "AshTinyTerror", "CreamyChicken", "Wisp", "AntVenom", "SimplySarc", "SquareHimself",
            "FitMC", "xNestorio", "SSundee", "PrestonPlayz", "Unspeakable", "PewDiePie",
            "Jacksepticeye", "Corin", "Hoplite", "Kryo",
            // A few well-known skin/name accounts
            "xX_Stealth_Xx", "PvP_King", "SwordMaster", "ShadowMCT", "CartLord", "MaceGod");
    public File styleDir;

    private static final String[] A = {"Shadow", "Pixel", "Frost", "Ghost", "Nova", "Blaze", "Cobalt", "Mystic", "Turbo", "Zen", "Lunar", "Toxic", "Rift", "Sky",
            "Vex", "Kryo", "Nyx", "Onyx", "Aura", "Rune", "Fable", "Cipher", "Echo", "Ember", "Cinder", "Dusk", "Dawn", "Solar", "Astral", "Vortex",
            "Tempest", "Quake", "Bolt", "Wraith", "Specter", "Phantom", "Reaper", "Shade", "Silent", "Hollow", "Glitch", "Byte", "Hex", "Jade", "Opal",
            "Crimson", "Ivory", "Obsidian", "Quartz", "Amber", "Venom", "Plague", "Hyper", "Nitro", "Blitz", "Sprint", "Drift", "Kitsune", "Katana",
            "Mace", "Cart", "Elytra", "Pizza", "Wedge", "Hoplite", "Tactical", "Chaotic", "Feral", "Sly", "Vivid", "Crux", "Valkyr", "Aether"};
    private static final String[] B = {"Wolf", "Fox", "Gamer", "Slayer", "Knight", "Pvp", "Ninja", "Panda", "Dash", "Craft", "Bolt", "Hawk", "Viper", "Reaper",
            "Cobra", "Dragon", "Tiger", "Lynx", "Raven", "Falcon", "Crow", "Lion", "Panther", "Paladin", "Ranger", "Rogue", "Assassin", "Warden", "Sentinel",
            "Vanguard", "Archer", "Mage", "Warlock", "Berserker", "Gladiator", "Champion", "Koala", "Ocelot", "Bison", "Shade", "Wisp", "Spark", "Fang",
            "Claw", "Talon", "Horn", "Fury", "Rage", "Bane", "Hex", "Sigil", "Rune", "Blade", "Edge", "Spike", "Shot", "Strike", "Burst", "Wave", "Tide",
            "Storm", "Flare", "Glow", "Frost", "Flame", "Ash", "Soot", "Iron", "Steel", "Gold", "Diamond", "Netherite", "Creeper", "Endie", "Warden"};
    private static final String[] C = {"", "", "", "X", "YT", "tv", "gg", "_", "99", "77", "13", "404", "0", "Prime", "Jr", "EX", "II", "V", "AI"};

    /** What to spawn. A null field means "pick randomly for each bot". */
    public static final class SpawnReq {
        public Skill skill; public Gear gear; public Kind kind; public Disposition disp;
        public CombatStyle style;
        public String skin, botName, cloneFrom, kitName; public int count = 1;
        public boolean bandit, natural;
        public Bandits.Camp camp;
    }

    @Override public void onEnable() {
        I = this;
        saveDefaultConfig();
        Settings.load(getConfig());
        aggro = getConfig().getDouble("aggro-range", 24);
        List<String> sk = getConfig().getStringList("skins");
        if (!sk.isEmpty()) skinNames = sk;
        styleDir = new File(getDataFolder(), "styles"); styleDir.mkdirs();
        SkinPool.init();
        Cmd cmd = new Cmd();
        getCommand("bot").setExecutor(cmd); getCommand("bot").setTabCompleter(cmd);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new Menus(), this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            if (Settings.on("paused")) return;
            Traps.tick();
            Bandits.tick();
            Roamers.tick();
        }, 40L, 10L);
    }
    @Override public void onDisable() {
        Traps.clear(); Bandits.clear(); Roamers.clear();
        SkinPool.shutdown();
        for (BotPlayer b : new ArrayList<>(BOTS.values())) if (b != null) remove(b);
    }

    public static boolean isBot(Player p) { return ((CraftPlayer) p).getHandle() instanceof BotPlayer; }
    public static BotPlayer bot(Player p) { return isBot(p) ? (BotPlayer) ((CraftPlayer) p).getHandle() : null; }
    public static void debug(String msg) {
        for (Player p : Bukkit.getOnlinePlayers()) if (!isBot(p) && p.hasPermission("bots.admin")) p.sendMessage("[Bots] " + msg);
    }

    // ---------- spawning ----------
    public static void spawn(Location base, SpawnReq r) {
        Random rnd = new Random();
        for (int i = 0; i < Math.max(1, Math.min(50, r.count)); i++) {
            Skill s = r.skill != null ? r.skill : Skill.random(rnd);
            Gear g = r.gear != null ? r.gear : Gear.randomFor(s, rnd);
            Kind k = r.kind != null ? r.kind : Kind.random(rnd);
            Disposition d = r.disp != null ? r.disp : Disposition.random(rnd);
            CombatStyle st = r.style != null ? r.style : pickStyle(rnd, r);
            Player src = r.cloneFrom != null ? Bukkit.getPlayerExact(r.cloneFrom) : null;
            if (src != null && r.kind == null) k = Kits.inferKind(src);
            Location loc = base.clone().add((rnd.nextDouble() - 0.5) * 3, 0, (rnd.nextDouble() - 0.5) * 3);
            if (!loc.getBlock().isPassable()) loc = base.clone();
            String name = r.botName != null ? r.botName : d == Disposition.DUMMY ? "Dummy" + (10 + rnd.nextInt(90)) : uniqueName(rnd);
            if (BOTS.containsKey(name.toLowerCase()) || Bukkit.getPlayerExact(name) != null) name = uniqueName(rnd);
            final String skin = r.skin;
            final Location fl = loc; final String fn = name; final Skill fs = s; final Gear fg = g; final Kind fk = k;
            final Disposition fd = d; final CombatStyle fst = st; final boolean fbandit = r.bandit, fnat = r.natural;
            final Bandits.Camp fcamp = r.camp;
            final String cloneName = src != null ? src.getName() : null; final String kit = r.kitName;
            BOTS.put(name.toLowerCase(), null);   // reserve the name while the skin loads
            if (skin != null) SkinPool.get(skin, props -> create(fn, fl, props, fs, fg, fk, fd, fst, cloneName, kit, fbandit, fnat, fcamp));
            else SkinPool.random(props -> create(fn, fl, props, fs, fg, fk, fd, fst, cloneName, kit, fbandit, fnat, fcamp));
        }
    }
    private static CombatStyle pickStyle(Random rnd, SpawnReq r) {
        if (!Settings.on("combat-styles") || r.disp == Disposition.DUMMY) return CombatStyle.CLASSIC;
        if (r.bandit) return rnd.nextDouble() < 0.75 ? CombatStyle.randomModern(rnd) : CombatStyle.CLASSIC;
        if (r.natural || r.camp != null) return rnd.nextDouble() < 0.35 ? CombatStyle.randomModern(rnd) : CombatStyle.CLASSIC;
        return rnd.nextDouble() < 0.25 ? CombatStyle.randomModern(rnd) : CombatStyle.CLASSIC;
    }
    private static void create(String name, Location loc, List<com.destroystokyo.paper.profile.ProfileProperty> skin,
                               Skill s, Gear g, Kind k, Disposition d, CombatStyle st,
                               String cloneName, String kitName, boolean bandit, boolean natural, Bandits.Camp camp) {
        if (!BOTS.containsKey(name.toLowerCase())) return;   // cleared while the skin was loading
        BotPlayer b = BotPlayer.create(name, loc, skin);
        Player p = b.getBukkitEntity();
        p.setGameMode(GameMode.SURVIVAL); p.teleport(loc);
        b.botName = name; b.home = loc; b.skin = skin; b.kitName = kitName;
        BotBrain br = new BotBrain(b, s, g, k, d, Personality.random(new Random(), s));
        br.combatStyle = st == null ? CombatStyle.CLASSIC : st;
        br.bandit = bandit; br.camp = camp; br.roaming = natural;
        b.brain = br;
        Player src = cloneName != null ? Bukkit.getPlayerExact(cloneName) : null;
        Map<Integer, org.bukkit.inventory.ItemStack> kit = kitName != null ? KitStore.get(kitName) : null;
        if (src != null) Kits.cloneFrom(src, p);
        else if (kit != null) { KitStore.apply(p, kit); br.kind = Kits.inferKindFromHotbar(p); }
        else Kits.give(p, k, g, s, br.combatStyle);
        if (br.combatStyle.usesElytra()) Kits.giveElytraGear(p, Settings.on("elytras"));
        else if (natural && Settings.on("elytras") && s.ordinal() >= 3 && g.ordinal() >= 4 && new Random().nextDouble() < 0.08)
            Kits.giveElytraGear(p, true); // very rare
        if (d == Disposition.DUMMY) p.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
        if (Settings.on("spawn-protection")) {
            p.setInvulnerable(true);
            I.getServer().getScheduler().runTaskLater(I, () -> p.setInvulnerable(false), 60L);
        }
        BOTS.put(name.toLowerCase(), b);
        if (camp != null) {
            camp.members.add(name.toLowerCase());
            bandit = true; br.bandit = true;
        }
        if (natural) Roamers.NATURAL.add(name.toLowerCase());
        if (br.combatStyle.isTrapper() && d != Disposition.DUMMY) {
            I.getServer().getScheduler().runTaskLater(I, () -> { if (b.isAlive() && b.brain == br) Traps.plantInitial(b); }, 10L);
        }
        I.getServer().getScheduler().runTaskLater(I, () -> audit(b), 40L);
    }
    /** Checks that the bot's weapon actually counts toward its damage. If not, nudges the game to re-read its equipment. */
    private static void audit(BotPlayer b) {
        if (b.brain == null || !b.isAlive()) return;
        Player p = b.getBukkitEntity();
        String held = p.getInventory().getItemInMainHand().getType().name();
        double dmg = b.getAttributeValue(Attributes.ATTACK_DAMAGE);
        boolean weapon = held.endsWith("_SWORD") || held.endsWith("_AXE") || held.equals("MACE");
        if (weapon && dmg < 2.5) {
            I.getLogger().warning(b.botName + " is holding " + held + " but its attack damage attribute is only " + dmg + ". Trying to re-sync its equipment.");
            int cur = p.getInventory().getHeldItemSlot();
            p.getInventory().setHeldItemSlot((cur + 1) % 9);
            I.getServer().getScheduler().runTaskLater(I, () -> p.getInventory().setHeldItemSlot(cur), 2L);
        }
    }
    /** One-line report used by /bot inspect. */
    public static String inspect(BotPlayer b) {
        Player p = b.getBukkitEntity();
        return String.format("%s: hp=%.0f armor=%d held=%s attackDamage=%.2f attackSpeed=%.2f knockbackResist=%.2f sprint=%b fall=%.1f skill=%s role=%s behaviour=%s style=%s",
                b.botName, p.getHealth(), b.getArmorValue(), p.getInventory().getItemInMainHand().getType(),
                b.getAttributeValue(Attributes.ATTACK_DAMAGE), b.getAttributeValue(Attributes.ATTACK_SPEED), b.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE),
                b.isSprinting(), (double) b.fallDistance, b.brain.skill, b.brain.kind, b.brain.disp, b.brain.combatStyle);
    }
    public static void equip(BotPlayer b, String kitName) {
        Map<Integer, org.bukkit.inventory.ItemStack> kit = KitStore.get(kitName);
        if (kit == null) return;
        KitStore.apply(b.getBukkitEntity(), kit);
        b.brain.kind = Kits.inferKindFromHotbar(b.getBukkitEntity());
        b.kitName = kitName;
    }
    public static void remove(BotPlayer b) {
        BOTS.remove(b.botName.toLowerCase());
        Roamers.NATURAL.remove(b.botName.toLowerCase());
        Traps.remove(b.botName);
        for (Bandits.Camp c : Bandits.ALL) c.members.remove(b.botName.toLowerCase());
        MinecraftServer.getServer().getPlayerList().remove(b);
    }
    private static String uniqueName(Random r) {
        for (int i = 0; i < 80; i++) {
            String n;
            switch (r.nextInt(5)) {
                case 0 -> n = A[r.nextInt(A.length)] + B[r.nextInt(B.length)];
                case 1 -> n = A[r.nextInt(A.length)] + "_" + B[r.nextInt(B.length)];
                case 2 -> n = A[r.nextInt(A.length)] + B[r.nextInt(B.length)] + C[r.nextInt(C.length)];
                case 3 -> n = A[r.nextInt(A.length)] + r.nextInt(10) + B[r.nextInt(B.length)];
                default -> n = B[r.nextInt(B.length)] + A[r.nextInt(A.length)] + (r.nextBoolean() ? String.valueOf(r.nextInt(90) + 10) : "");
            }
            if (n.length() <= 16 && !BOTS.containsKey(n.toLowerCase()) && Bukkit.getPlayerExact(n) == null) return n;
        }
        return "Bot" + (System.nanoTime() % 100000);
    }

    // ---------- events ----------
    /** Bots join like ordinary players, so they get the normal "joined the game" message. */
    @EventHandler public void onJoin(PlayerJoinEvent e) { }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        if (!isBot(e.getPlayer())) return;
        if (!SHOW_QUIT.remove(e.getPlayer().getUniqueId())) e.quitMessage(null);      // death-banned bots keep the normal "left the game" message
    }
    @EventHandler public void onSwing(PlayerAnimationEvent e) {
        SWINGS.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
        Recorder r = RECORDERS.get(e.getPlayer().getUniqueId()); if (r != null) r.swung = true;
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        BotPlayer b = bot(v); if (b == null || b.brain == null) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Entity s) d = s;
        if (d instanceof LivingEntity a && a != v) {
            b.brain.provoke(a);
            // bots that see someone attack a peaceful bot may get scared
            if (Settings.on("fear-violence") && b.brain.disp != Disposition.HOSTILE && b.brain.disp != Disposition.DUMMY) {
                for (BotPlayer w : BOTS.values()) {
                    if (w == null || w == b || w.brain == null || w.brain.disp == Disposition.HOSTILE) continue;
                    if (!w.getBukkitEntity().getWorld().equals(v.getWorld())) continue;
                    double dist = w.getBukkitEntity().getLocation().distance(v.getLocation());
                    if (dist > 32) continue;
                    if (dist > 14 && !w.hasLineOfSight(((CraftEntity) v).getHandle())) continue;
                    w.brain.witness(a);
                }
            }
        }
    }
    /** Shield sounds: block thud, and the break sound (plus a real shield cooldown) when an axe disables a bot's shield. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShieldHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        BotPlayer b = bot(v);
        if (b == null || !v.isBlocking()) return;
        Location l = v.getLocation();
        boolean axe = e.getDamager() instanceof Player a && a.getInventory().getItemInMainHand().getType().name().endsWith("_AXE") && a.getAttackCooldown() > 0.9f;
        float pitch = 0.8f + (float) Math.random() * 0.4f;
        if (axe) {
            l.getWorld().playSound(l, Sound.ITEM_SHIELD_BREAK, 1f, pitch);
            getServer().getScheduler().runTask(this, () -> { if (!v.hasCooldown(Material.SHIELD)) v.setCooldown(Material.SHIELD, 100); b.stopUsingItem(); });
        } else l.getWorld().playSound(l, Sound.ITEM_SHIELD_BLOCK, 1f, pitch);
    }
    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) { NOISE.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick()); }
    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) { NOISE.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick()); }
    /** Combat debug: shows real damage and crit flags of bot hits to ops. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBotHit(EntityDamageByEntityEvent e) {
        if (!Settings.on("debug") || !(e.getDamager() instanceof Player a) || !isBot(a)) return;
        debug(String.format("%s hit %s: damage=%.1f crit=%b", a.getName(), e.getEntity().getName(), e.getFinalDamage(), e.isCritical()));
    }
    /** Vanilla wipes a player victim's server-side knockback after a player-vs-player hit; re-apply it for bots. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKnockback(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v) || !(e.getDamager() instanceof Player a)) return;
        BotPlayer b = bot(v);
        if (b == null || e.getFinalDamage() <= 0) return;
        double dx = v.getLocation().getX() - a.getLocation().getX(), dz = v.getLocation().getZ() - a.getLocation().getZ();
        double len = Math.hypot(dx, dz);
        if (len < 1e-3) { dx = Math.random() - 0.5; dz = Math.random() - 0.5; len = Math.hypot(dx, dz); }
        double ax = dx / len, az = dz / len;
        boolean charged = a.getAttackCooldown() > 0.9f;
        double extra = (a.isSprinting() && charged ? 0.5 : 0) + a.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.KNOCKBACK) * 0.5;
        double yaw = Math.toRadians(a.getLocation().getYaw());
        double resist = 1.0 - Math.min(1.0, b.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
        final double px = (ax * 0.4 + -Math.sin(yaw) * extra) * resist, pz = (az * 0.4 + Math.cos(yaw) * extra) * resist;
        final double lift = (0.4 + extra) * resist;
        getServer().getScheduler().runTask(this, () -> {
            Vec3 c = b.getDeltaMovement();
            b.setDeltaMovement(c.x / 2 + px, b.onGround() ? Math.min(0.4, c.y / 2 + lift) : c.y, c.z / 2 + pz);
            b.hurtMarked = true;
        });
    }
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        BotPlayer b = bot(e.getPlayer()); if (b == null || b.brain == null) return;
        if (!Settings.on("death-messages")) e.deathMessage(null);
        if (!Settings.on("drop-on-death")) { e.setKeepInventory(true); e.setKeepLevel(true); e.getDrops().clear(); e.setDroppedExp(0); }
        BotBrain br = b.brain; String name = b.botName; Location home = b.home; var skin = b.skin; String kit = b.kitName;
        CombatStyle st = br.combatStyle; boolean nat = Roamers.isNatural(b); Bandits.Camp camp = br.camp;
        getServer().getScheduler().runTaskLater(this, () -> {
            if (Settings.on("death-ban")) {                       // death ban: kicked with the normal leave message, a wither sound for everyone nearby, no respawn
                SHOW_QUIT.add(b.getUUID());
                double radius = getConfig().getDouble("death-ban-radius", 64);
                Location dl = b.getBukkitEntity().getLocation();
                remove(b);
                for (Player p : dl.getWorld().getPlayers())
                    if (!isBot(p) && p.getLocation().distance(dl) <= radius) p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1f, 1f);
                return;
            }
            remove(b);
            BOTS.put(name.toLowerCase(), null);
            create(name, home, skin, br.skill, br.gear, br.kind, br.disp, st, null, kit, false, nat, camp);
        }, 25L);
    }
    /** Typing a kit name in chat after clicking "save my inventory as a kit" in the menu. */
    @EventHandler
    public void onChat(AsyncChatEvent e) {
        if (!KIT_PROMPTS.remove(e.getPlayer().getUniqueId())) return;
        e.setCancelled(true);
        String name = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Player p = e.getPlayer();
        getServer().getScheduler().runTask(this, () -> {
            if (name.equalsIgnoreCase("cancel")) { p.sendMessage("Cancelled."); return; }
            boolean ok = KitStore.save(name, p);
            p.sendMessage(ok ? "Saved kit '" + KitStore.clean(name) + "'." : "Could not save that kit (invalid name, or it is a built-in kit).");
            Menus.openKits(p, "browse");
        });
    }
}


