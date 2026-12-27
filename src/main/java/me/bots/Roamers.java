package me.bots;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.Random;

/**
 * Natural bot spawning: keeps a small, spread-out population of bots wandering near players.
 * Rare items stay rare and strong bots are uncommon.
 */
public final class Roamers {
    public static final java.util.Set<String> NATURAL = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Random RND = new Random();

    private static long now() { return Bots.I == null ? 0 : Bukkit.getCurrentTick(); }
    public static int max() { return Bots.I == null ? 0 : Math.max(0, Bots.I.getConfig().getInt("natural-bots-max", 4)); }
    public static int count() {
        int n = 0;
        for (String name : NATURAL) if (Bots.BOTS.containsKey(name.toLowerCase())) n++;
        return n;
    }
    public static boolean isNatural(BotPlayer b) { return b != null && b.botName != null && NATURAL.contains(b.botName.toLowerCase()); }

    /** Called by the world loop every 10 ticks; does its work once a second. */
    public static void tick() {
        long now = now();
        if (now % 40 != 0 || !Settings.on("natural-spawning") || Settings.on("paused") || Bots.I == null) return;
        java.util.List<Player> humans = new java.util.ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers())
            if (!Bots.isBot(p) && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) humans.add(p);
        if (humans.isEmpty()) return;

        int want = Math.min(max(), 1 + humans.size()); // small and not overwhelming
        int alive = count();

        // Recycle roamers that wandered far from everyone.
        if (alive >= want) {
            for (BotPlayer b : new java.util.ArrayList<>(Bots.BOTS.values())) {
                if (b == null || !isNatural(b) || b.brain == null) continue;
                if (b.brain.inCombat() || b.brain.camp != null) continue;
                Location l = b.getBukkitEntity().getLocation();
                boolean near = false;
                for (Player h : humans) if (h.getWorld().equals(l.getWorld()) && h.getLocation().distanceSquared(l) < 220 * 220) { near = true; break; }
                if (!near) { Bots.remove(b); alive--; }
                if (alive < want) break;
            }
        }

        // Spawn at most one new roamer at a time and only sometimes.
        if (alive < want && RND.nextDouble() < 0.12) {
            Player near = humans.get(RND.nextInt(humans.size()));
            Location spot = findSpot(near);
            if (spot != null) {
                Bots.SpawnReq r = new Bots.SpawnReq();
                r.disp = Disposition.random(RND);
                r.skill = rollSkill();
                r.gear = Gear.randomFor(r.skill, RND);
                r.kind = Kind.random(RND);
                r.natural = true;
                if (Settings.on("combat-styles") && RND.nextDouble() < 0.45) r.style = CombatStyle.randomModern(RND);
                // rare stacked roamers, only when skill/gear rolled high
                if (r.skill.ordinal() >= 2 && r.gear.ordinal() >= 3 && RND.nextDouble() < 0.08) r.gear = Gear.DIAMOND;
                Bots.spawn(spot, r);
            }
        }
    }

    private static Skill rollSkill() {
        double x = RND.nextDouble();
        if (x < 0.45) return Skill.NOOB;
        if (x < 0.80) return Skill.AVERAGE;
        if (x < 0.96) return Skill.GOOD;
        return Skill.PRO;
    }

    /** Finds a dry, safe standing spot in an already loaded chunk 45-120 blocks away from the player. */
    private static Location findSpot(Player near) {
        World w = near.getLocation().getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL && w.getEnvironment() != World.Environment.NETHER) return null;
        int bx = near.getLocation().getBlockX(), bz = near.getLocation().getBlockZ();
        for (int i = 0; i < 70; i++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = 45 + RND.nextInt(80);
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
                if (!Bots.isBot(p) && p.getLocation().distanceSquared(loc) < 40 * 40) { bad = true; break; }
            if (bad) continue;
            for (BotPlayer bot : Bots.BOTS.values())
                if (bot != null && bot.getBukkitEntity().getLocation().distanceSquared(loc) < 28 * 28) { bad = true; break; }
            if (!bad) return loc;
        }
        return null;
    }

    public static void clear() { NATURAL.clear(); }
}
