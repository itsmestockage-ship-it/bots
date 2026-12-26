package me.bots;

import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/**
 * Bandit camps in the overworld. A camp is a small fortified wooden shelter with a campfire and loot chest,
 * guarded by 2-4 bandit bots. Bandits hunt any player they spot who is not invisible, and call their camp
 * mates over. When a camp's guards are wiped out, new ones trickle back after a cooldown.
 */
public final class Bandits {
    public static final class Camp {
        public final World world;
        public final BlockPos center;   // ground level in the middle of the camp
        public final long createdAt = now();
        public final Set<String> members = new HashSet<>();
        public long lastSpawn = now();
        public Location chest;
        public Camp(World world, BlockPos center) { this.world = world; this.center = center; }
        public Location location() { return new Location(world, center.getX() + 0.5, center.getY() + 1, center.getZ() + 0.5); }
    }

    public static final List<Camp> ALL = new ArrayList<>();
    private static final Random RND = new Random();

    private static long now() { return Bots.I == null ? 0 : Bukkit.getCurrentTick(); }
    public static int maxCamps() { return Bots.I == null ? 2 : Math.max(0, Bots.I.getConfig().getInt("bandit-camps-max", 2)); }
    public static int aggroRange() { return Bots.I == null ? 40 : Math.max(12, Bots.I.getConfig().getInt("bandit-aggro-range", 40)); }
    public static int count() { return ALL.size(); }

    /** Called every 20 ticks. Maintains camp population and occasionally founds a new camp. */
    public static void tick() {
        long now = now();
        List<Player> humans = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) if (!Bots.isBot(p) && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) humans.add(p);
        if (humans.isEmpty()) return;
        if (!Settings.on("bandits") || Settings.on("paused")) return;

        // prune empty/deleted camps and reinforce existing ones
        for (Iterator<Camp> it = ALL.iterator(); it.hasNext(); ) {
            Camp c = it.next();
            if (c.world == null || !c.world.isChunkLoaded(c.center.getX() >> 4, c.center.getZ() >> 4)) { it.remove(); continue; }
            int guards = 0;
            for (Iterator<String> mi = c.members.iterator(); mi.hasNext(); ) {
                String n = mi.next();
                BotPlayer b = Bots.BOTS.get(n.toLowerCase());
                if (b != null && b.isAlive() && b.brain != null) guards++;
                else mi.remove();
            }
            int want = 2 + RND.nextInt(3);
            boolean someoneNear = false;
            for (Player p : humans) if (p.getWorld().equals(c.world) && p.getLocation().distanceSquared(c.location()) < 120 * 120) { someoneNear = true; break; }
            if (someoneNear && guards < want && now - c.lastSpawn > 400) {
                int n = Math.min(want - guards, 2);
                for (int i = 0; i < n; i++) spawnGuards(c, humans);
                c.lastSpawn = now;
            }
        }
        // found new camps up to the cap
        if (ALL.size() < maxCamps() && RND.nextDouble() < 0.06) {
            Player p = humans.get(RND.nextInt(humans.size()));
            if (generate(p) != null) Bots.debug("A bandit camp was built nearby.");
        }
    }

    /** Builds a camp in a loaded chunk away from players and other camps, then spawns its guards. */
    public static Camp generate(Player near) {
        if (!Settings.on("bandits") || ALL.size() >= maxCamps()) return null;
        Location base = near.getLocation();
        World w = base.getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL) return null;
        BlockPos spot = null;
        for (int tries = 0; tries < 120; tries++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = 45 + RND.nextInt(95);
            int cx = base.getBlockX() + (int) Math.round(Math.cos(ang) * r);
            int cz = base.getBlockZ() + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(cx >> 4, cz >> 4)) continue;
            Location cand = new Location(w, cx + 0.5, 0, cz + 0.5);
            if (cand.distance(w.getSpawnLocation()) < 60) continue;
            boolean bad = false;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!Bots.isBot(p) && p.getWorld().equals(w) && p.getLocation().distance(cand) < 38) { bad = true; break; }
            }
            if (bad) continue;
            for (Camp c : ALL) if (c.world.equals(w) && Math.hypot(c.center.getX() - cx, c.center.getZ() - cz) < 100) { bad = true; break; }
            if (bad) continue;
            int cy = w.getHighestBlockYAt(cx, cz);
            if (findFlat(w, cx, cy, cz)) { spot = new BlockPos(cx, cy, cz); break; }
        }
        if (spot == null) return null;
        Camp camp = new Camp(w, spot);
        build(camp);
        ALL.add(camp);
        spawnGuards(camp, Collections.emptyList());
        return camp;
    }

    private static boolean findFlat(World w, int cx, int cy, int cz) {
        for (int y = cy + 2; y >= cy - 4; y--) {
            boolean ok = true;
            for (int x = cx - 4; x <= cx + 4 && ok; x++)
                for (int z = cz - 4; z <= cz + 4; z++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (!b.getType().isSolid() || b.isLiquid()) { ok = false; break; }
                    Block top = w.getBlockAt(x, y + 1, z);
                    if (top.getType().isSolid() || top.isLiquid() || !top.isEmpty()) { ok = false; break; }
                    if (w.getBlockAt(x, y + 2, z).getType().isSolid()) { ok = false; break; }
                }
            if (ok) return true;
        }
        return false;
    }

    /** Raises a small palisade shelter: plank walls with a doorway, campfire, torches, fence posts and a loot chest. */
    private static void build(Camp c) {
        World w = c.world; int x0 = c.center.getX(), y0 = c.center.getY(), z0 = c.center.getZ();
        for (int x = x0 - 4; x <= x0 + 4; x++)
            for (int z = z0 - 4; z <= z0 + 4; z++) {
                boolean edge = Math.abs(x - x0) == 4 || Math.abs(z - z0) == 4;
                Block floor = w.getBlockAt(x, y0, z);
                if (edge) {
                    floor.setType((x + z) % 2 == 0 ? Material.OAK_LOG : Material.COBBLESTONE);
                    if (!(z == z0 + 4 && Math.abs(x - x0) <= 1)) {
                        w.getBlockAt(x, y0 + 1, z).setType(Material.SPRUCE_PLANKS);
                        if (Math.abs(x - x0) == 4 && Math.abs(z - z0) == 4)
                            w.getBlockAt(x, y0 + 2, z).setType(Material.OAK_FENCE);
                    }
                } else if (floor.getType() == Material.GRASS_BLOCK || floor.getType() == Material.DIRT || floor.getType() == Material.PODZOL) {
                    floor.setType(Material.COARSE_DIRT);
                }
            }
        // roof over the back half, open front so bandits can run out
        for (int x = x0 - 3; x <= x0 + 3; x++)
            for (int z = z0 - 3; z <= z0; z++) {
                Material roof = (x + z) % 3 == 0 ? Material.SPRUCE_PLANKS : Material.OAK_PLANKS;
                w.getBlockAt(x, y0 + 4, z).setType(roof);
            }
        w.getBlockAt(x0, y0 + 1, z0).setType(Material.CAMPFIRE);
        Block cf = w.getBlockAt(x0, y0 + 1, z0);
        if (cf.getBlockData() instanceof org.bukkit.block.data.type.Campfire cd) cd.setLit(true);
        for (int[] p : new int[][]{{-3, -3}, {3, -3}, {-3, 2}, {3, 2}}) {
            w.getBlockAt(x0 + p[0], y0 + 1, z0 + p[1]).setType(Material.OAK_FENCE);
            w.getBlockAt(x0 + p[0], y0 + 2, z0 + p[1]).setType(Material.TORCH);
        }
        w.getBlockAt(x0 - 2, y0 + 1, z0 - 2).setType(Material.CHEST);
        c.chest = new Location(w, x0 - 2, y0 + 1, z0 - 2);
        if (w.getBlockAt(x0 - 2, y0 + 1, z0 - 2).getState() instanceof Chest ch) {
            org.bukkit.inventory.Inventory iv = ch.getInventory();
            ItemStack sw = new ItemStack(Material.IRON_SWORD); sw.addUnsafeEnchantment(Enchantment.SHARPNESS, 2);
            iv.setItem(0, sw);
            iv.setItem(1, new ItemStack(Material.CROSSBOW));
            iv.setItem(2, new ItemStack(Material.ARROW, 24));
            iv.setItem(3, new ItemStack(Material.COOKED_BEEF, 8));
            iv.setItem(4, new ItemStack(Material.GOLDEN_APPLE, 2));
            iv.setItem(5, new ItemStack(Material.IRON_INGOT, 4 + RND.nextInt(8)));
            iv.setItem(6, new ItemStack(Material.EMERALD, 3 + RND.nextInt(9)));
            iv.setItem(7, new ItemStack(Material.WIND_CHARGE, 6));
            iv.setItem(8, new ItemStack(Material.WATER_BUCKET));
        }
        w.playSound(c.location(), Sound.BLOCK_CAMPFIRE_CRACKLE, 1f, 0.8f);
    }

    private static void spawnGuards(Camp c, List<Player> humans) {
        int n = 2 + RND.nextInt(2);
        for (int i = 0; i < n; i++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = 2 + RND.nextInt(3);
            Location loc = new Location(c.world, c.center.getX() + 0.5 + Math.cos(ang) * r, c.center.getY() + 1.05, c.center.getZ() + 0.5 + Math.sin(ang) * r);
            if (loc.getBlock().isPassable() && loc.clone().add(0, 1, 0).getBlock().isPassable()) {
                Bots.SpawnReq r2 = new Bots.SpawnReq();
                r2.disp = Disposition.HOSTILE;
                r2.skill = RND.nextDouble() < 0.35 ? Skill.GOOD : RND.nextBoolean() ? Skill.AVERAGE : Skill.NOOB;
                r2.gear = RND.nextDouble() < 0.3 ? Gear.IRON : Gear.LEATHER;
                r2.style = CombatStyle.randomModern(RND);
                r2.bandit = true;
                r2.camp = c;
                Bots.spawn(loc, r2);
            }
        }
    }

    /** Every bandit at this camp immediately hunts the player who was spotted. */
    public static void alert(Camp c, Player p) {
        if (c == null) return;
        for (String n : c.members) {
            BotPlayer b = Bots.BOTS.get(n.toLowerCase());
            if (b != null && b.brain != null && b.isAlive()) b.brain.spotBanditTarget(p);
        }
    }

    public static void clear() {
        ALL.clear();
        for (BotPlayer b : new ArrayList<>(Bots.BOTS.values())) if (b != null && b.brain != null && b.brain.bandit) Bots.remove(b);
    }
}
