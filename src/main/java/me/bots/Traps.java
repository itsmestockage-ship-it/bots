package me.bots;

import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

/**
 * Flat-ground traps for TRAPPER bots, modelled on the two litematics:
 *   28979 - "5x1 flat ground trap":  a straight 5-long 1-wide retracting floor strip
 *           (red-wool camo markings over the hidden piston/slime/honey bar).
 *   29228 - "pizza flat ground trap": a diagonal retracting floor line with a
 *           triangular red-wool wedge marking the trigger/panel area.
 *
 * Both are flat and invisible until they spring: the marked floor panels drop into a
 * hidden 5-deep shaft (with cobweb at the bottom), the owner rushes the victim in the
 * pit, and the floor re-extends afterwards so the trap can be reused.
 */
public final class Traps {
    public enum Style { STRAIGHT, PIZZA }
    public enum State { ARMED, TRIGGERED, SPENT }

    public static final class Trap {
        public final String owner;
        public final World world;
        public final Style style;
        public final BlockPos center;          // centre of the trigger/panel strip, y = surface floor level
        public final int dx, dz;               // unit direction along the 5-block strip
        public final BlockPos trigger;         // hidden plate/tripwire position
        public final List<BlockPos> panels = new ArrayList<>();   // retracting floor panels
        public final List<BlockPos> deco = new ArrayList<>();     // permanent hidden plate / camo blocks
        public final List<BlockPos> placed = new ArrayList<>();   // blocks added when sprung (webs)
        public State state = State.ARMED;
        public long plantedAt = now(), armedAt = now(), releaseAt, rearmAt;
        public UUID victim;

        Trap(String owner, World world, Style style, BlockPos center, int dx, int dz, BlockPos trigger) {
            this.owner = owner; this.world = world; this.style = style;
            this.center = center; this.dx = dx; this.dz = dz; this.trigger = trigger;
        }
        public Location location() { return new Location(world, center.getX() + 0.5, center.getY() + 1, center.getZ() + 0.5); }
    }

    public static final List<Trap> ALL = new ArrayList<>();
    private static final Random RND = new Random();

    private static long now() { return Bots.I == null ? 0 : Bukkit.getCurrentTick(); }
    public static int count() { return ALL.size(); }
    public static int armedCount() { int n = 0; for (Trap t : ALL) if (t.state == State.ARMED) n++; return n; }

    /** Plants up to two flat-ground traps in loaded chunks around a freshly spawned trapper. */
    public static void plantInitial(BotPlayer bot) {
        if (!Settings.on("traps") || !Settings.on("block-edit") || bot.brain == null) return;
        for (int i = 0; i < 2; i++) {
            Style style = (i == 0 || RND.nextBoolean()) ? Style.STRAIGHT : Style.PIZZA;
            BlockPos spot = findSpot(bot, 8 + i * 6, 52, style);
            if (spot == null) spot = findSpot(bot, 4, 28, style);
            if (spot == null) continue;
            Trap t = build(bot, spot, style);
            if (t != null) ALL.add(t);
        }
    }

    /** Flat grassy patch with clear air above, away from players and existing traps. */
    private static BlockPos findSpot(BotPlayer bot, int minR, int maxR, Style style) {
        Location base = bot.getBukkitEntity().getLocation();
        World w = base.getWorld();
        int bx = base.getBlockX(), bz = base.getBlockZ();
        int padR = style == Style.PIZZA ? 6 : 5;
        for (int tries = 0; tries < 160; tries++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = minR + RND.nextInt(Math.max(1, maxR - minR));
            int cx = bx + (int) Math.round(Math.cos(ang) * r);
            int cz = bz + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(cx >> 4, cz >> 4)) continue;
            int cy = w.getHighestBlockYAt(cx, cz);
            if (cy < 8 || cy > 240) continue;
            boolean flat = true;
            for (int x = cx - padR; x <= cx + padR && flat; x++)
                for (int z = cz - padR; z <= cz + padR; z++) {
                    Block floor = w.getBlockAt(x, cy, z);
                    if (!floor.getType().isSolid() || floor.isLiquid() || !isGround(floor.getType())) { flat = false; break; }
                    for (int y = 1; y <= 4; y++) {
                        Material m = w.getBlockAt(x, cy + y, z).getType();
                        if (m.isSolid() || m == Material.WATER || m == Material.LAVA) { flat = false; break; }
                    }
                }
            if (!flat) continue;
            boolean tooClose = false;
            for (Trap t : ALL) {
                if (!t.world.equals(w)) continue;
                if (Math.hypot(t.center.getX() - cx, t.center.getZ() - cz) < 12) { tooClose = true; break; }
            }
            if (tooClose) continue;
            for (Player p : w.getPlayers()) {
                if (Bots.isBot(p)) continue;
                if (Math.hypot(p.getLocation().getX() - (cx + 0.5), p.getLocation().getZ() - (cz + 0.5)) < 6) { tooClose = true; break; }
            }
            if (!tooClose) return new BlockPos(cx, cy, cz);
        }
        return null;
    }

    private static boolean isGround(Material m) {
        return m == Material.GRASS_BLOCK || m == Material.DIRT || m == Material.STONE
                || m == Material.COBBLESTONE || m == Material.PODZOL || m == Material.COARSE_DIRT;
    }

    /** Builds the underground shaft and the flat, red-wool marked retracting floor. */
    private static Trap build(BotPlayer bot, BlockPos c, Style style) {
        World w = bot.getBukkitEntity().getWorld();
        boolean axisX = RND.nextBoolean();
        int dx = axisX ? 1 : 0, dz = axisX ? 0 : 1;
        if (style == Style.PIZZA && RND.nextBoolean()) dx = -dx;   // diagonal either way
        BlockPos trigger = c.offset(-dx * 2, 0, -dz * 2);
        Trap t = new Trap(bot.botName, w, style, c, dx, dz, trigger);

        // The five retracting floor panels: straight along an axis, or a 5-block diagonal for pizza.
        for (int i = -2; i <= 2; i++) {
            int px, pz;
            if (style == Style.STRAIGHT) { px = c.getX() + dx * i; pz = c.getZ() + dz * i; }
            else { px = c.getX() + i; pz = c.getZ() + (i >= 0 ? i : 0); }   // diagonal staircase "wedge"
            Block b = w.getBlockAt(px, c.getY(), pz);
            t.panels.add(new BlockPos(px, c.getY(), pz));
        }

        // Underground camo: hidden pressure plate and a compact piston/slime camo bar.
        // Kept small so planting is fast and doesn't disturb the surrounding terrain.
        Block tp = w.getBlockAt(trigger.getX(), trigger.getY() - 1, trigger.getZ());
        tp.setType(Material.OAK_PRESSURE_PLATE);
        t.deco.add(new BlockPos(tp.getX(), tp.getY(), tp.getZ()));
        for (int i = -2; i <= 2; i++) {
            Block camo = w.getBlockAt(c.getX() + dx * i, c.getY() - 2, c.getZ() + dz * i);
            camo.setType(i % 2 == 0 ? Material.SLIME_BLOCK : Material.HONEY_BLOCK);
            t.deco.add(new BlockPos(camo.getX(), camo.getY(), camo.getZ()));
        }
        Block piston = w.getBlockAt(c.getX() - dx * 3, c.getY() - 2, c.getZ() - dz * 3);
        piston.setType(Material.STICKY_PISTON);
        t.deco.add(new BlockPos(piston.getX(), piston.getY(), piston.getZ()));

        // Visible flat-ground red-wool markings copied from the schematics:
        // 5x1 = three parallel 5-long red stripes; pizza = a diagonal red wedge.
        if (style == Style.STRAIGHT) {
            for (int stripe : new int[]{-2, 1, 2})
                for (int i = -2; i <= 2; i++)
                    w.getBlockAt(c.getX() + dx * i - dz * stripe, c.getY(), c.getZ() + dz * i + dx * stripe)
                            .setType(Material.RED_WOOL);
        } else {
            for (int i = -2; i <= 2; i++)
                for (int k = 0; k <= 2 - Math.abs(i); k++)
                    w.getBlockAt(c.getX() + i - k * dz, c.getY(), c.getZ() + (i >= 0 ? i : 0) + k * dx)
                            .setType(Material.RED_WOOL);
        }
        w.playSound(t.location(), Sound.BLOCK_PISTON_EXTEND, 0.7f, 1.1f);
        return t;
    }

    /** Best armed trap within reach of a bot, used for baiting. */
    public static Trap nearest(BotPlayer bot, double maxDist) {
        Trap best = null; double bd = maxDist * maxDist;
        Location l = bot.getBukkitEntity().getLocation();
        for (Trap t : ALL) {
            if (t.state != State.ARMED || !t.world.equals(l.getWorld())) continue;
            if (!t.owner.equals(bot.botName)) continue;
            double d = l.distanceSquared(t.location());
            if (d < bd) { bd = d; best = t; }
        }
        return best;
    }

    /** An armed trap that a player is near, so a bot can try to herd them onto the marked strip. */
    public static Trap nearPlayer(Player p, double maxDist) {
        Trap best = null; double bd = maxDist * maxDist;
        for (Trap t : ALL) {
            if (t.state != State.ARMED || !t.world.equals(p.getWorld())) continue;
            double d = p.getLocation().distanceSquared(t.location());
            if (d < bd) { bd = d; best = t; }
        }
        return best;
    }

    public static void tick() {
        long now = now();
        for (Iterator<Trap> it = ALL.iterator(); it.hasNext(); ) {
            Trap t = it.next();
            BotPlayer owner = Bots.BOTS.get(t.owner.toLowerCase());
            if (owner == null || !owner.isAlive() || owner.brain == null || !t.world.equals(owner.getBukkitEntity().getWorld())) {
                if (t.state == State.TRIGGERED) close(t);
                it.remove();
                continue;
            }
            if (t.state == State.TRIGGERED) {
                Player v = t.victim == null ? null : Bukkit.getPlayer(t.victim);
                if (now >= t.releaseAt || v == null || !v.isValid() || v.isDead()
                        || !t.world.equals(v.getWorld()) || v.getLocation().distanceSquared(t.location()) > 100) {
                    close(t);
                    t.state = State.SPENT;
                    t.rearmAt = now + 900 + RND.nextInt(600);
                    t.victim = null;
                    owner.brain.trapDone();
                }
                continue;
            }
            if (t.state == State.SPENT) {
                if (now >= t.rearmAt && !Settings.on("paused")) {
                    t.state = State.ARMED;
                    t.armedAt = now;
                }
                continue;
            }
            if (!Settings.on("traps") || !Settings.on("block-edit") || Settings.on("paused") || now - t.armedAt < 80) continue;
            if (owner.getBukkitEntity().getLocation().distanceSquared(t.location()) > 30 * 30) continue;
            if (owner.getBukkitEntity().isHandRaised()) continue;
            Player victim = null;
            for (Player p : t.world.getPlayers()) {
                if (Bots.isBot(p) || p.getGameMode() == GameMode.SPECTATOR || p.isInvulnerable()
                        || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) continue;
                if (onPad(p, t)) { victim = p; break; }
            }
            if (victim == null) continue;
            double score = chanceScore(owner, t, victim);
            if (RND.nextDouble() < score) spring(t, owner, victim);
        }
    }

    public static boolean onPadPublic(Player p, Trap t) { return onPad(p, t); }

    /** True when the player is standing on the marked/retracting flat-ground strip. */
    private static boolean onPad(Player p, Trap t) {
        Location l = p.getLocation();
        if (l.getY() < t.center.getY() + 0.7 || l.getY() > t.center.getY() + 2.2) return false;
        for (BlockPos bp : t.panels) {
            if (Math.abs(l.getX() - (bp.getX() + 0.5)) <= 0.85 && Math.abs(l.getZ() - (bp.getZ() + 0.5)) <= 0.85)
                return true;
        }
        return false;
    }

    /** Higher when the victim is unprepared and the owner is close enough to follow up the trap. */
    private static double chanceScore(BotPlayer owner, Trap t, Player victim) {
        double s = 0.05 + owner.brain.skill.ordinal() * 0.03;
        if (!victim.isSprinting()) s += 0.05;
        if (victim.getLocation().getY() - t.center.getY() - 1 < 0.35) s += 0.05;
        double d = owner.getBukkitEntity().getLocation().distance(victim.getLocation());
        if (d < 12) s += 0.10;
        else if (d > 28) s *= 0.2;
        if (owner.hasLineOfSight(((CraftEntity) victim).getHandle())) s += 0.05;
        if (victim.isBlocking()) s *= 0.4;
        int others = 0;
        for (Player p : t.world.getPlayers()) if (!Bots.isBot(p) && p != victim && p.getLocation().distanceSquared(t.location()) < 100) others++;
        if (others > 0) s *= 0.4;
        return Math.min(0.45, s);
    }

    /** Springs the hidden plate: retracts the 5 floor panels, drops the victim into the shaft, webs the bottom. */
    private static void spring(Trap t, BotPlayer owner, Player victim) {
        World w = t.world;
        Location soundAt = new Location(w, t.trigger.getX() + 0.5, t.trigger.getY(), t.trigger.getZ() + 0.5);
        w.playSound(soundAt, Sound.BLOCK_LEVER_CLICK, 0.9f, 1.0f);
        w.playSound(t.location(), Sound.BLOCK_PISTON_CONTRACT, 1f, 0.9f);
        for (BlockPos p : t.panels) {
            Block b = w.getBlockAt(p.getX(), p.getY(), p.getZ());
            if (b.getType() != Material.AIR) b.setType(Material.AIR);
        }
        // A web at the bottom of the pit keeps the victim from simply jumping straight out.
        for (int i = -2; i <= 2; i++) {
            int x = t.center.getX() + (t.style == Style.STRAIGHT ? t.dx * i : i);
            int z = t.center.getZ() + (t.style == Style.STRAIGHT ? t.dz * i : (i >= 0 ? i : 0));
            Block bottom = w.getBlockAt(x, t.center.getY() - 4, z);
            bottom.setType(Material.COBWEB);
            t.placed.add(new BlockPos(bottom.getX(), bottom.getY(), bottom.getZ()));
        }
        t.state = State.TRIGGERED;
        t.victim = victim.getUniqueId();
        t.releaseAt = now() + 260;
        owner.brain.trapPulled(victim, t);
        Bots.debug(owner.botName + " sprang " + (t.style == Style.PIZZA ? "pizza" : "5x1") + " flatground trap on " + victim.getName());
    }

    /** Re-extends the floor panels and clears the pit webs, leaving the flat ground camo intact. */
    private static void close(Trap t) {
        for (BlockPos p : t.placed) {
            Block b = t.world.getBlockAt(p.getX(), p.getY(), p.getZ());
            if (b.getType() == Material.COBWEB) b.setType(Material.AIR);
        }
        t.placed.clear();
        for (BlockPos p : t.panels) {
            Block b = t.world.getBlockAt(p.getX(), p.getY(), p.getZ());
            if (b.isEmpty()) b.setType(Material.RED_WOOL);
        }
        t.world.playSound(t.location(), Sound.BLOCK_PISTON_EXTEND, 0.9f, 1.0f);
    }

    /** Removes traps belonging to a bot (or all traps when null) and cleans up active pits. */
    public static void remove(String owner) {
        for (Iterator<Trap> it = ALL.iterator(); it.hasNext(); ) {
            Trap t = it.next();
            if (owner == null || t.owner.equalsIgnoreCase(owner)) {
                if (t.state == State.TRIGGERED) close(t);
                it.remove();
            }
        }
    }

    public static void clear() { remove(null); }
}
