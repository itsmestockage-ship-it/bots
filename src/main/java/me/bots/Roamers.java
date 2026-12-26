package me.bots;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Natural bot spawning: keeps a small population of bots wandering the world near the players.
 * They get varied dispositions, skills, gear and modern PvP styles; well-equipped ones sometimes wear elytras.
 * Natural bots count separately from bots spawned with /bot or the GUI and are never removed when a camp resets.
 */
public final class Roamers {
    public static final Set<String> NATURAL = ConcurrentHashMap.newKeySet();
    private static final Random RND = new Random();

    private static long now() { return Bots.I == null ? 0 : Bots.I.getServer().getTickCount(); }
    public static int max() { return Bots.I == null ? 0 : Math.max(0, Bots.I.getConfig().getInt("natural-bots-max", 8)); }
    public static int count() {
        int n = 0;
        for (String name : NATURAL) if (Bots.BOTS.containsKey(name)) n++;
        return n;
    }
    public static boolean isNatural(BotPlayer b) { return b != null && b.botName != null && NATURAL.contains(b.botName.toLowerCase()); }

    /** Called by the world loop every 10 ticks; does its work once a second. */
    public static void tick() {
        long now = now();
        if (now % 20 != 0 || !Settings.on("natural-spawning") || Settings.on("paused") || Bots.I == null) return;
        List<Player> humans = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers())
            if (!Bots.isBot(p) && p.getGameMode() != GameMode.SPECTATOR) humans.add(p);
        if (humans.isEmpty()) return;

        int want = Math.min(max(), Math.min(24, 2 + humans.size() * 2));
        int alive = count();

        // Recycle roamers that wandered far from everyone (only if we need their slot, or they are really far).
        if (alive >= want) {
            for (BotPlayer b : new ArrayList<>(Bots.BOTS.values())) {
                if (b == null || !isNatural(b) || b.brain == null) continue;
                if (b.brain.inCombat()) continue;
                if (b.brain.camp != null) continue;
                Location l = b.getBukkitEntity().getLocation();
                boolean near = false;
                for (Player h : humans) if (h.getWorld().equals(l.getWorld()) && h.getLocation().distanceSquared(l) < 180 * 180) { near = true; break; }
                if (!near) { Bots.remove(b); alive--; }
                if (alive < want) break;
            }
        }

        // Spawn at most one new roamer at a time so the server isn't hit with a burst.
        if (alive < want && RND.nextDouble() < 0.35) {
            Player near = humans.get(RND.nextInt(humans.size()));
            Location spot = findSpot(near);
            if (spot != null) {
                Bots.SpawnReq r = new Bots.SpawnReq();
                r.disp = Disposition.random(RND);
                r.skill = Skill.random(RND);
                r.gear = Gear.randomFor(r.skill, RND);
                r.kind = Kind.random(RND);
                r.natural = true;
                if (Settings.on("combat-styles") && RND.nextDouble() < 0.75) r.style = CombatStyle.randomModern(RND);
                Bots.spawn(spot, r);
            }
        }
    }

    /** Finds a dry, safe standing spot in an already loaded chunk 30-100 blocks away from the player. */
    private static Location findSpot(Player near) {
        World w = near.getLocation().getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL && w.getEnvironment() != World.Environment.NETHER) return null;
        int bx = near.getLocation().getBlockX(), bz = near.getLocation().getBlockZ();
        for (int i = 0; i < 70; i++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = 32 + RND.nextInt(72);
            int x = bx + (int) Math.round(Math.cos(ang) * r);
            int z = bz + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = w.getHighestBlockYAt(x, z);
            Block floor = w.getBlockAt(x, y, z);
            if (!floor.getType().isSolid() || floor.isLiquid()) continue;
            Block a = w.getBlockAt(x, y + 1, z), b = w.getBlockAt(x, y + 2, z);
            if (!a.isPassable() || !b.isPassable() || a.isLiquid() || b.isLiquid()) continue;
            Location loc = new Location(w, x + 0.5, y + 1.05, z + 0.5);
            boolean bad = false;
            for (Player p : w.getPlayers())
                if (!Bots.isBot(p) && p.getLocation().distanceSquared(loc) < 24 * 24) { bad = true; break; }
            if (bad) continue;
            for (BotPlayer bot : Bots.BOTS.values())
                if (bot != null && bot.getBukkitEntity().getLocation().distanceSquared(loc) < 12 * 12) { bad = true; break; }
            if (!bad) return loc;
        }
        return null;
    }

    public static void clear() { NATURAL.clear(); }
}
