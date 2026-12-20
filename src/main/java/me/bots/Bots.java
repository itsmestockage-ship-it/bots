package me.bots;

import net.minecraft.server.MinecraftServer;
import org.bukkit.*;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class Bots extends JavaPlugin implements Listener {
    public static Bots I;
    public static final Map<String, BotPlayer> BOTS = new LinkedHashMap<>();
    public static final Map<UUID, Integer> SWINGS = new ConcurrentHashMap<>();
    public static final Map<UUID, Recorder> RECORDERS = new HashMap<>();
    public static boolean fightBots, allowBlockEdit = true;
    public static double aggro = 24;
    public static List<String> skinNames = List.of("jeb_", "Dinnerbone", "Notch", "Grumm", "Searge", "slicedlime");
    public File styleDir;

    private static final String[] A = {"Shadow", "Pixel", "Frost", "Ghost", "Nova", "Blaze", "Cobalt", "Mystic", "Turbo", "Zen", "Lunar", "Toxic", "Rift", "Sky"};
    private static final String[] B = {"Wolf", "Fox", "Gamer", "Slayer", "Knight", "Pvp", "Ninja", "Panda", "Dash", "Craft", "Bolt", "Hawk", "Viper", "Reaper"};

    /** What to spawn. A null field means "pick randomly for each bot". */
    public static final class SpawnReq {
        public Skill skill; public Gear gear; public Kind kind; public Disposition disp; public String skin; public int count = 1;
    }

    @Override public void onEnable() {
        I = this;
        saveDefaultConfig();
        fightBots = getConfig().getBoolean("bots-fight-each-other", false);
        allowBlockEdit = getConfig().getBoolean("allow-block-edit", true);
        aggro = getConfig().getDouble("aggro-range", 24);
        List<String> sk = getConfig().getStringList("skins");
        if (!sk.isEmpty()) skinNames = sk;
        styleDir = new File(getDataFolder(), "styles"); styleDir.mkdirs();
        Cmd cmd = new Cmd();
        getCommand("bot").setExecutor(cmd); getCommand("bot").setTabCompleter(cmd);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new Menus(), this);
    }
    @Override public void onDisable() { for (BotPlayer b : new ArrayList<>(BOTS.values())) if (b != null) remove(b); }

    public static boolean isBot(Player p) { return ((CraftPlayer) p).getHandle() instanceof BotPlayer; }
    public static BotPlayer bot(Player p) { return isBot(p) ? (BotPlayer) ((CraftPlayer) p).getHandle() : null; }

    // ---------- spawning ----------
    public static void spawn(Location base, SpawnReq r) {
        Random rnd = new Random();
        for (int i = 0; i < Math.max(1, Math.min(50, r.count)); i++) {
            Skill s = r.skill != null ? r.skill : Skill.random(rnd);
            Gear g = r.gear != null ? r.gear : Gear.randomFor(s, rnd);
            Kind k = r.kind != null ? r.kind : Kind.random(rnd);
            Disposition d = r.disp != null ? r.disp : Disposition.random(rnd);
            Location loc = base.clone().add((rnd.nextDouble() - 0.5) * 3, 0, (rnd.nextDouble() - 0.5) * 3);
            if (!loc.getBlock().isPassable()) loc = base.clone();
            String name = uniqueName(rnd);
            String skin = r.skin != null ? r.skin : skinNames.get(rnd.nextInt(skinNames.size()));
            final Location fl = loc;
            BOTS.put(name.toLowerCase(), null);   // reserve the name while the skin loads
            SkinPool.get(skin, props -> create(name, fl, props, s, g, k, d));
        }
    }
    private static void create(String name, Location loc, List<com.destroystokyo.paper.profile.ProfileProperty> skin,
                               Skill s, Gear g, Kind k, Disposition d) {
        BotPlayer b = BotPlayer.create(name, loc, skin);
        Player p = b.getBukkitEntity();
        p.setGameMode(GameMode.SURVIVAL); p.teleport(loc);
        b.botName = name; b.home = loc; b.skin = skin;
        b.brain = new BotBrain(b, s, g, k, d, Personality.random(new Random(), s));
        Kits.give(p, k, g, s);
        BOTS.put(name.toLowerCase(), b);
    }
    public static void remove(BotPlayer b) {
        BOTS.remove(b.botName.toLowerCase());
        MinecraftServer.getServer().getPlayerList().remove(b);
    }
    private static String uniqueName(Random r) {
        for (int i = 0; i < 60; i++) {
            String n = A[r.nextInt(A.length)] + B[r.nextInt(B.length)] + (r.nextBoolean() ? String.valueOf(r.nextInt(100)) : "");
            if (n.length() <= 16 && !BOTS.containsKey(n.toLowerCase())) return n;
        }
        return "Bot" + (System.nanoTime() % 100000);
    }

    // ---------- events ----------
    @EventHandler public void onJoin(PlayerJoinEvent e) { if (isBot(e.getPlayer())) e.joinMessage(null); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { if (isBot(e.getPlayer())) e.quitMessage(null); }
    @EventHandler public void onSwing(PlayerAnimationEvent e) {
        SWINGS.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
        Recorder r = RECORDERS.get(e.getPlayer().getUniqueId()); if (r != null) r.swung = true;
    }
    @EventHandler public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        BotPlayer b = bot(v); if (b == null || b.brain == null) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Entity s) d = s;
        if (d instanceof Player a && a != v) b.brain.provoke(a);
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        BotPlayer b = bot(e.getPlayer()); if (b == null || b.brain == null) return;
        e.deathMessage(null); e.getDrops().clear(); e.setDroppedExp(0);
        BotBrain br = b.brain; String name = b.botName; Location home = b.home; var skin = b.skin;
        getServer().getScheduler().runTaskLater(this, () -> {
            remove(b);
            BOTS.put(name.toLowerCase(), null);
            create(name, home, skin, br.skill, br.gear, br.kind, br.disp);
        }, 40L);
    }
}
