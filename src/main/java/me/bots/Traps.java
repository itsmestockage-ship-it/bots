package me.bots;

import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Powerable;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

/**
 * 5x5 flat-ground traps for TRAPPER bots. Two traps are planted in loaded chunks when a trapper spawns.
 * The pad is marked with a dark border, a pressure plate in the middle and a lever on a post beside it.
 * When a player steps onto the pad and the owner has a good opportunity, the bot pulls the lever:
 * cobblestone walls rise around the pad (with a gap on the bot's side), cobwebs drop at the victim's
 * feet, and the bot rushes in to finish them. Traps re-arm after a while so they keep being useful.
 */
public final class Traps {
    public static final class Trap {
        public final String owner;
        public final World world;
        public final BlockPos center;      // centre of the 5x5 pad, y = floor level
        public final BlockPos lever;
        public final List<BlockPos> placed = new ArrayList<>();   // blocks added when the trap was pulled
        public State state = State.ARMED;
        public long plantedAt = now(), armedAt = now(), releaseAt, rearmAt;
        public UUID victim;

        Trap(String owner, World world, BlockPos center, BlockPos lever) {
            this.owner = owner; this.world = world; this.center = center; this.lever = lever;
        }
        public Location location() { return new Location(world, center.getX() + 0.5, center.getY() + 1, center.getZ() + 0.5); }
    }
    public enum State { ARMED, TRIGGERED, SPENT }

    public static final List<Trap> ALL = new ArrayList<>();
    private static final Random RND = new Random();
    private static final int RADIUS = 2;   // 5x5

    private static long now() { return Bots.I == null ? 0 : Bukkit.getCurrentTick(); }
    public static int count() { return ALL.size(); }
    public static int armedCount() { int n = 0; for (Trap t : ALL) if (t.state == State.ARMED) n++; return n; }

    /** Plants up to two traps in loaded chunks around a freshly spawned trapper. */
    public static void plantInitial(BotPlayer bot) {
        if (!Settings.on("traps") || !Settings.on("block-edit") || bot.brain == null) return;
        for (int i = 0; i < 2; i++) {
            BlockPos spot = findSpot(bot, 8 + i * 6, 52);
            if (spot == null) spot = findSpot(bot, 4, 28);
            if (spot == null) break;
            Trap t = build(bot, spot);
            if (t != null) ALL.add(t);
        }
    }

    /** Finds a naturally flat 5x5 patch of solid ground with 3 blocks of air above, in a loaded chunk. */
    private static BlockPos findSpot(BotPlayer bot, int minR, int maxR) {
        Location base = bot.getBukkitEntity().getLocation();
        World w = base.getWorld();
        int bx = base.getBlockX(), by = base.getBlockY(), bz = base.getBlockZ();
        for (int tries = 0; tries < 140; tries++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = minR + RND.nextInt(Math.max(1, maxR - minR));
            int cx = bx + (int) Math.round(Math.cos(ang) * r);
            int cz = bz + (int) Math.round(Math.sin(ang) * r);
            int cy = by + RND.nextInt(9) - 4;
            if (!w.isChunkLoaded(cx >> 4, cz >> 4)) continue;
            // snap to nearby ground level
            cy = w.getHighestBlockYAt(cx, cz);
            boolean flat = true;
            for (int x = cx - RADIUS; x <= cx + RADIUS && flat; x++)
                for (int z = cz - RADIUS; z <= cz + RADIUS; z++) {
                    Block floor = w.getBlockAt(x, cy, z);
                    if (!floor.getType().isSolid() || floor.isLiquid()) { flat = false; break; }
                    if (isPadBlock(floor.getType())) { flat = false; break; }
                    for (int y = 1; y <= 3; y++) {
                        Material m = w.getBlockAt(x, cy + y, z).getType();
                        if (m.isSolid() || m == Material.WATER || m == Material.LAVA) { flat = false; break; }
                    }
                }
            if (!flat) continue;
            boolean tooClose = false;
            for (Trap t : ALL) {
                if (!t.world.equals(w)) continue;
                if (Math.hypot(t.center.getX() - cx, t.center.getZ() - cz) < 10) { tooClose = true; break; }
            }
            if (tooClose) continue;
            for (Player p : w.getPlayers()) {
                if (Bots.isBot(p)) continue;
                if (Math.hypot(p.getLocation().getX() - (cx + 0.5), p.getLocation().getZ() - (cz + 0.5)) < 5) { tooClose = true; break; }
            }
            if (!tooClose) return new BlockPos(cx, cy, cz);
        }
        return null;
    }

    private static boolean isPadBlock(Material m) {
        return m == Material.STONE_PRESSURE_PLATE || m == Material.LEVER || m == Material.POLISHED_BLACKSTONE
                || m == Material.POLISHED_DEEPSLATE || m == Material.OAK_FENCE || m == Material.COBWEB;
    }

    /** Builds the 5x5 pad: dark border, pressure plate in the middle, lever on a post at the edge. */
    private static Trap build(BotPlayer bot, BlockPos c) {
        Player me = bot.getBukkitEntity();
        World w = me.getWorld();
        Material border = me.getInventory().contains(Material.POLISHED_BLACKSTONE) ? Material.POLISHED_BLACKSTONE
                : me.getInventory().contains(Material.POLISHED_DEEPSLATE) ? Material.POLISHED_DEEPSLATE : Material.COBBLESTONE;
        for (int dx = -RADIUS; dx <= RADIUS; dx++)
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (Math.abs(dx) == RADIUS || Math.abs(dz) == RADIUS) {
                    Block b = w.getBlockAt(c.getX() + dx, c.getY(), c.getZ() + dz);
                    if (b.getType() != border) b.setType(border);
                }
            }
        w.getBlockAt(c.getX(), c.getY(), c.getZ()).setType(Material.STONE_PRESSURE_PLATE);
        Block post = w.getBlockAt(c.getX() + RADIUS + 1, c.getY(), c.getZ());
        post.setType(Material.OAK_FENCE);
        Block lever = w.getBlockAt(c.getX() + RADIUS + 1, c.getY() + 1, c.getZ());
        lever.setType(Material.LEVER);
        w.playSound(new Location(w, c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5), Sound.BLOCK_STONE_PLACE, 0.8f, 1f);
        return new Trap(bot.botName, w, c, new BlockPos(c.getX() + RADIUS + 1, c.getY() + 1, c.getZ()));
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

    /** An armed trap that a player is near, so a bot can try to herd them onto the pad. */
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
                if (t.state == State.TRIGGERED) clearWalls(t);
                it.remove();
                continue;
            }
            if (t.state == State.TRIGGERED) {
                Player v = t.victim == null ? null : Bukkit.getPlayer(t.victim);
                if (now >= t.releaseAt || v == null || !v.isValid() || v.isDead()
                        || !t.world.equals(v.getWorld()) || v.getLocation().distanceSquared(t.location()) > 100) {
                    clearWalls(t);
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
                    t.world.playSound(new Location(t.world, t.lever.getX() + 0.5, t.lever.getY(), t.lever.getZ() + 0.5), Sound.BLOCK_LEVER_CLICK, 0.7f, 1.1f);
                }
                continue;
            }
            if (!Settings.on("traps") || !Settings.on("block-edit") || Settings.on("paused") || now - t.armedAt < 80) continue;
            if (owner.getBukkitEntity().getLocation().distanceSquared(t.location()) > 30 * 30) continue;
            if (owner.getBukkitEntity().isHandRaised()) continue;
            // Who is on the pad? Only real, living, non-invisible players count.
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

    private static boolean onPad(Player p, Trap t) {
        Location l = p.getLocation();
        return Math.abs(l.getX() - (t.center.getX() + 0.5)) <= RADIUS + 0.2
                && Math.abs(l.getZ() - (t.center.getZ() + 0.5)) <= RADIUS + 0.2
                && l.getY() >= t.center.getY() + 0.8 && l.getY() <= t.center.getY() + 2.2;
    }

    /** Higher when the victim is unprepared and the owner is close enough to follow up the trap. */
    private static double chanceScore(BotPlayer owner, Trap t, Player victim) {
        double s = 0.02 + owner.brain.skill.ordinal() * 0.025;
        if (!victim.isSprinting()) s += 0.04;
        if (victim.getLocation().getY() - t.center.getY() - 1 < 0.35) s += 0.03;   // standing on the pad, not jumping
        double d = owner.getBukkitEntity().getLocation().distance(victim.getLocation());
        if (d < 12) s += 0.08;
        else if (d > 28) s *= 0.2;
        if (owner.hasLineOfSight(((CraftEntity) victim).getHandle())) s += 0.05;
        if (victim.isBlocking()) s *= 0.35;
        int others = 0;
        for (Player p : t.world.getPlayers()) if (!Bots.isBot(p) && p != victim && p.getLocation().distanceSquared(t.location()) < 100) others++;
        if (others > 0) s *= 0.4;
        return Math.min(0.35, s);
    }

    /** Pulls the lever: raises a 5x5 cage with a gap on the owner's side and drops cobwebs on the victim. */
    private static void spring(Trap t, BotPlayer owner, Player victim) {
        World w = t.world;
        Player me = owner.getBukkitEntity();
        Material wall = me.getInventory().contains(Material.COBBLESTONE) ? Material.COBBLESTONE : Material.STONE;
        Location le = new Location(w, t.lever.getX() + 0.5, t.lever.getY(), t.lever.getZ() + 0.5);
        w.playSound(le, Sound.BLOCK_LEVER_CLICK, 1f, 0.9f);
        Block lb = w.getBlockAt(t.lever.getX(), t.lever.getY(), t.lever.getZ());
        if (lb.getBlockData() instanceof Powerable pd) { pd.setPowered(true); lb.setBlockData(pd); }
        // Which side should stay open so the bot can reach in?
        double dx = me.getLocation().getX() - (t.center.getX() + 0.5), dz = me.getLocation().getZ() - (t.center.getZ() + 0.5);
        int gapX = Math.abs(dx) >= Math.abs(dz) ? (int) Math.signum(dx) * RADIUS : 0;
        int gapZ = gapX == 0 ? (int) Math.signum(dz) * RADIUS : 0;
        for (int dx2 = -RADIUS; dx2 <= RADIUS; dx2++)
            for (int dz2 = -RADIUS; dz2 <= RADIUS; dz2++) {
                boolean edge = Math.abs(dx2) == RADIUS || Math.abs(dz2) == RADIUS;
                if (!edge || (dx2 == gapX && dz2 == gapZ)) continue;
                for (int y = 1; y <= 3; y++) {
                    Block b = w.getBlockAt(t.center.getX() + dx2, t.center.getY() + y, t.center.getZ() + dz2);
                    if (b.isEmpty() || b.isReplaceable()) {
                        b.setType(wall);
                        t.placed.add(new BlockPos(b.getX(), b.getY(), b.getZ()));
                    }
                }
            }
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) {
                Block b = w.getBlockAt(t.center.getX() + x, t.center.getY() + 1, t.center.getZ() + z);
                if (b.isEmpty() || b.isReplaceable()) { b.setType(Material.COBWEB); t.placed.add(new BlockPos(b.getX(), b.getY(), b.getZ())); }
            }
        w.playSound(t.location(), Sound.BLOCK_STONE_PLACE, 1f, 0.8f);
        t.state = State.TRIGGERED;
        t.victim = victim.getUniqueId();
        t.releaseAt = now() + 320;
        owner.brain.trapPulled(victim, t);
        Bots.debug(owner.botName + " pulled 5x5 trap on " + victim.getName());
    }

    private static void clearWalls(Trap t) {
        for (BlockPos p : t.placed) {
            Block b = t.world.getBlockAt(p.getX(), p.getY(), p.getZ());
            Material m = b.getType();
            if (m == Material.COBBLESTONE || m == Material.STONE || m == Material.COBWEB) b.setType(Material.AIR);
        }
        t.placed.clear();
        Block lb = t.world.getBlockAt(t.lever.getX(), t.lever.getY(), t.lever.getZ());
        if (lb.getType() == Material.LEVER && lb.getBlockData() instanceof Powerable pd) {
            pd.setPowered(false); lb.setBlockData(pd);
        }
    }

    /** Removes traps belonging to a bot (or all traps when null) and cleans up active cages. */
    public static void remove(String owner) {
        for (Iterator<Trap> it = ALL.iterator(); it.hasNext(); ) {
            Trap t = it.next();
            if (owner == null || t.owner.equalsIgnoreCase(owner)) {
                if (t.state == State.TRIGGERED) clearWalls(t);
                it.remove();
            }
        }
    }

    public static void clear() { remove(null); }
}

