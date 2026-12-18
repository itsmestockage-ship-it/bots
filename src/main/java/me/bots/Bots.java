package me.bots;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class Bots extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {
    public static Bots I;
    public static final Map<String, BotPlayer> BOTS = new LinkedHashMap<>();
    public static final Map<UUID, Integer> SWINGS = new ConcurrentHashMap<>();
    public static final Map<UUID, Recorder> RECORDERS = new HashMap<>();
    private static final String[] NAMES = {"Kenzo_", "xVoidz", "Mythic", "Lunar_Fox", "Raze", "Nightfall", "Drip", "Ghoul", "Pyro", "Zephyr", "Cobalt", "Viper"};
    private File styleDir;

    @Override public void onEnable() {
        I = this; styleDir = new File(getDataFolder(), "styles"); styleDir.mkdirs();
        getCommand("bot").setExecutor(this); getCommand("bot").setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
    }
    @Override public void onDisable() { new ArrayList<>(BOTS.values()).forEach(Bots::remove); }

    public static boolean isBot(Player p) { return ((CraftPlayer) p).getHandle() instanceof BotPlayer; }
    private static BotPlayer bot(Player p) { return isBot(p) ? (BotPlayer) ((CraftPlayer) p).getHandle() : null; }

    // ---------- lifecycle ----------
    public static BotPlayer spawn(BotPlayer.Spec s) {
        BotPlayer b = BotPlayer.create(s.name(), s.spawn(), s.skin());
        Player p = b.getBukkitEntity();
        p.setGameMode(GameMode.SURVIVAL); p.teleport(s.spawn());
        Kits.give(p, s.kind(), s.diff());
        b.spec = s; b.brain = new BotBrain(b, s.kind(), s.diff()); b.brain.style = s.style(); b.brain.walk = s.walk();
        BOTS.put(s.name().toLowerCase(), b);
        return b;
    }
    public static void remove(BotPlayer b) {
        BOTS.remove(b.spec.name().toLowerCase());
        MinecraftServer.getServer().getPlayerList().remove(b);
    }

    // ---------- events ----------
    @EventHandler public void onJoin(PlayerJoinEvent e) { if (isBot(e.getPlayer())) e.joinMessage(null); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { if (isBot(e.getPlayer())) e.quitMessage(null); }
    @EventHandler public void onSwing(PlayerAnimationEvent e) {
        SWINGS.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
        Recorder r = RECORDERS.get(e.getPlayer().getUniqueId()); if (r != null) r.swung = true;
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        BotPlayer b = bot(e.getPlayer()); if (b == null) return;
        e.deathMessage(null); e.getDrops().clear(); e.setDroppedExp(0);
        BotPlayer.Spec s = b.spec;
        getServer().getScheduler().runTaskLater(this, () -> { remove(b); spawn(s); }, 40L);
    }

    // ---------- commands ----------
    @Override public boolean onCommand(CommandSender snd, Command c, String l, String[] a) {
        if (a.length == 0) { snd.sendMessage("/bot spawn [count] [easy|normal|hard] [sword|axe|archer|mace]"); return true; }
        Player me = snd instanceof Player p ? p : null;
        switch (a[0].toLowerCase()) {
            case "spawn" -> {
                if (me == null) return true;
                int n = 1; Difficulty d = Difficulty.NORMAL; BotBrain.Kind k = BotBrain.Kind.SWORD;
                for (int i = 1; i < a.length; i++) {
                    try { n = Math.min(100, Integer.parseInt(a[i])); continue; } catch (NumberFormatException ignored) {}
                    try { d = Difficulty.valueOf(a[i].toUpperCase()); continue; } catch (IllegalArgumentException ignored) {}
                    try { k = BotBrain.Kind.valueOf(a[i].toUpperCase()); } catch (IllegalArgumentException ignored) {}
                }
                GameProfile skin = ((CraftPlayer) me).getHandle().getGameProfile();
                for (int i = 0; i < n; i++) {
                    Location loc = me.getLocation().add(me.getLocation().getDirection().setY(0).normalize().multiply(4))
                            .add((Math.random() - 0.5) * 4, 0, (Math.random() - 0.5) * 4);
                    loc.setYaw(me.getLocation().getYaw() + 180);
                    spawn(new BotPlayer.Spec(uniqueName(), loc, k, d, skin, null, false));
                }
                snd.sendMessage("Spawned " + n + " " + d + " " + k + " bot(s).");
            }
            case "remove" -> {
                if (a.length < 2) return true;
                if (a[1].equalsIgnoreCase("all")) new ArrayList<>(BOTS.values()).forEach(Bots::remove);
                else { BotPlayer b = BOTS.get(a[1].toLowerCase()); if (b != null) remove(b); }
            }
            case "list" -> snd.sendMessage("Bots: " + String.join(", ", BOTS.keySet()));
            case "difficulty", "kind", "walk", "style" -> {
                if (a.length < 3 && !a[0].equals("walk")) return true;
                String arg = a.length > 2 ? a[2] : "on";
                for (BotPlayer b : targets(a.length > 1 ? a[1] : "all")) {
                    BotPlayer.Spec s = b.spec; BotBrain br = b.brain;
                    switch (a[0].toLowerCase()) {
                        case "difficulty" -> { br.diff = Difficulty.valueOf(arg.toUpperCase()); Kits.give(b.getBukkitEntity(), br.kind, br.diff); }
                        case "kind" -> { br.kind = BotBrain.Kind.valueOf(arg.toUpperCase()); Kits.give(b.getBukkitEntity(), br.kind, br.diff); }
                        case "walk" -> br.walk = !arg.equalsIgnoreCase("off");
                        case "style" -> {
                            if (arg.equalsIgnoreCase("none")) br.style = null;
                            else try { br.style = Style.load(new File(styleDir, arg + ".json")); } catch (Exception ex) { snd.sendMessage("No such style."); return true; }
                        }
                    }
                    b.spec = new BotPlayer.Spec(s.name(), s.spawn(), br.kind, br.diff, s.skin(), br.style, br.walk);
                }
            }
            case "fight" -> { boolean on = a.length < 2 || !a[1].equalsIgnoreCase("off"); BOTS.values().forEach(b -> b.brain.fightBots = on); snd.sendMessage("Bots fight each other: " + on); }
            case "teach" -> {
                if (me == null || a.length < 2) return true;
                if (a[1].equalsIgnoreCase("start") && a.length > 2) {
                    Recorder r = new Recorder(me, a[2]); RECORDERS.put(me.getUniqueId(), r); r.start();
                    snd.sendMessage("Recording. Fight a bot or friend normally, then /bot teach stop.");
                } else if (a[1].equalsIgnoreCase("stop")) {
                    Recorder r = RECORDERS.remove(me.getUniqueId()); if (r == null) return true; r.stop();
                    try { r.style.save(new File(styleDir, r.name + ".json")); snd.sendMessage("Saved style '" + r.name + "' (" + r.style.samples.size() + " ticks). Use /bot style all " + r.name); }
                    catch (Exception ex) { snd.sendMessage("Save failed: " + ex.getMessage()); }
                } else if (a[1].equalsIgnoreCase("list")) {
                    String[] f = styleDir.list(); snd.sendMessage("Styles: " + (f == null ? "" : String.join(", ", f).replace(".json", "")));
                }
            }
            default -> snd.sendMessage("Unknown subcommand.");
        }
        return true;
    }
    private List<BotPlayer> targets(String n) {
        if (n.equalsIgnoreCase("all")) return new ArrayList<>(BOTS.values());
        BotPlayer b = BOTS.get(n.toLowerCase()); return b == null ? List.of() : List.of(b);
    }
    private String uniqueName() {
        for (int i = 0; i < 50; i++) {
            String n = NAMES[new Random().nextInt(NAMES.length)] + (new Random().nextInt(90) + 10);
            if (n.length() <= 16 && !BOTS.containsKey(n.toLowerCase())) return n;
        }
        return "Bot_" + System.nanoTime() % 100000;
    }
    @Override public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        if (a.length == 1) return List.of("spawn", "remove", "list", "difficulty", "kind", "walk", "fight", "teach", "style");
        if (a.length == 2 && a[0].equals("teach")) return List.of("start", "stop", "list");
        return List.of();
    }
}
