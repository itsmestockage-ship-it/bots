package me.bots;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Lets a bot dig and place blocks to reach its target: pillar up, tunnel through walls, dig down. */
final class Builder {
    private static final Material[] BLOCKS = {Material.COBBLESTONE, Material.DIRT, Material.STONE, Material.NETHERRACK, Material.OAK_PLANKS, Material.COBBLED_DEEPSLATE};
    private final BotPlayer bot; private final BotBrain brain;
    private BlockPos mining; private float progress; private int digTick, baseY = Integer.MIN_VALUE;

    Builder(BotPlayer bot, BotBrain brain) { this.bot = bot; this.brain = brain; }

    void stop() {
        if (mining != null) { bot.serverLevel().destroyBlockProgress(bot.getId(), mining, -1); mining = null; progress = 0; }
        baseY = Integer.MIN_VALUE;
    }

    /** Returns true if the builder took control of the bot this tick. */
    boolean solve(Vec3 goal) {
        if (!Bots.allowBlockEdit) return false;
        Vec3 p = bot.position();
        double dy = goal.y - p.y, dh = Math.hypot(goal.x - p.x, goal.z - p.z);
        if (dy >= 1.8 && dh < 7) return pillar();
        if (dy <= -2.0 && dh < 6) return digDown();
        return tunnel(goal);
    }

    private boolean pillar() {
        Player me = bot.getBukkitEntity();
        if (pickBlock(me) == null) return false;
        BlockPos feet = bot.blockPosition();
        ServerLevel level = bot.serverLevel();
        BlockPos above = feet.above(2);
        if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()) return mine(above);
        brain.turnTo(bot.getYRot(), 90f, 90f, 0.6f);
        if (bot.onGround()) { baseY = feet.getY(); bot.setJumping(true); }
        else if (baseY != Integer.MIN_VALUE && bot.getY() >= baseY + 1.0) {
            place(new BlockPos(feet.getX(), baseY, feet.getZ()));
            baseY = Integer.MIN_VALUE;
        }
        return true;
    }

    private boolean digDown() {
        ServerLevel level = bot.serverLevel();
        BlockPos below = bot.blockPosition().below();
        if (!level.getBlockState(below.below()).getFluidState().isEmpty()) return false;   // don't dig into lava or water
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

    /** Breaks one block over several ticks like a player would. Returns false if it can't be broken. */
    private boolean mine(BlockPos pos) {
        ServerLevel level = bot.serverLevel();
        BlockState st = level.getBlockState(pos);
        if (st.isAir()) { stop(); return true; }
        if (st.getDestroySpeed(level, pos) < 0) return false;   // bedrock etc.
        if (!pos.equals(mining)) { stop(); mining = pos; selectTool(st); }
        brain.lookAt(Vec3.atCenterOf(pos), 0.6f);
        progress += st.getDestroyProgress(bot, level, pos);
        if (++digTick % 5 == 1) bot.swing(InteractionHand.MAIN_HAND);
        level.destroyBlockProgress(bot.getId(), pos, Math.min(9, (int) (progress * 10)));
        if (progress >= 1f) {
            bot.gameMode.destroyBlock(pos);
            level.destroyBlockProgress(bot.getId(), pos, -1);
            mining = null; progress = 0;
            bot.getBukkitEntity().getInventory().setHeldItemSlot(0);
        }
        return true;
    }

    private void selectTool(BlockState st) {
        float best = 1f; int slot = -1;
        for (int i = 0; i < 9; i++) {
            net.minecraft.world.item.ItemStack is = bot.getInventory().getItem(i);
            float s = is.getDestroySpeed(st);
            if (s > best) { best = s; slot = i; }
        }
        if (slot >= 0) bot.getBukkitEntity().getInventory().setHeldItemSlot(slot);
    }

    private Material pickBlock(Player me) {
        for (Material m : BLOCKS) if (me.getInventory().contains(m)) return m;
        return null;
    }

    private void place(BlockPos pos) {
        Player me = bot.getBukkitEntity();
        Material m = pickBlock(me);
        if (m == null) return;
        org.bukkit.block.Block b = me.getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ());
        if (!(b.isEmpty() || b.isLiquid() || b.isReplaceable())) return;
        me.getInventory().removeItem(new ItemStack(m, 1));
        b.setType(m);
        bot.swing(InteractionHand.MAIN_HAND);
        me.getWorld().playSound(b.getLocation(), b.getBlockData().getSoundGroup().getPlaceSound(), 1f, 0.8f);
    }
}
