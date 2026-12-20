package me.bots;

import net.minecraft.core.BlockPos;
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
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.WindCharge;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.Random;
import java.util.UUID;

/** Decision making. Skill, gear, kit, disposition and personality all change how a bot behaves. */
public final class BotBrain {
    private enum Mode { IDLE, COMBAT, FLEE }
    private enum Activity { LOOK, STROLL, RUN, PAUSE, WIGGLE, CURIOUS, LOOT }
    private enum Hit { SPRINT, CRIT }

    private final BotPlayer bot;
    private final Random rnd = new Random();
    public Skill skill; public Gear gear; public Kind kind; public Disposition disp;
    public final Personality pers;
    public Style style; public boolean walk;
    final Navigator nav; final Builder build;

    private Player target; private UUID provoker; private int provokedAt = -9999;
    private Mode lastMode = Mode.IDLE; private Activity act = Activity.PAUSE; private Hit hit = Hit.SPRINT;
    private int t, engage = -1, guardLeft, guardCd, wtap, hurtAt = -99, lastHit = -99, critSince, strafeLeft, wanderLeft,
            blunderLeft, eatCd, pearlCd = 80, bowCd, draw, lastLaunch = -200, clipIdx, clipLeft, wobbleLeft, fleeRepath;
    private float strafeDir = 1f, wobY, wobP, wanderYaw, wanderPitch;
    private boolean eating;

    public BotBrain(BotPlayer bot, Skill s, Gear g, Kind k, Disposition d, Personality p) {
        this.bot = bot; this.skill = s; this.gear = g; this.kind = k; this.disp = d; this.pers = p;
        this.nav = new Navigator(bot);
        this.build = new Builder(bot, this);
    }

    /** Called when someone damages this bot. */
    public void provoke(Player attacker) { provoker = attacker.getUniqueId(); provokedAt = t; hurtAt = t; }

    // ===================================================================== main tick
    public void tick() {
        t++;
        Player me = bot.getBukkitEntity();
        bot.zza = 0; bot.xxa = 0; bot.setJumping(false);
        if (eatCd > 0) eatCd--;
        if (pearlCd > 0) pearlCd--;
        if (guardCd > 0) guardCd--;
        if (t % 200 == 0) { me.setFoodLevel(20); me.setSaturation(20f); }
        if (eating && !bot.isUsingItem()) { eating = false; me.getInventory().setHeldItemSlot(0); }
        if (guardLeft > 0 && --guardLeft == 0 && !eating) bot.stopUsingItem();

        Player tgt = chooseTarget(me);
        Mode mode = walk || tgt == null ? Mode.IDLE : shouldFlee(me) ? Mode.FLEE : Mode.COMBAT;
        if (mode != lastMode) { nav.clear(); build.stop(); wanderLeft = 0; lastMode = mode; }
        switch (mode) {
            case COMBAT -> combat(me, tgt);
            case FLEE -> flee(me, tgt);
            default -> idle(me);
        }
        survival();
        bot.zza = Mth.clamp(bot.zza, -1f, 1f);
        bot.xxa = Mth.clamp(bot.xxa, -1f, 1f);
    }

    // ===================================================================== targeting / mood
    private Player chooseTarget(Player me) {
        if (walk) return null;
        Player prov = provoker == null ? null : Bukkit.getPlayer(provoker);
        boolean provoked = prov != null && prov != me && valid(me, prov) && t - provokedAt < 400;
        if (provoked) return target = prov;
        if (disp != Disposition.HOSTILE) return null;
        if (target != null && valid(me, target)) return target;
        Player best = null; double bd = Bots.aggro * Bots.aggro;
        for (Player p : me.getWorld().getPlayers()) {
            if (p == me || !valid(me, p)) continue;
            if (Bots.isBot(p) && !Bots.fightBots) continue;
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
    /** 0..1 estimate of how strong this bot currently is (armor, health, weapon, food). */
    private double power(Player me) {
        double armor = Mth.clamp(bot.getArmorValue() / 20.0, 0, 1);
        double hp = me.getHealth() / 20.0;
        ItemStack w = me.getInventory().getItem(0);
        boolean weapon = w != null && w.getType() != Material.AIR;
        boolean food = me.getInventory().contains(Material.GOLDEN_APPLE) || me.getInventory().contains(Material.COOKED_BEEF);
        return armor * 0.45 + hp * 0.35 + (weapon ? 0.12 : 0) + (food ? 0.08 : 0);
    }
    private boolean shouldFlee(Player me) {
        return switch (disp) {
            case PACIFIST -> true;
            case NEUTRAL -> power(me) < 0.45 || me.getHealth() <= 5;
            case HOSTILE -> me.getHealth() <= 4 && pers.caution > 0.6f && !me.getInventory().contains(Material.GOLDEN_APPLE);
        };
    }

    // ===================================================================== combat
    private void combat(Player me, Player tgt) {
        Entity te = ((CraftEntity) tgt).getHandle();
        double d = reach(te);
        boolean los = bot.hasLineOfSight(te);
        if (blunderLeft > 0) blunderLeft--; else if (rnd.nextFloat() < skill.blunder / 20f) blunderLeft = 4 + rnd.nextInt(10);
        updateStrafe();

        if (kind == Kind.ARCHER) { archer(te, d, los); return; }

        if (d >= 5.0 || !los) { approach(te); if (!los && nav.dir() != null) lookDir(nav.dir()); else aim(te, false); }
        else { nav.clear(); build.stop(); fightMove(te, d); aim(te, false); }

        if (kind == Kind.MACE) maceLaunch(me, d);
        if (skill.pearls && d > 14 && pearlCd <= 0 && me.getInventory().contains(Material.ENDER_PEARL)) throwPearl(me);
        if (maybeEat(me, d > 5)) return;
        if (d >= 5.0 && !los) return;

        // --- guard: a shield needs ~5 ticks to come up, so raise it BEFORE the enemy swings
        boolean shield = me.getInventory().getItemInOffHand().getType() == Material.SHIELD;
        if (shield && guardLeft == 0 && guardCd == 0 && !bot.isUsingItem() && d < 4.5 && rnd.nextDouble() < skill.block * 0.08) {
            bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 12 + rnd.nextInt(16); guardCd = 25 + rnd.nextInt(25);
        }
        if (t - hurtAt < 6 && shield && guardLeft == 0 && !bot.isUsingItem() && rnd.nextDouble() < skill.block) {
            bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 10 + rnd.nextInt(10);
        }

        // --- attack
        boolean inReach = d <= 3.0 && los;
        if (!inReach) engage = -1; else if (engage < 0) engage = skill.reaction + rnd.nextInt(3); else if (engage > 0) engage--;
        float scale = bot.getAttackStrengthScale(0.5f);
        boolean aimOk = angleTo(te) < 6 + skill.aimErr * 1.2;
        boolean falling = !bot.onGround() && bot.fallDistance > 0f && bot.getDeltaMovement().y < 0;
        boolean modeOk = kind == Kind.MACE ? (bot.fallDistance > 1.5f || t - lastLaunch > 80)
                : hit == Hit.SPRINT || falling || t - critSince > 22;
        boolean styled = style != null && !style.samples.isEmpty();
        if (inReach && engage == 0 && scale >= 0.93f && aimOk && modeOk && !bot.isUsingItem() && blunderLeft == 0
                && (!styled || styleSwing)) strike(me, te, skill.miss);
    }

    private boolean styleSwing;

    private void fightMove(Entity te, double d) {
        Vec3 to = te.position().subtract(bot.position());
        Vec3 n = new Vec3(to.x, 0, to.z);
        double len = n.length();
        n = len < 1e-3 ? Vec3.ZERO : n.scale(1 / len);
        Vec3 tan = new Vec3(-n.z, 0, n.x);

        if (style != null && !style.samples.isEmpty()) { styleMove(d); return; }

        double radial = Mth.clamp((d - pers.range) * 1.5, -1.0, 1.0);
        if (t - hurtAt < 8 && pers.caution > 0.5f) radial = -0.8;
        if (blunderLeft > 0) radial = 0;
        steer(n.scale(radial).add(tan.scale(strafeDir * 0.8)), 1f);

        boolean crit = hit == Hit.CRIT;
        bot.setSprinting(wtap <= 0 && !(crit && d < 3.8));
        if (wtap > 0) wtap--;
        bot.setShiftKeyDown(false);
        if (crit && bot.onGround() && d <= 3.6 && bot.getAttackStrengthScale(0.5f) > 0.55f && !bot.isUsingItem()) {
            bot.setSprinting(false); bot.setJumping(true);
        } else if (bot.onGround() && rnd.nextFloat() < 0.012f * pers.jumpiness) bot.setJumping(true);
    }

    private void updateStrafe() {
        if (--strafeLeft > 0) return;
        strafeLeft = 8 + rnd.nextInt(22);
        switch (pers.strafe) {
            case CIRCLE -> { if (rnd.nextFloat() < 0.2f) strafeDir = -strafeDir; }
            case BACK_AND_FORTH -> strafeDir = -strafeDir;
            case ERRATIC -> strafeDir = rnd.nextInt(3) - 1;
            case STRAIGHT -> strafeDir = rnd.nextFloat() < 0.3f ? (rnd.nextBoolean() ? 1 : -1) : 0;
        }
    }

    private void strike(Player me, Entity te, double missChance) {
        bot.swing(InteractionHand.MAIN_HAND);
        Bots.SWINGS.put(me.getUniqueId(), Bukkit.getCurrentTick());
        if (rnd.nextDouble() < missChance) { bot.resetAttackStrengthTicker(); return; }
        bot.attack(te);                                   // vanilla: crit, sweep, sprint-knockback, shield-break
        lastHit = t;
        if (skill.wtap) wtap = 2;
        hit = rnd.nextDouble() < skill.crit ? Hit.CRIT : Hit.SPRINT; critSince = t;
        boolean shield = me.getInventory().getItemInOffHand().getType() == Material.SHIELD;
        if (shield && guardLeft == 0 && rnd.nextDouble() < skill.block * 0.6) { bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 6 + rnd.nextInt(8); }
    }

    /** Replays the taught clip that best matches the current spacing. */
    private void styleMove(double d) {
        if (clipLeft <= 0 || clipIdx >= style.samples.size()) { clipIdx = style.pick(d, rnd); clipLeft = 15 + rnd.nextInt(20); }
        Style.Sample s = style.samples.get(clipIdx++); clipLeft--;
        bot.zza = s.f(); bot.xxa = s.s();
        bot.setSprinting(s.sp() && s.f() > 0);
        bot.setShiftKeyDown(s.sn());
        if (s.j() && bot.onGround()) bot.setJumping(true);
        styleSwing = s.sw();
        boolean shield = bot.getBukkitEntity().getInventory().getItemInOffHand().getType() == Material.SHIELD;
        if (shield && s.bl() && !bot.isUsingItem()) bot.startUsingItem(InteractionHand.OFF_HAND);
        else if (!s.bl() && bot.isUsingItem() && guardLeft == 0 && !eating) bot.stopUsingItem();
    }

    /** Smart chase: follow a real path; if there is none or we are stuck, dig or build toward the target. */
    private void approach(Entity te) {
        nav.followEntity(te);
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir != null) {
            steer(dir, 1f); bot.setSprinting(true);
            if (nav.wantJump()) bot.setJumping(true);
        } else {
            Vec3 dd = te.position().subtract(bot.position());
            steer(dd, 1f); bot.setSprinting(true);
        }
        if (nav.blocked() && build.solve(te.position())) { bot.zza = bot.zza * 0.5f; } else if (!nav.blocked()) build.stop();
    }

    private void archer(Entity te, double d, boolean los) {
        aim(te, true);
        if (!los || d > 22) { approach(te); return; }
        nav.clear();
        Vec3 to = te.position().subtract(bot.position());
        Vec3 n = new Vec3(to.x, 0, to.z).normalize();
        Vec3 tan = new Vec3(-n.z, 0, n.x);
        double radial = d < 8 ? -1 : d > 15 ? 0.7 : 0;
        steer(n.scale(radial).add(tan.scale(strafeDir * 0.7)), 1f);
        bot.setSprinting(false);
        if (!bot.isUsingItem()) { if (--bowCd <= 0) { bot.startUsingItem(InteractionHand.MAIN_HAND); draw = 0; } }
        else if (++draw >= 20 + rnd.nextInt(4)) { bot.releaseUsingItem(); bowCd = 6 + rnd.nextInt(8); draw = 0; }
    }

    private void maceLaunch(Player me, double d) {
        if (bot.onGround() && d < 7 && t - lastLaunch > 60 && me.getInventory().contains(Material.WIND_CHARGE)) {
            bot.setXRot(90f);
            me.launchProjectile(WindCharge.class, new Vector(0, -0.8, 0));
            me.getInventory().removeItem(new ItemStack(Material.WIND_CHARGE, 1));
            bot.setJumping(true); lastLaunch = t;
        }
    }
    private void throwPearl(Player me) {
        me.launchProjectile(EnderPearl.class, me.getEyeLocation().getDirection().multiply(1.5));
        me.getInventory().removeItem(new ItemStack(Material.ENDER_PEARL, 1));
        pearlCd = 200;
    }
    private boolean maybeEat(Player me, boolean safe) {
        if (skill == Skill.NOOB) return false;
        if (eating) { if (safe) bot.zza = 0; return true; }
        if (safe && me.getHealth() <= 8 && eatCd <= 0) {
            int s = me.getInventory().first(Material.GOLDEN_APPLE);
            if (s >= 0 && s < 9) { me.getInventory().setHeldItemSlot(s); bot.startUsingItem(InteractionHand.MAIN_HAND); eating = true; eatCd = 100; return true; }
        }
        return false;
    }

    // ===================================================================== fleeing
    private void flee(Player me, Player tgt) {
        Entity te = ((CraftEntity) tgt).getHandle();
        double d = bot.distanceTo(te);
        if (maybeEat(me, d > 7)) return;
        if (--fleeRepath <= 0) { fleeRepath = 12 + rnd.nextInt(8); pickFleePoint(te); }
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir == null) { Vec3 a = bot.position().subtract(te.position()); dir = new Vec3(a.x, 0, a.z); }
        if (dir.lengthSqr() > 1e-4) lookDir(dir);
        steer(dir, 1f); bot.setSprinting(true);
        if (nav.wantJump()) bot.setJumping(true);
        // cornered: fight back, but poorly
        if (d < 2.8 && (nav.blocked() || nav.dir() == null) && t - lastHit > 14 && bot.hasLineOfSight(te)) {
            aim(te, false);
            if (bot.getAttackStrengthScale(0.5f) > 0.9f) strike(me, te, 0.45);
        }
    }
    private void pickFleePoint(Entity te) {
        Vec3 a = bot.position().subtract(te.position());
        a = new Vec3(a.x, 0, a.z);
        if (a.lengthSqr() < 0.01) a = new Vec3(rnd.nextDouble() - 0.5, 0, rnd.nextDouble() - 0.5);
        a = a.normalize();
        for (int i = 0; i < 3; i++) {
            double ang = (rnd.nextDouble() - 0.5) * 1.2 * (i + 1);
            double cx = a.x * Math.cos(ang) - a.z * Math.sin(ang), cz = a.x * Math.sin(ang) + a.z * Math.cos(ang);
            BlockPos bp = BlockPos.containing(bot.getX() + cx * 14, bot.getY(), bot.getZ() + cz * 14);
            if (nav.goToPos(bp)) return;
        }
    }

    // ===================================================================== idle life
    private void idle(Player me) {
        if (--wanderLeft <= 0) pickActivity(me);
        switch (act) {
            case LOOK -> turnTo(wanderYaw, wanderPitch, 5f);
            case PAUSE -> { if (rnd.nextInt(40) == 0) wanderYaw += (rnd.nextFloat() - 0.5f) * 40f; turnTo(wanderYaw, 0f, 3f); }
            case WIGGLE -> {
                bot.setShiftKeyDown((t / 5) % 2 == 0);
                if (bot.onGround() && rnd.nextInt(25) == 0) bot.setJumping(true);
                turnTo(wanderYaw, wanderPitch, 6f);
            }
            default -> followActivity(me);
        }
    }
    private void followActivity(Player me) {
        if (act == Activity.CURIOUS && target != null && target.isOnline()) {
            Entity te = ((CraftEntity) target).getHandle();
            if (bot.distanceTo(te) < 3.5) { nav.clear(); lookAt(te.getEyePosition(), 0.5f); return; }
            nav.followEntity(te);
        }
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir == null) { if (!nav.active() || nav.blocked()) wanderLeft = 0; return; }
        lookDir(dir);
        steer(dir, act == Activity.STROLL ? 0.85f : 1f);
        bot.setSprinting(act == Activity.RUN);
        if (nav.wantJump() || (rnd.nextInt(act == Activity.RUN ? 18 : 70) == 0 && bot.onGround())) bot.setJumping(true);
    }
    private void pickActivity(Player me) {
        nav.clear();
        wanderLeft = 40 + rnd.nextInt(100);
        wanderYaw = bot.getYRot() + (rnd.nextFloat() - 0.5f) * 160f;
        wanderPitch = (rnd.nextFloat() - 0.5f) * 30f;
        float r = rnd.nextFloat();
        act = r < 0.20f ? Activity.LOOK : r < 0.42f ? Activity.STROLL : r < 0.52f ? Activity.RUN : r < 0.68f ? Activity.PAUSE
                : r < 0.78f ? Activity.WIGGLE : r < 0.78f + 0.14f * pers.curiosity + 0.05f ? Activity.CURIOUS : Activity.LOOT;
        switch (act) {
            case STROLL, RUN -> {
                double ang = rnd.nextDouble() * Math.PI * 2, dist = 6 + rnd.nextDouble() * 10;
                if (!nav.goToPos(BlockPos.containing(bot.getX() + Math.cos(ang) * dist, bot.getY(), bot.getZ() + Math.sin(ang) * dist))) act = Activity.PAUSE;
            }
            case CURIOUS -> {
                target = null; double bd = 20 * 20;
                for (Player p : me.getWorld().getPlayers()) {
                    if (p == me || Bots.isBot(p) || p.getGameMode() == GameMode.SPECTATOR) continue;
                    double dd = p.getLocation().distanceSquared(me.getLocation());
                    if (dd < bd) { bd = dd; target = p; }
                }
                if (target == null) act = Activity.LOOK;
            }
            case LOOT -> {
                Item best = null; double bd = 12 * 12;
                for (var e : me.getNearbyEntities(12, 5, 12))
                    if (e instanceof Item it) { double dd = it.getLocation().distanceSquared(me.getLocation()); if (dd < bd) { bd = dd; best = it; } }
                if (best == null || !nav.goToPos(BlockPos.containing(best.getX(), best.getY(), best.getZ()))) act = Activity.LOOK;
            }
            default -> {}
        }
    }

    // ===================================================================== survival
    private void survival() {
        if (bot.isInWater()) {
            bot.setJumping(true);
            if (Math.abs(bot.zza) + Math.abs(bot.xxa) > 0.1f) bot.setSprinting(true);   // sprinting in water = swimming pose
        }
        if (bot.isInLava()) bot.setJumping(true);
    }

    // ===================================================================== aiming and steering helpers
    private Entity handleOf(Player p) { return ((CraftEntity) p).getHandle(); }

    private double reach(Entity te) {
        Vec3 e = bot.getEyePosition(); AABB b = te.getBoundingBox();
        return e.distanceTo(new Vec3(Mth.clamp(e.x, b.minX, b.maxX), Mth.clamp(e.y, b.minY, b.maxY), Mth.clamp(e.z, b.minZ, b.maxZ)));
    }
    private double angleTo(Entity te) {
        Vec3 look = bot.getLookAngle();
        Vec3 to = te.getBoundingBox().getCenter().subtract(bot.getEyePosition()).normalize();
        return Math.toDegrees(Math.acos(Mth.clamp(look.dot(to), -1.0, 1.0)));
    }
    private void aim(Entity te, boolean lead) {
        Vec3 eye = bot.getEyePosition();
        Vec3 at = te.getBoundingBox().getCenter().add(0, te.getBbHeight() * 0.15, 0);
        if (lead) at = at.add(te.getDeltaMovement().scale(eye.distanceTo(at) / 2.5));
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z, h = Math.sqrt(dx * dx + dz * dz);
        float ty = (float) (Mth.atan2(dz, dx) * 57.29578) - 90f, tp = (float) -(Mth.atan2(dy, h) * 57.29578);
        if (lead) tp -= Math.min(15f, (float) eye.distanceTo(at) * 0.5f);
        if (--wobbleLeft <= 0) {
            wobbleLeft = 5 + rnd.nextInt(8);
            wobY = (float) rnd.nextGaussian() * skill.aimErr; wobP = (float) rnd.nextGaussian() * skill.aimErr * 0.5f;
        }
        turnTo(ty + wobY, tp + wobP, skill.turn * pers.turnVar * (0.6f + rnd.nextFloat() * 0.8f));
    }
    void lookAt(Vec3 p, float ease) {
        Vec3 eye = bot.getEyePosition();
        double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z, h = Math.sqrt(dx * dx + dz * dz);
        turnTo((float) (Mth.atan2(dz, dx) * 57.29578) - 90f, (float) -(Mth.atan2(dy, h) * 57.29578), 60f, ease);
    }
    private void lookDir(Vec3 dir) { turnTo((float) (Mth.atan2(dir.z, dir.x) * 57.29578) - 90f, 6f, 16f); }
    private void turnTo(float ty, float tp, float max) { turnTo(ty, tp, max, skill.ease); }
    void turnTo(float ty, float tp, float max, float ease) {
        float y = bot.getYRot() + Mth.clamp(Mth.wrapDegrees(ty - bot.getYRot()) * ease, -max, max);
        float p = Mth.clamp(bot.getXRot() + Mth.clamp((tp - bot.getXRot()) * ease, -max, max), -90f, 90f);
        bot.setYRot(y); bot.setXRot(p); bot.setYHeadRot(y);
    }
    /** Moves in a WORLD direction regardless of where the bot is looking (so it can strafe while aiming). */
    void steer(Vec3 v, float speed) {
        double len = Math.hypot(v.x, v.z);
        if (len < 1e-4) return;
        double dx = v.x / len, dz = v.z / len;
        double yaw = Math.toRadians(bot.getYRot());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw), lx = Math.cos(yaw), lz = Math.sin(yaw);
        double m = Math.min(1.0, len) < 0.99 ? len : 1.0;
        bot.zza += (float) ((dx * fx + dz * fz) * speed * m);
        bot.xxa += (float) ((dx * lx + dz * lz) * speed * m);
    }
}
