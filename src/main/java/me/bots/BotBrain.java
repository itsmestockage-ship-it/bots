package me.bots;

import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.entity.WindCharge;
import org.bukkit.util.Vector;

import java.util.Random;

/** Per-bot decision making. Every bot rolls its own personality so no two move alike. */
public final class BotBrain {
    public enum Kind { SWORD, AXE, ARCHER, MACE }
    private enum Wander { STROLL, SPRINT, STOP, LOOK }

    private final BotPlayer bot;
    private final Random rnd = new Random();
    public Kind kind; public Difficulty diff; public Style style; public boolean walk;
    public boolean fightBots;

    // personality
    private final float strafeBias = rnd.nextFloat(), jumpiness = 0.4f + rnd.nextFloat() * 0.6f, turnVar = 0.8f + rnd.nextFloat() * 0.4f;

    // state
    private Player target;
    private int t, engage = -1, strafeLeft, strafeDir, wtap, blockLeft, pearlCd = 60, eatCd, bowCd, draw, lastLaunch = -200, critSince;
    private int clipIdx, clipLeft, wobbleLeft, wanderLeft; private boolean wantCrit, eating;
    private float wobY, wobP, wanderYaw; private Wander mode = Wander.STOP;

    public BotBrain(BotPlayer bot, Kind kind, Difficulty diff) { this.bot = bot; this.kind = kind; this.diff = diff; }

    public void tick() {
        t++;
        Player me = bot.getBukkitEntity();
        bot.zza = 0; bot.xxa = 0; bot.setJumping(false);
        if (blockLeft > 0 && --blockLeft == 0) bot.stopUsingItem();
        if (eating && !bot.isUsingItem()) { me.getInventory().setHeldItemSlot(0); eating = false; }
        if (eatCd > 0) eatCd--;
        pearlCd--;

        Player tgt = walk ? null : acquire(me);
        if (tgt == null) { wander(); return; }
        Entity te = ((CraftEntity) tgt).getHandle();
        double d = reach(te);
        aim(te, kind == Kind.ARCHER);

        if (maybeEat(me)) return;
        if (diff.pearls && d > 14 && pearlCd <= 0 && me.getInventory().contains(Material.ENDER_PEARL)) throwPearl(me);

        if (kind == Kind.ARCHER) archer(d); else melee(me, tgt, te, d);
        if (bot.horizontalCollision && bot.onGround()) bot.setJumping(true);   // hop over blocks
    }

    // ---------- targeting & aiming ----------
    private Player acquire(Player me) {
        if (target != null && valid(me, target)) return target;
        Player best = null; double bd = 48 * 48;
        for (Player p : me.getWorld().getPlayers()) {
            if (p == me || !valid(me, p)) continue;
            if (!fightBots && Bots.isBot(p)) continue;
            double dd = p.getLocation().distanceSquared(me.getLocation());
            if (dd < bd) { bd = dd; best = p; }
        }
        return target = best;
    }
    private boolean valid(Player me, Player p) {
        return p.isOnline() && !p.isDead() && p.getWorld().equals(me.getWorld())
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)
                && p.getLocation().distanceSquared(me.getLocation()) < 64 * 64;
    }
    private double reach(Entity te) {
        Vec3 e = bot.getEyePosition(); AABB b = te.getBoundingBox();
        return e.distanceTo(new Vec3(Mth.clamp(e.x, b.minX, b.maxX), Mth.clamp(e.y, b.minY, b.maxY), Mth.clamp(e.z, b.minZ, b.maxZ)));
    }
    private void aim(Entity te, boolean lead) {
        Vec3 eye = bot.getEyePosition();
        Vec3 at = te.getBoundingBox().getCenter().add(0, te.getBbHeight() * 0.15, 0);
        if (lead) at = at.add(te.getDeltaMovement().scale(eye.distanceTo(at) / 2.5));
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z, h = Math.sqrt(dx * dx + dz * dz);
        float ty = (float) (Mth.atan2(dz, dx) * 57.29578) - 90f, tp = (float) -(Mth.atan2(dy, h) * 57.29578);
        if (lead) tp -= Math.min(15f, (float) eye.distanceTo(at) * 0.5f);
        if (--wobbleLeft <= 0) { wobbleLeft = 5 + rnd.nextInt(8); wobY = (float) rnd.nextGaussian() * diff.aimErr; wobP = (float) rnd.nextGaussian() * diff.aimErr * 0.5f; }
        turnTo(ty + wobY, tp + wobP, diff.turn * turnVar * (0.7f + rnd.nextFloat() * 0.6f));
    }
    private void turnTo(float ty, float tp, float max) {
        float y = bot.getYRot() + Mth.clamp(Mth.wrapDegrees(ty - bot.getYRot()), -max, max);
        float p = Mth.clamp(bot.getXRot() + Mth.clamp(tp - bot.getXRot(), -max, max), -90f, 90f);
        bot.setYRot(y); bot.setXRot(p); bot.setYHeadRot(y);
    }

    // ---------- melee ----------
    private void melee(Player me, Player tgt, Entity te, double d) {
        boolean inReach = d <= diff.reach && bot.hasLineOfSight(te);
        if (!inReach) engage = -1; else if (engage < 0) engage = diff.reaction + rnd.nextInt(2); else if (engage > 0) engage--;
        boolean engaged = inReach && engage == 0;

        if (kind == Kind.MACE) maceLaunch(me, d);
        boolean styleSwing = false;
        if (style != null && !style.samples.isEmpty()) styleSwing = styleMove(d); else defaultMove(d);

        // shield: react to the target's arm swing
        boolean hasShield = me.getInventory().getItemInOffHand().getType() == Material.SHIELD;
        if (hasShield && style == null && blockLeft == 0 && !bot.isUsingItem() && d < 4.5
                && Bukkit.getCurrentTick() - Bots.SWINGS.getOrDefault(tgt.getUniqueId(), -99) <= 4
                && rnd.nextDouble() < diff.block) {
            bot.startUsingItem(InteractionHand.OFF_HAND); blockLeft = 8 + rnd.nextInt(14);
        }
        if (bot.isUsingItem()) return;   // can't attack while blocking

        boolean falling = !bot.onGround() && bot.fallDistance > 0.05f && bot.getDeltaMovement().y < 0;
        boolean gate = kind == Kind.MACE ? (bot.fallDistance > 1.5f || t - lastLaunch > 80)
                : (!wantCrit || falling || t - critSince > 20);
        boolean ready = bot.getAttackStrengthScale(0.5f) >= (style != null ? 0.85 : diff.gate);
        boolean fire = style != null && !style.samples.isEmpty() ? styleSwing : gate;

        if (fire && ready && engaged) strike(me, te);
        else if (styleSwing && !inReach) bot.swing(InteractionHand.MAIN_HAND);  // human-style whiff
    }

    private void strike(Player me, Entity te) {
        bot.swing(InteractionHand.MAIN_HAND);
        Bots.SWINGS.put(me.getUniqueId(), Bukkit.getCurrentTick());
        if (rnd.nextDouble() < diff.miss) { bot.resetAttackStrengthTicker(); return; }
        bot.attack(te);                                    // vanilla: crit, sweep, knockback, shield-break
        if (diff.wtap) wtap = 2;
        wantCrit = rnd.nextDouble() < diff.crit; critSince = t;
    }

    private void defaultMove(double d) {
        if (--strafeLeft <= 0) {
            strafeLeft = 5 + rnd.nextInt(20);
            strafeDir = rnd.nextFloat() < strafeBias * 0.9f + 0.1f ? (rnd.nextBoolean() ? 1 : -1) : 0;
        }
        float f = d > 3.0 ? 1 : d < 1.4 ? -1 : (diff.pressure && rnd.nextFloat() < 0.7f ? 1 : 0);
        bot.zza = f; bot.xxa = d < 6 ? strafeDir : 0;
        bot.setSprinting(f > 0 && wtap <= 0);
        if (wtap > 0) wtap--;
        bot.setShiftKeyDown(false);
        if (bot.onGround() && d < 4.5 && wantCrit && rnd.nextFloat() < 0.12f * jumpiness) bot.setJumping(true);
    }

    /** Replays the taught clip that best matches the current spacing. Returns whether to swing. */
    private boolean styleMove(double d) {
        if (clipLeft <= 0 || clipIdx >= style.samples.size()) { clipIdx = style.pick(d, rnd); clipLeft = 15 + rnd.nextInt(20); }
        Style.Sample s = style.samples.get(clipIdx++); clipLeft--;
        bot.zza = s.f(); bot.xxa = s.s();
        bot.setSprinting(s.sp() && s.f() > 0);
        bot.setShiftKeyDown(s.sn());
        if (s.j() && bot.onGround()) bot.setJumping(true);
        boolean shield = bot.getBukkitEntity().getInventory().getItemInOffHand().getType() == Material.SHIELD;
        if (shield && s.bl() && !bot.isUsingItem()) bot.startUsingItem(InteractionHand.OFF_HAND);
        else if (!s.bl() && bot.isUsingItem() && blockLeft == 0 && !eating) bot.stopUsingItem();
        return s.sw();
    }

    private void maceLaunch(Player me, double d) {
        if (bot.onGround() && d < 7 && t - lastLaunch > 60 && me.getInventory().contains(Material.WIND_CHARGE)) {
            bot.setXRot(90f);
            me.launchProjectile(WindCharge.class, new Vector(0, -0.8, 0));
            me.getInventory().removeItem(new org.bukkit.inventory.ItemStack(Material.WIND_CHARGE, 1));
            bot.setJumping(true); lastLaunch = t;
        }
    }

    // ---------- ranged / items ----------
    private void archer(double d) {
        if (--strafeLeft <= 0) { strafeLeft = 8 + rnd.nextInt(20); strafeDir = rnd.nextInt(3) - 1; }
        bot.zza = d < 8 ? -1 : d > 16 ? 1 : 0; bot.xxa = strafeDir; bot.setSprinting(false);
        if (!bot.isUsingItem()) { if (--bowCd <= 0) { bot.startUsingItem(InteractionHand.MAIN_HAND); draw = 0; } }
        else if (++draw >= 20 + rnd.nextInt(4)) { bot.releaseUsingItem(); bowCd = 6 + rnd.nextInt(8); draw = 0; }
    }
    private void throwPearl(Player me) {
        me.launchProjectile(EnderPearl.class, me.getEyeLocation().getDirection().multiply(1.5));
        me.getInventory().removeItem(new org.bukkit.inventory.ItemStack(Material.ENDER_PEARL, 1));
        pearlCd = 200;
    }
    private boolean maybeEat(Player me) {
        if (diff == Difficulty.EASY) return false;
        if (eating) { bot.zza = -1; return true; }
        if (me.getHealth() <= 8 && eatCd <= 0) {
            int s = me.getInventory().first(Material.GOLDEN_APPLE);
            if (s >= 0 && s < 9) { me.getInventory().setHeldItemSlot(s); bot.startUsingItem(InteractionHand.MAIN_HAND); eating = true; eatCd = 100; return true; }
        }
        return false;
    }

    // ---------- idle / /bot walk ----------
    private void wander() {
        if (--wanderLeft <= 0) {
            int r = rnd.nextInt(10);
            mode = r < 4 ? Wander.STROLL : r < 6 ? Wander.SPRINT : r < 8 ? Wander.STOP : Wander.LOOK;
            wanderLeft = 20 + rnd.nextInt(60);
            wanderYaw = bot.getYRot() + (rnd.nextFloat() - 0.5f) * 140f;
        }
        turnTo(wanderYaw, (rnd.nextFloat() - 0.5f) * 20f, 8f);
        bot.setSprinting(false); bot.setShiftKeyDown(false);
        switch (mode) {
            case STROLL -> { bot.zza = 1; if (rnd.nextInt(40) == 0) bot.setJumping(true); }
            case SPRINT -> { bot.zza = 1; bot.setSprinting(true); if (rnd.nextInt(15) == 0) bot.setJumping(true); }
            case STOP -> { if (rnd.nextInt(30) == 0) bot.setShiftKeyDown(true); }
            case LOOK -> wanderYaw += (rnd.nextFloat() - 0.5f) * 6f;
        }
        if (bot.horizontalCollision && bot.onGround()) bot.setJumping(true);
    }
}
