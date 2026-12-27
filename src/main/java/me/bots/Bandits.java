package me.bots;

import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

import java.util.*;

/**
 * Bandit camps in the overworld. Rare, hand-built shelters with a campfire, loot, and scattered banners.
 * Guards spawn as a group, wear matching banner shields (sometimes matching trims), and don't attack on sight:
 * they stare, close in, then jump. Sometimes you'll run into a small bandit patrol with no camp at all.
 */
public final class Bandits {
    public static final class Camp {
        public final World world;
        public final BlockPos center;   // ground level in the middle of the camp
        public final long createdAt = now();
        public final Set<String> members = new HashSet<>();
        public long lastSpawn = now();
        public boolean spawnedGroup;
        public Location chest;
        public final DyeColor bannerColor;
        public final List<Pattern> bannerPatterns;
        public final TrimMaterial trimMaterial;
        public final TrimPattern trimPattern;
        public Camp(World world, BlockPos center, DyeColor bannerColor, List<Pattern> bannerPatterns,
                    TrimMaterial trimMaterial, TrimPattern trimPattern) {
            this.world = world; this.center = center; this.bannerColor = bannerColor;
            this.bannerPatterns = bannerPatterns; this.trimMaterial = trimMaterial; this.trimPattern = trimPattern;
        }
        public Location location() { return new Location(world, center.getX() + 0.5, center.getY() + 1, center.getZ() + 0.5); }
    }

    public static final List<Camp> ALL = new ArrayList<>();
    private static final Random RND = new Random();

    private static long now() { return Bots.I == null ? 0 : Bukkit.getCurrentTick(); }
    public static int maxCamps() { return Bots.I == null ? 1 : Math.max(0, Bots.I.getConfig().getInt("bandit-camps-max", 1)); }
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
            boolean someoneNear = false;
            for (Player p : humans) if (p.getWorld().equals(c.world) && p.getLocation().distanceSquared(c.location()) < 160 * 160) { someoneNear = true; break; }
            // Camps are a fixed group, not an endless spawner. Only a rare late reinforcement when wiped out.
            if (someoneNear && guards == 0 && c.spawnedGroup && now - c.lastSpawn > 24000 && RND.nextDouble() < 0.05) {
                spawnGuards(c, 2 + RND.nextInt(2));
                c.lastSpawn = now;
            }
        }
        // found new camps very rarely
        if (ALL.size() < maxCamps() && RND.nextDouble() < 0.008) {
            Player p = humans.get(RND.nextInt(humans.size()));
            if (generate(p) != null) Bots.debug("A bandit camp was built nearby.");
        }
        // sometimes a small roaming patrol with no camp
        if (RND.nextDouble() < 0.01) spawnRoamingPatrol(humans);
    }

    /** Builds a camp in a loaded chunk away from players and other camps, then spawns its guards. */
    public static Camp generate(Player near) {
        if (!Settings.on("bandits") || ALL.size() >= maxCamps()) return null;
        Location base = near.getLocation();
        World w = base.getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL) return null;
        BlockPos spot = null;
        for (int tries = 0; tries < 140; tries++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = 110 + RND.nextInt(180);
            int cx = base.getBlockX() + (int) Math.round(Math.cos(ang) * r);
            int cz = base.getBlockZ() + (int) Math.round(Math.sin(ang) * r);
            if (!w.isChunkLoaded(cx >> 4, cz >> 4)) continue;
            Location cand = new Location(w, cx + 0.5, 0, cz + 0.5);
            if (cand.distance(w.getSpawnLocation()) < 140) continue;
            boolean bad = false;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!Bots.isBot(p) && p.getWorld().equals(w) && p.getLocation().distance(cand) < 80) { bad = true; break; }
            }
            if (bad) continue;
            for (Camp c : ALL) if (c.world.equals(w) && Math.hypot(c.center.getX() - cx, c.center.getZ() - cz) < 320) { bad = true; break; }
            if (bad) continue;
            int cy = w.getHighestBlockYAt(cx, cz);
            if (findFlat(w, cx, cy, cz)) { spot = new BlockPos(cx, cy, cz); break; }
        }
        if (spot == null) return null;
        Camp camp = new Camp(w, spot, randomBannerColor(), randomPatterns(), randomTrimMat(), randomTrimPat());
        build(camp);
        ALL.add(camp);
        spawnGuards(camp, 3 + RND.nextInt(2));
        camp.spawnedGroup = true;
        return camp;
    }

    private static boolean findFlat(World w, int cx, int cy, int cz) {
        for (int y = cy + 2; y >= cy - 4; y--) {
            boolean ok = true;
            int solid = 0;
            for (int x = cx - 6; x <= cx + 6 && ok; x++)
                for (int z = cz - 6; z <= cz + 6; z++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (!b.getType().isSolid() || b.isLiquid()) { ok = false; break; }
                    Material m = b.getType();
                    if (m == Material.GRASS_BLOCK || m == Material.DIRT || m == Material.STONE || m == Material.SAND
                            || m == Material.GRAVEL || m == Material.COARSE_DIRT || m == Material.PODZOL) solid++;
                    Block top = w.getBlockAt(x, y + 1, z);
                    if (top.isLiquid()) { ok = false; break; }
                    if (top.getType().isSolid() && top.getType() != Material.SHORT_GRASS && top.getType() != Material.TALL_GRASS
                            && top.getType() != Material.FERN && top.getType() != Material.LARGE_FERN) { ok = false; break; }
                    if (w.getBlockAt(x, y + 2, z).getType().isSolid()) { ok = false; break; }
                }
            if (ok && solid > 50) return true;
        }
        return false;
    }

    /** Raises a small but deliberate camp with variety. */
    private static void build(Camp c) {
        World w = c.world; int x0 = c.center.getX(), y0 = c.center.getY(), z0 = c.center.getZ();
        int variant = RND.nextInt(3);
        Material log = pick(new Material[]{Material.SPRUCE_LOG, Material.DARK_OAK_LOG, Material.OAK_LOG});
        Material planks = pick(new Material[]{Material.SPRUCE_PLANKS, Material.DARK_OAK_PLANKS, Material.OAK_PLANKS});
        Material fence = pick(new Material[]{Material.SPRUCE_FENCE, Material.DARK_OAK_FENCE, Material.OAK_FENCE});
        Material slab = pick(new Material[]{Material.SPRUCE_SLAB, Material.DARK_OAK_SLAB, Material.OAK_SLAB});

        // clear soft clutter in footprint
        for (int x = x0 - 7; x <= x0 + 7; x++)
            for (int z = z0 - 7; z <= z0 + 7; z++)
                for (int y = y0 + 1; y <= y0 + 6; y++) {
                    Block b = w.getBlockAt(x, y, z);
                    Material m = b.getType();
                    if (m == Material.SHORT_GRASS || m == Material.TALL_GRASS || m == Material.FERN || m == Material.LARGE_FERN
                            || m.name().endsWith("_SAPLING") || m.name().endsWith("_FLOWER") || m == Material.DEAD_BUSH) b.setType(Material.AIR, false);
                }

        // ground patch / path
        for (int x = x0 - 6; x <= x0 + 6; x++)
            for (int z = z0 - 6; z <= z0 + 6; z++) {
                double d = Math.hypot(x - x0, z - z0);
                Block floor = w.getBlockAt(x, y0, z);
                if (d <= 5.8 && floor.getType().isSolid() && !floor.isLiquid()) {
                    if (d > 4.3 && RND.nextDouble() < 0.35) setBlock(w, x, y0, z, Material.COBBLESTONE);
                    else if (d > 2.2 && RND.nextDouble() < 0.20) setBlock(w, x, y0, z, Material.COARSE_DIRT);
                    else if (floor.getType() == Material.GRASS_BLOCK || floor.getType() == Material.DIRT) setBlock(w, x, y0, z, Material.DIRT_PATH);
                }
            }

        if (variant == 0) buildTentCamp(w, c, x0, y0, z0, log, planks, fence, slab);
        else if (variant == 1) buildLeanToCamp(w, c, x0, y0, z0, log, planks, fence, slab);
        else buildPalisadeCamp(w, c, x0, y0, z0, log, planks, fence, slab);

        // campfire
        setBlock(w, x0, y0 + 1, z0, Material.CAMPFIRE);
        Block cf = w.getBlockAt(x0, y0 + 1, z0);
        try {
            BlockData data = cf.getBlockData();
            if (data instanceof Lightable lit) { lit.setLit(true); cf.setBlockData(data, false); }
        } catch (Throwable ignored) {}

        // scattered banners / details
        placeBanner(w, x0 + 4, y0 + 1, z0 - 2, c, 8f);
        placeBanner(w, x0 - 4, y0 + 1, z0 + 3, c, 12f);
        if (RND.nextBoolean()) placeBanner(w, x0 + 1, y0 + 1, z0 + 5, c, 0f);
        placeBannerPole(w, x0 - 5, y0, z0 - 4, c, fence);

        // loot chest near shelter
        int cx = x0 - 2, cz = z0 - 2;
        setBlock(w, cx, y0 + 1, cz, Material.CHEST);
        c.chest = new Location(w, cx, y0 + 1, cz);
        fillLoot(w, cx, y0 + 1, cz);

        // some clutter
        setBlock(w, x0 + 2, y0 + 1, z0 - 3, Material.CRAFTING_TABLE);
        setBlock(w, x0 + 3, y0 + 1, z0 - 3, Material.SMOKER);
        setBlock(w, x0 - 3, y0 + 1, z0 + 2, Material.HAY_BLOCK);
        if (RND.nextBoolean()) setBlock(w, x0 + 3, y0 + 1, z0 + 2, Material.BARREL);
        w.playSound(c.location(), Sound.BLOCK_WOOD_PLACE, 0.8f, 0.9f);
    }

    private static void buildTentCamp(World w, Camp c, int x0, int y0, int z0, Material log, Material planks, Material fence, Material slab) {
        // A-frame tent
        for (int dx = -3; dx <= 3; dx++) {
            setBlock(w, x0 + dx, y0 + 1, z0 - 3, log);
            setBlock(w, x0 + dx, y0 + 1, z0 + 3, log);
            for (int h = 0; h <= 2; h++) {
                int inset = h;
                if (Math.abs(dx) <= 3 - inset) {
                    Material roof = (Math.abs(dx) + h) % 2 == 0 ? planks : Material.WHITE_WOOL;
                    if (z0 - 2 + inset <= z0) setBlock(w, x0 + dx, y0 + 2 + h, z0 - 2 + inset, roof);
                    if (z0 + 2 - inset >= z0) setBlock(w, x0 + dx, y0 + 2 + h, z0 + 2 - inset, roof);
                }
            }
        }
        // entrance opening
        for (int z = z0 - 1; z <= z0 + 1; z++) {
            setBlock(w, x0 - 3, y0 + 2, z, Material.AIR);
            setBlock(w, x0 - 3, y0 + 3, z, Material.AIR);
        }
        // bedrolls / interior
        setBlock(w, x0 + 1, y0 + 1, z0 - 1, Material.BROWN_BED);
        setBlock(w, x0 + 1, y0 + 1, z0 + 1, Material.BROWN_BED);
        for (int[] p : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) {
            setBlock(w, x0 + p[0], y0 + 1, z0 + p[1], fence);
            setBlock(w, x0 + p[0], y0 + 2, z0 + p[1], Material.TORCH);
        }
    }

    private static void buildLeanToCamp(World w, Camp c, int x0, int y0, int z0, Material log, Material planks, Material fence, Material slab) {
        // Lean-to shelter
        for (int x = x0 - 3; x <= x0 + 3; x++) {
            setBlock(w, x, y0 + 1, z0 - 3, log);
            setBlock(w, x, y0 + 2, z0 - 3, planks);
            setBlock(w, x, y0 + 3, z0 - 3, planks);
        }
        for (int z = z0 - 3; z <= z0 + 2; z++) {
            int h = 4 - Math.max(0, (z - (z0 - 3)) / 2);
            setBlock(w, x0 - 3, y0 + 1, z, fence);
            setBlock(w, x0 + 3, y0 + 1, z, fence);
            if (z <= z0 + 1) {
                setBlock(w, x0 - 3, y0 + h, z, planks);
                setBlock(w, x0 + 3, y0 + h, z, planks);
            }
        }
        for (int x = x0 - 3; x <= x0 + 3; x++)
            for (int z = z0 - 2; z <= z0 + 1; z++) {
                int h = 4 - Math.max(0, (z - (z0 - 3)) / 2);
                setBlock(w, x, y0 + h, z, (x + z) % 2 == 0 ? slab : planks);
            }
        setBlock(w, x0, y0 + 1, z0 - 2, Material.BARREL);
        setBlock(w, x0 + 1, y0 + 1, z0 - 2, Material.CHEST);
        c.chest = new Location(w, x0 + 1, y0 + 1, z0 - 2);
        for (int[] p : new int[][]{{-4, 2}, {4, 2}, {-4, -4}, {4, -4}}) {
            setBlock(w, x0 + p[0], y0 + 1, z0 + p[1], fence);
            setBlock(w, x0 + p[0], y0 + 2, z0 + p[1], Material.LANTERN);
        }
    }

    private static void buildPalisadeCamp(World w, Camp c, int x0, int y0, int z0, Material log, Material planks, Material fence, Material slab) {
        // Small palisade with a gate gap
        for (int x = x0 - 4; x <= x0 + 4; x++)
            for (int z = z0 - 4; z <= z0 + 4; z++) {
                boolean edge = Math.abs(x - x0) == 4 || Math.abs(z - z0) == 4;
                if (!edge) continue;
                boolean gate = (z == z0 + 4 && Math.abs(x - x0) <= 1);
                setBlock(w, x, y0 + 1, z, gate ? Material.AIR : fence);
                if (gate) continue;
                if (Math.abs(x - x0) == 4 && Math.abs(z - z0) == 4) {
                    setBlock(w, x, y0 + 1, z, log);
                    setBlock(w, x, y0 + 2, z, fence);
                    setBlock(w, x, y0 + 3, z, Material.TORCH);
                } else if (RND.nextDouble() < 0.35) {
                    setBlock(w, x, y0 + 2, z, slab);
                }
            }
        // shelter inside
        for (int x = x0 - 2; x <= x0 + 2; x++) {
            setBlock(w, x, y0 + 1, z0 - 3, planks);
            setBlock(w, x, y0 + 2, z0 - 3, planks);
            for (int z = z0 - 3; z <= z0 - 1; z++) setBlock(w, x, y0 + 3, z, slab);
        }
        setBlock(w, x0, y0 + 1, z0 - 2, Material.CRAFTING_TABLE);
        setBlock(w, x0 - 1, y0 + 1, z0 - 2, Material.HAY_BLOCK);
    }

    private static void fillLoot(World w, int x, int y, int z) {
        Block b = w.getBlockAt(x, y, z);
        if (!(b.getState() instanceof Chest ch)) return;
        org.bukkit.inventory.Inventory iv = ch.getInventory();
        iv.clear();
        ItemStack sw = new ItemStack(Material.IRON_SWORD);
        if (RND.nextDouble() < 0.25) sw.addUnsafeEnchantment(Enchantment.SHARPNESS, 1);
        iv.setItem(0, sw);
        iv.setItem(2, new ItemStack(Material.BREAD, 4 + RND.nextInt(6)));
        iv.setItem(4, new ItemStack(Material.ARROW, 8 + RND.nextInt(16)));
        iv.setItem(7, new ItemStack(Material.EMERALD, 2 + RND.nextInt(5)));
        if (RND.nextDouble() < 0.35) iv.setItem(1, new ItemStack(Material.CROSSBOW));
        if (RND.nextDouble() < 0.20) iv.setItem(5, new ItemStack(Material.GOLDEN_APPLE, 1));
        if (RND.nextDouble() < 0.15) iv.setItem(8, new ItemStack(Material.IRON_INGOT, 2 + RND.nextInt(4)));
        if (RND.nextDouble() < 0.10) iv.setItem(6, new ItemStack(Material.SHIELD));
        ch.update();
    }

    private static void placeBanner(World w, int x, int y, int z, Camp c, float rot) {
        Block b = w.getBlockAt(x, y, z);
        if (!w.getBlockAt(x, y - 1, z).getType().isSolid()) return;
        Material mat = bannerMaterial(c.bannerColor);
        b.setType(mat, false);
        try {
            BlockData data = b.getBlockData();
            if (data instanceof Rotatable r) { r.setRotation(yawToFace(rot)); b.setBlockData(r, false); }
        } catch (Throwable ignored) {}
        try {
            if (b.getState() instanceof org.bukkit.block.Banner banner) {
                banner.setPatterns(c.bannerPatterns);
                banner.update(true, false);
            }
        } catch (Throwable ignored) {}
    }

    private static void placeBannerPole(World w, int x, int y, int z, Camp c, Material fence) {
        if (!w.getBlockAt(x, y, z).getType().isSolid()) return;
        setBlock(w, x, y + 1, z, fence);
        setBlock(w, x, y + 2, z, fence);
        setBlock(w, x, y + 3, z, fence);
        placeBanner(w, x, y + 4, z, c, 45f);
    }

    private static BlockFace yawToFace(float yaw) {
        BlockFace[] faces = {BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST,
                BlockFace.WEST, BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST,
                BlockFace.NORTH, BlockFace.NORTH_NORTH_EAST, BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST,
                BlockFace.EAST, BlockFace.EAST_SOUTH_EAST, BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST};
        int idx = Math.floorMod(Math.round(yaw / 22.5f), faces.length);
        return faces[idx];
    }

    private static void setBlock(World w, int x, int y, int z, Material m) {
        Block b = w.getBlockAt(x, y, z);
        if (b.getType() != m) b.setType(m, false);
    }

    private static Material bannerMaterial(DyeColor color) {
        String name = color.name() + "_BANNER";
        try { return Material.valueOf(name); } catch (IllegalArgumentException e) { return Material.WHITE_BANNER; }
    }

    private static DyeColor randomBannerColor() {
        DyeColor[] colors = {DyeColor.RED, DyeColor.BLACK, DyeColor.BROWN, DyeColor.ORANGE, DyeColor.GRAY, DyeColor.WHITE};
        return colors[RND.nextInt(colors.length)];
    }

    private static List<Pattern> randomPatterns() {
        List<Pattern> out = new ArrayList<>();
        PatternType[] types = {PatternType.STRAIGHT_CROSS, PatternType.SKULL, PatternType.BORDER, PatternType.TRIANGLES_TOP, PatternType.TRIANGLES_BOTTOM, PatternType.RHOMBUS, PatternType.CROSS};
        out.add(new Pattern(DyeColor.BLACK, types[RND.nextInt(types.length)]));
        if (RND.nextBoolean()) out.add(new Pattern(DyeColor.WHITE, types[RND.nextInt(types.length)]));
        return out;
    }

    private static TrimMaterial randomTrimMat() {
        TrimMaterial[] mats = {TrimMaterial.IRON, TrimMaterial.COPPER, TrimMaterial.GOLD, TrimMaterial.AMETHYST};
        return mats[RND.nextInt(mats.length)];
    }
    private static TrimPattern randomTrimPat() {
        TrimPattern[] pats = {TrimPattern.SENTRY, TrimPattern.VEX, TrimPattern.WILD, TrimPattern.COAST};
        return pats[RND.nextInt(pats.length)];
    }
    private static <T> T pick(T[] arr) { return arr[RND.nextInt(arr.length)]; }

    private static void spawnGuards(Camp c, int n) {
        for (int i = 0; i < n; i++) {
            double ang = RND.nextDouble() * Math.PI * 2;
            int r = 2 + RND.nextInt(4);
            Location loc = new Location(c.world, c.center.getX() + 0.5 + Math.cos(ang) * r, c.center.getY() + 1.05, c.center.getZ() + 0.5 + Math.sin(ang) * r);
            if (!loc.getBlock().isPassable() || !loc.clone().add(0, 1, 0).getBlock().isPassable()) continue;
            BotPlayer bot = spawnBandit(loc, c);
            if (bot != null) applyCampIdentity(bot, c);
        }
    }

    private static void spawnRoamingPatrol(List<Player> humans) {
        if (humans.isEmpty()) return;
        Player near = humans.get(RND.nextInt(humans.size()));
        World w = near.getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL) return;
        // keep patrols rare and not stacked
        int roamingBandits = 0;
        for (BotPlayer b : Bots.BOTS.values()) if (b != null && b.brain != null && b.brain.bandit && b.brain.camp == null && b.isAlive()) roamingBandits++;
        if (roamingBandits >= 3) return;
        int n = 1 + RND.nextInt(3);
        double ang = RND.nextDouble() * Math.PI * 2;
        int dist = 40 + RND.nextInt(50);
        int cx = near.getLocation().getBlockX() + (int) Math.round(Math.cos(ang) * dist);
        int cz = near.getLocation().getBlockZ() + (int) Math.round(Math.sin(ang) * dist);
        if (!w.isChunkLoaded(cx >> 4, cz >> 4)) return;
        int cy = w.getHighestBlockYAt(cx, cz);
        Location base = new Location(w, cx + 0.5, cy + 1.05, cz + 0.5);
        if (!base.getBlock().isPassable() || !base.clone().add(0, 1, 0).getBlock().isPassable()) return;
        DyeColor color = randomBannerColor();
        List<Pattern> patterns = randomPatterns();
        TrimMaterial tm = randomTrimMat();
        TrimPattern tp = randomTrimPat();
        for (int i = 0; i < n; i++) {
            Location loc = base.clone().add(RND.nextInt(3) - 1, 0, RND.nextInt(3) - 1);
            BotPlayer bot = spawnBandit(loc, null);
            if (bot != null) applyBanditIdentity(bot.getBukkitEntity(), color, patterns, tm, tp, RND.nextDouble() < 0.35);
        }
    }

    private static BotPlayer spawnBandit(Location loc, Camp camp) {
        Bots.SpawnReq r2 = new Bots.SpawnReq();
        r2.disp = Disposition.HOSTILE;
        double roll = RND.nextDouble();
        r2.skill = roll < 0.20 ? Skill.GOOD : roll < 0.65 ? Skill.AVERAGE : Skill.NOOB;
        r2.gear = roll < 0.15 ? Gear.IRON : Gear.LEATHER;
        r2.style = CombatStyle.randomModern(RND);
        r2.bandit = true;
        r2.camp = camp;
        Bots.spawn(loc, r2);
        return findClosestBot(loc, 2.5);
    }

    private static BotPlayer findClosestBot(Location loc, double max) {
        BotPlayer best = null; double bd = max * max;
        for (BotPlayer b : Bots.BOTS.values()) {
            if (b == null || b.brain == null || !b.isAlive()) continue;
            if (!b.getBukkitEntity().getWorld().equals(loc.getWorld())) continue;
            double d = b.getBukkitEntity().getLocation().distanceSquared(loc);
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    private static void applyCampIdentity(BotPlayer bot, Camp c) {
        boolean matchingTrim = RND.nextDouble() < 0.30;
        applyBanditIdentity(bot.getBukkitEntity(), c.bannerColor, c.bannerPatterns, c.trimMaterial, c.trimPattern, matchingTrim);
    }

    private static void applyBanditIdentity(Player p, DyeColor color, List<Pattern> patterns, TrimMaterial trimMat, TrimPattern trimPat, boolean matchingTrim) {
        // Matching shield banner for the group
        try {
            ItemStack shield = new ItemStack(Material.SHIELD);
            ItemMeta meta = shield.getItemMeta();
            if (meta instanceof BlockStateMeta bsm) {
                org.bukkit.block.BlockState state = bsm.getBlockState();
                if (state instanceof org.bukkit.block.Banner banner) {
                    banner.setBaseColor(color);
                    banner.setPatterns(patterns);
                    banner.update();
                    bsm.setBlockState(banner);
                    shield.setItemMeta(bsm);
                    p.getInventory().setItemInOffHand(shield);
                }
            }
        } catch (Throwable ignored) {}

        // Sometimes matching trims
        if (matchingTrim) {
            try {
                ItemStack[] armor = p.getInventory().getArmorContents();
                for (int i = 0; i < armor.length; i++) {
                    ItemStack it = armor[i];
                    if (it == null || it.getType() == Material.AIR) continue;
                    ItemMeta meta = it.getItemMeta();
                    if (meta instanceof ArmorMeta am) {
                        am.setTrim(new ArmorTrim(trimMat, trimPat));
                        it.setItemMeta(am);
                        armor[i] = it;
                    }
                }
                p.getInventory().setArmorContents(armor);
            } catch (Throwable ignored) {}
        }
    }

    /** Alert camp mates (they will stare/close in via brain state; no instant teleport aggression). */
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
