package me.bots;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Lets a bot dig and place blocks: pillar up, tunnel through walls, dig down, chop trees. Always shows the swing + crack animation. */
final class Builder {
    private static final Material[] BLOCKS = {Material.COBBLESTONE, Material.DIRT, Material.STONE, Material.NETHERRACK, Material.OAK_PLANKS, Material.COBBLED_DEEPSLATE, Material.SPRUCE_PLANKS, Material.BIRCH_PLANKS};
    private final BotPlayer bot; private final BotBrain brain;
    private BlockPos mining; private float progress; private int digTick, baseY = Integer.MIN_VALUE;

    Builder(BotPlayer bot, BotBrain brain) { this.bot = bot; this.brain = brain; }

    void stop() {
        if (mining != null) { bot.serverLevel().destroyBlockProgress(bot.getId(), mining, -1); mining = null; progress = 0; }
        baseY = Integer.MIN_VALUE;
    }

    /** Returns true if the builder took control of the bot this tick. */
    boolean solve(Vec3 goal) {
        if (!Settings.on("block-edit")) return false;
        Vec3 p = bot.position();
        double dy = goal.y - p.y, dh = Math.hypot(goal.x - p.x, goal.z - p.z);
        if (dy >= 1.8 && dh < 7) return pillar();
        if (dy <= -2.0 && dh < 6) return digDown();
        return tunnel(goal);
    }

    boolean pillar() {
        Player me = bot.getBukkitEntity();
        if (pickBlock(me) == null) return false;
        BlockPos feet = bot.blockPosition();
        ServerLevel level = bot.serverLevel();
        BlockPos above = feet.above(2);
        if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()) return mine(above);
        brain.turnTo(bot.getYRot(), 90f, 90f, 0.6f);
        if (bot.onGround()) { baseY = feet.getY(); bot.setJumping(true); }
        else if (baseY != Integer.MIN_VALUE && bot.getY() >= baseY + 1.0) {
            placeBlock(new BlockPos(feet.getX(), baseY, feet.getZ()), pickBlock(me));
            baseY = Integer.MIN_VALUE;
        }
        return true;
    }

    boolean digDown() {
        if (!Settings.on("block-edit")) return false;
        ServerLevel level = bot.serverLevel();
        BlockPos below = bot.blockPosition().below();
        // Don't dig into lava, but water is fine: bots can dig and chase underwater ("mole underwater").
        org.bukkit.block.Block twoDown = bot.getBukkitEntity().getWorld().getBlockAt(below.below().getX(), below.below().getY(), below.below().getZ());
        if (twoDown.getType() == Material.LAVA || twoDown.isLiquid() && !twoDown.getType().name().contains("WATER")) return false;
        brain.turnTo(bot.getYRot(), 90f, 90f, 0.6f);
        return mine(below);
    }

    private boolean tunnel(Vec3 goal) {
        Vec3 p = bot.position();
        double dx = goal.x - p.x, dz = goal.z - p.z;
        int sx = Math.abs(dx) >= Math.abs(dz) ? (int) Math.signum(dx) : 0;
        int sz = sx == 0 ? (int) Math.signum(dz) : 0;
        if (sx == 0 && sz == 0) return false;
        ServerLevel level = bot.serverLevel();
        BlockPos feet = bot.blockPosition().offset(sx, 0, sz), head = feet.above();
        brain.lookAt(Vec3.atCenterOf(head), 0.6f);
        if (!level.getBlockState(head).getCollisionShape(level, head).isEmpty()) return mine(head);
        if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) return mine(feet);
        brain.steer(new Vec3(sx, 0, sz), 1f);
        return true;
    }

    /** Breaks one block over several ticks (used for chopping too). Returns false if it can't be broken. */
    boolean mineBlock(BlockPos pos) { return mine(pos); }

    private boolean mine(BlockPos pos) {
        ServerLevel level = bot.serverLevel();
        BlockState st = level.getBlockState(pos);
        if (st.isAir()) { stop(); return true; }
        if (st.getDestroySpeed(level, pos) < 0) return false;   // bedrock etc.
        if (!pos.equals(mining)) { stop(); mining = pos; selectTool(st); }
        brain.lookAt(Vec3.atCenterOf(pos), 0.6f);
        progress += st.getDestroyProgress(bot, level, pos);
        if (++digTick % 5 == 1) bot.swing(InteractionHand.MAIN_HAND);
        if (digTick % 4 == 1) {     // the "tink tink" of hitting a block while mining
            SoundType sd = st.getSoundType();
            level.playSound(null, pos, sd.getHitSound(), SoundSource.BLOCKS, (sd.getVolume() + 1f) / 8f, sd.getPitch() * 0.5f);
        }
        level.destroyBlockProgress(bot.getId(), pos, Math.min(9, (int) (progress * 10)));
        if (progress >= 1f) {
            bot.gameMode.destroyBlock(pos);
            level.destroyBlockProgress(bot.getId(), pos, -1);
            mining = null; progress = 0;
        }
        return true;
    }

    private void selectTool(BlockState st) {
        float best = 1f; int slot = -1;
        Material block = st.getBukkitMaterial();
        for (int i = 0; i < 9; i++) {
            net.minecraft.world.item.ItemStack is = bot.getInventory().getItem(i);
            if (is.isEmpty()) continue;
            float s = is.getDestroySpeed(st);
            String name = bot.getBukkitEntity().getInventory().getItem(i) == null ? "" : bot.getBukkitEntity().getInventory().getItem(i).getType().name();
            // Prefer the right tool class so bots don't mine stone with an axe/sword when a pickaxe exists.
            boolean preferred = (block != null && (block.name().endsWith("_LOG") || block.name().endsWith("_WOOD") || block.name().endsWith("_PLANKS") || block == Material.CRAFTING_TABLE || block == Material.CHEST)) ? name.endsWith("_AXE")
                    : (block != null && (block.name().contains("STONE") || block.name().contains("DEEPSLATE") || block.name().contains("BRICK") || block == Material.OBSIDIAN || block == Material.NETHERRACK || block.name().endsWith("_ORE"))) ? name.endsWith("_PICKAXE")
                    : (block != null && (block == Material.DIRT || block == Material.GRASS_BLOCK || block == Material.SAND || block == Material.GRAVEL || block == Material.SOUL_SAND)) ? name.endsWith("_SHOVEL")
                    : false;
            float score = s + (preferred ? 100f : 0f);
            if (score > best) { best = score; slot = i; }
        }
        if (slot >= 0) { bot.getBukkitEntity().getInventory().setHeldItemSlot(slot); brain.restoreHeldLater(4); }
    }

    Material pickBlock(Player me) {
        for (Material m : BLOCKS) if (me.getInventory().contains(m)) return m;
        return null;
    }

    /** Places a specific block (cobweb, cobblestone...) with a swing and the place sound. */
    boolean placeMat(BlockPos pos, Material m) {
        Player me = bot.getBukkitEntity();
        if (m == null || !me.getInventory().contains(m)) return false;
        return placeBlock(pos, m);
    }
    private boolean supported(org.bukkit.block.Block b) {
        for (org.bukkit.block.BlockFace f : new org.bukkit.block.BlockFace[]{org.bukkit.block.BlockFace.DOWN, org.bukkit.block.BlockFace.UP,
                org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST})
            if (b.getRelative(f).getType().isSolid()) return true;
        return false;
    }
    private boolean canSeeBlock(BlockPos pos) {
        // Simple human-like check: bot must be looking roughly at the block and have line of sight to it.
        Vec3 eye = bot.getEyePosition();
        Vec3 target = Vec3.atCenterOf(pos);
        org.bukkit.util.Vector dir = new org.bukkit.util.Vector(target.x - eye.x, target.y - eye.y, target.z - eye.z);
        double len = dir.length();
        if (len < 0.001) return true;
        org.bukkit.util.RayTraceResult hit = bot.getBukkitEntity().getWorld().rayTraceBlocks(
                new org.bukkit.Location(bot.getBukkitEntity().getWorld(), eye.x, eye.y, eye.z),
                dir.clone().normalize(), len, org.bukkit.FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null) return true;
        org.bukkit.block.Block hb = hit.getHitBlock();
        return hb.getX() == pos.getX() && hb.getY() == pos.getY() && hb.getZ() == pos.getZ();
    }
    /** Places a block like a player: within reach, line of sight, looking at it, against an existing solid block, item in hand, swing, real sound. */
    private boolean placeBlock(BlockPos pos, Material m) {
        if (m == null) return false;
        Player me = bot.getBukkitEntity();
        if (bot.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > 4.6 * 4.6) return false;
        org.bukkit.block.Block b = me.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
        if (!(b.isEmpty() || b.isLiquid() || b.isReplaceable())) return false;
        if (!supported(b)) return false;
        brain.lookAt(Vec3.atCenterOf(pos), 0.7f);      // face the spot before placing
        if (!canSeeBlock(pos)) return false;
        for (int i = 0; i < 9; i++) {          // take the block into the hand first
            ItemStack it = me.getInventory().getItem(i);
            if (it != null && it.getType() == m) { me.getInventory().setHeldItemSlot(i); brain.restoreHeldLater(6); break; }
        }
        if (!me.getInventory().contains(m)) return false;
        me.getInventory().removeItem(new ItemStack(m, 1));
        b.setType(m);
        bot.swing(InteractionHand.MAIN_HAND);
        ServerLevel level = bot.serverLevel();
        SoundType sd = level.getBlockState(pos).getSoundType();
        level.playSound(null, pos, sd.getPlaceSound(), SoundSource.BLOCKS, (sd.getVolume() + 1f) / 2f, sd.getPitch() * 0.8f);
        return true;
    }
}

