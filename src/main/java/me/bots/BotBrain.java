package me.bots;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.WindCharge;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.Random;
import java.util.UUID;

/**
 * Decision making. Combat is modelled on how real players fight:
 * sprint into the first hit, hold W the whole exchange, strafe while sprinting, jump-crit when the
 * cooldown is nearly back, keep hitting when the enemy is knocked back (combo), swap to an axe to break shields.
 */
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

    private LivingEntity target; private Player curious;
    private UUID provoker; private int provokedAt = -9999;
    private Mode lastMode = Mode.IDLE; private Activity act = Activity.PAUSE; private Hit hit = Hit.SPRINT;
    private int t, engage, guardLeft, guardCd, wtap, hurtAt = -99, lastHit = -99, critSince, strafeLeft, wanderLeft, blunderLeft,
            eatCd, pearlCd = 80, bowCd, draw, lastLaunch = -200, clipIdx, clipLeft, wobbleLeft, fleeRepath,
            exStart, lastContact = -99, baitLeft, blockSeen, swapCd, stapLeft, comboHits;
    private float strafeDir = 1f, wobY, wobP, wanderYaw, wanderPitch;
    private boolean eating, inExchange, styleSwing;

    public BotBrain(BotPlayer bot, Skill s, Gear g, Kind k, Disposition d, Personality p) {
        this.bot = bot; this.skill = s; this.gear = g; this.kind = k; this.disp = d; this.pers = p;
        this.nav = new Navigator(bot);
        this.build = new Builder(bot, this);
    }

    /** Called when something damages this bot (a player OR a mob). */
    public void provoke(LivingEntity attacker) { provoker = attacker.getUniqueId(); provokedAt = t; hurtAt = t; }

    // ===================================================================== main tick
    public void tick() {
        t++;
        Player me = bot.getBukkitEntity();
        bot.zza = 0; bot.xxa = 0; bot.setJumping(false);
        if (eatCd > 0) eatCd--;
        if (pearlCd > 0) pearlCd--;
        if (guardCd > 0) guardCd--;
        if (swapCd > 0) swapCd--;
        if (t % 100 == 0 && me.getFoodLevel() < 14) me.setFoodLevel(18);   // no free saturation: regen stays realistic
        if (eating && !bot.isUsingItem()) { eating = false; me.getInventory().setHeldItemSlot(0); }
        if (guardLeft > 0 && --guardLeft == 0 && !eating) bot.stopUsingItem();
        if (bot.isUsingItem() && guardLeft > 0 && shieldOnCooldown(me)) { bot.stopUsingItem(); guardLeft = 0; }   // axe broke the shield

        LivingEntity tgt = chooseTarget(me);
        Mode mode = walk || tgt == null ? Mode.IDLE : shouldFlee(me) ? Mode.FLEE : Mode.COMBAT;
        if (mode != lastMode) { nav.clear(); build.stop(); wanderLeft = 0; lastMode = mode; if (mode != Mode.COMBAT) inExchange = false; }
        switch (mode) {
            case COMBAT -> combat(me, tgt);
            case FLEE -> flee(me, tgt);
            default -> idle(me);
        }
        survival();

        // using an item (shield, eating, bow) slows you to 20%; sneaking to 30%. The server doesn't do that for us.
        if (bot.isUsingItem()) { bot.zza *= 0.2f; bot.xxa *= 0.2f; bot.setSprinting(false); }
        if (bot.isShiftKeyDown()) { bot.zza *= 0.3f; bot.xxa *= 0.3f; }
        bot.zza = Mth.clamp(bot.zza, -1f, 1f);
        bot.xxa = Mth.clamp(bot.xxa, -1f, 1f);
    }

    private boolean shieldOnCooldown(Player me) { return me.hasCooldown(Material.SHIELD); }
    private boolean hasShield(Player me) { return me.getInventory().getItemInOffHand().getType() == Material.SHIELD; }

    // ===================================================================== targeting / mood
    private LivingEntity chooseTarget(Player me) {
        if (walk) return null;
        LivingEntity prov = null;
        if (provoker != null && Bukkit.getEntity(provoker) instanceof LivingEntity le) prov = le;
        boolean provoked = prov != null && prov != me && valid(me, prov) && t - provokedAt < 400;
        LivingEntity mob = threatMob(me);

        LivingEntity playerTarget = null;
        if (provoked) playerTarget = prov;
        else if (disp == Disposition.HOSTILE) {
            if (target instanceof Player && valid(me, target)) playerTarget = target;
            else {
                double bd = Bots.aggro * Bots.aggro;
                for (Player p : me.getWorld().getPlayers()) {
                    if (p == me || !valid(me, p)) continue;
                    if (Bots.isBot(p) && !Bots.fightBots) continue;
                    double dd = p.getLocation().distanceSquared(me.getLocation());
                    if (dd < bd) { bd = dd; playerTarget = p; }
                }
            }
        }
        LivingEntity pick = playerTarget;
        if (mob != null && (playerTarget == null || mob.getLocation().distanceSquared(me.getLocation()) < playerTarget.getLocation().distanceSquared(me.getLocation())))
            pick = mob;
        return target = pick;
    }
    /** A hostile mob that is hunting the bot or is right next to it. */
    private LivingEntity threatMob(Player me) {
        LivingEntity best = null; double bd = 64;
        for (org.bukkit.entity.Entity e : me.getNearbyEntities(8, 4, 8)) {
            if (!(e instanceof Monster m) || !m.isValid()) continue;
            double dd = m.getLocation().distanceSquared(me.getLocation());
            if ((m.getTarget() == me || dd < 16) && dd < bd) { bd = dd; best = m; }
        }
        return best;
    }
    private boolean valid(Player me, LivingEntity e) {
        if (e == me || !e.isValid() || e.isDead() || !e.getWorld().equals(me.getWorld())) return false;
        if (e.getLocation().distanceSquared(me.getLocation()) > 64 * 64) return false;
        if (e instanceof Player p) return p.isOnline() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
        return true;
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
    private void combat(Player me, LivingEntity tgt) {
        Entity te = ((CraftEntity) tgt).getHandle();
        double d = reach(te);
        boolean los = bot.hasLineOfSight(te);
        if (blunderLeft > 0) blunderLeft--; else if (rnd.nextFloat() < skill.blunder / 20f) blunderLeft = 3 + rnd.nextInt(8);
        updateStrafe();
        if (kind == Kind.ARCHER) { archer(te, d, los); return; }

        selectWeapon(me, tgt);
        boolean contact = d < 4.2 && los;

        // ---- exchange bookkeeping: one "exchange" = one continuous stretch of close fighting
        if (contact) {
            if (!inExchange) {
                inExchange = true; exStart = t; hit = Hit.SPRINT; comboHits = 0;
                engage = skill.reaction + rnd.nextInt(3);
                baitLeft = rnd.nextDouble() < skill.ordinal() * 0.11 ? 3 + rnd.nextInt(4) : 0;   // occasional S-tap bait to open
            }
            lastContact = t;
            if (engage > 0) engage--;
        } else if (inExchange && t - lastContact > 30) inExchange = false;

        // ---- eating / healing (retreat while doing it)
        if (maybeHeal(me, te, d)) return;

        // ---- movement
        if (!contact) {
            approach(te);
            if (!los && nav.dir() != null) lookDir(nav.dir()); else aim(te, false);
            if (d > 6 && bot.onGround() && rnd.nextFloat() < 0.05f * pers.jumpiness) bot.setJumping(true);   // sprint-jump to close distance
        } else {
            nav.clear(); build.stop();
            fightMove(te, d);
            aim(te, false);
        }

        if (kind == Kind.MACE) maceLaunch(me, d);
        if (skill.pearls && d > 14 && pearlCd <= 0 && me.getInventory().contains(Material.ENDER_PEARL)) throwPearl(me);
        if (!contact) return;

        // ---- shield: used sparingly and unpredictably, like a person would
        if (hasShield(me) && !shieldOnCooldown(me) && !bot.isUsingItem() && guardLeft == 0 && guardCd == 0 && d < 4.5 && !eating) {
            boolean enemyAxe = tgt instanceof Player tp && tp.getInventory().getItemInMainHand().getType().name().endsWith("_AXE");
            double chance = skill.block * 0.012 * (enemyAxe ? 0.3 : 1.0);                        // random raise
            if (t - hurtAt < 5 && me.getHealth() < 12) chance = Math.max(chance, skill.block * 0.18);   // flinch-block when hurt and low
            if (rnd.nextDouble() < chance) { bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 8 + rnd.nextInt(14); guardCd = 30 + rnd.nextInt(40); }
        }
        float scale = bot.getAttackStrengthScale(0.5f);
        if (guardLeft > 0 && scale >= 0.9f && d <= 3.0 && rnd.nextFloat() < 0.4f) { bot.stopUsingItem(); guardLeft = 0; }   // drop shield to swing

        // ---- attack
        boolean inReach = d <= 3.0 && los;
        boolean aimOk = angleTo(te) < 10 + skill.aimErr;
        boolean falling = !bot.onGround() && bot.fallDistance > 0f && bot.getDeltaMovement().y < 0;
        boolean modeOk = kind == Kind.MACE ? (bot.fallDistance > 1.5f || t - lastLaunch > 80)
                : hit == Hit.SPRINT || falling || t - critSince > 26;
        boolean styled = style != null && !style.samples.isEmpty();
        if (inReach && engage <= 0 && scale >= 0.95f && aimOk && modeOk && !bot.isUsingItem() && blunderLeft == 0
                && (!styled || styleSwing)) strike(me, te);
    }

    /** Close-range footwork. Real players hold W and sprint-strafe; they rarely back up. */
    private void fightMove(Entity te, double d) {
        if (style != null && !style.samples.isEmpty()) { styleMove(d); return; }
        Vec3 to = te.position().subtract(bot.position());
        Vec3 n = new Vec3(to.x, 0, to.z);
        double len = n.length();
        n = len < 1e-3 ? Vec3.ZERO : n.scale(1 / len);
        Vec3 tan = new Vec3(-n.z, 0, n.x);

        boolean opening = t - exStart < 14;
        double fwd = d > 1.7 ? 1.0 : 0.15;
        double side = (opening ? 0.8 : 0.35) * strafeDir;
        if (baitLeft > 0) { baitLeft--; fwd = -1; side *= 0.4; }                           // S-tap bait at the start
        else if (stapLeft > 0) { stapLeft--; fwd = -0.7; }                                  // S-tap after a hit to keep spacing
        else if (t - hurtAt < 5 && me().getHealth() < 7 && pers.caution > 0.5f) fwd = -0.6; // only a cautious, low-HP bot backs off
        if (blunderLeft > 0) fwd *= 0.2;
        steer(n.scale(fwd).add(tan.scale(side)), 1f);

        boolean airborne = !bot.onGround();
        // a jump crit only works when you are NOT sprinting at the moment of the hit
        bot.setSprinting(wtap <= 0 && fwd > 0 && !(hit == Hit.CRIT && airborne));
        if (wtap > 0) wtap--;
        bot.setShiftKeyDown(false);

        if (hit == Hit.CRIT && bot.onGround() && d <= 3.8 && bot.getAttackStrengthScale(0.5f) >= 0.45f && !bot.isUsingItem() && fwd > 0) {
            bot.setSprinting(true); bot.setJumping(true);                                    // jump with sprint, hit on the way down
        } else if (bot.onGround() && !bot.isUsingItem() && rnd.nextFloat() < 0.006f * pers.jumpiness) bot.setJumping(true);
    }
    private Player me() { return bot.getBukkitEntity(); }

    private void updateStrafe() {
        if (--strafeLeft > 0) return;
        strafeLeft = 6 + rnd.nextInt(16);
        switch (pers.strafe) {
            case CIRCLE -> { if (rnd.nextFloat() < 0.25f) strafeDir = -strafeDir; }
            case BACK_AND_FORTH -> strafeDir = -strafeDir;
            case ERRATIC -> strafeDir = rnd.nextBoolean() ? 1 : -1;
            case STRAIGHT -> strafeDir = rnd.nextFloat() < 0.4f ? (rnd.nextBoolean() ? 1 : -1) : strafeDir * 0.5f;
        }
    }

    private void strike(Player me, Entity te) {
        bot.swing(InteractionHand.MAIN_HAND);
        Bots.SWINGS.put(me.getUniqueId(), Bukkit.getCurrentTick());
        if (rnd.nextDouble() < skill.miss * 0.5) { bot.resetAttackStrengthTicker(); return; }   // whiff
        boolean wasCrit = hit == Hit.CRIT;
        bot.attack(te);                                   // vanilla: crit, sweep, sprint-knockback, shield-break
        lastHit = t; comboHits++;
        if (skill.wtap) wtap = 1;                          // brief sprint reset (vanilla already drops sprint on a sprint hit)
        if (skill.ordinal() >= 2 && !wasCrit && rnd.nextFloat() < 0.35f) stapLeft = 2 + rnd.nextInt(3);   // S-tap to stretch the combo
        // next hit: after the opening sprint hit, good players chain crits whenever the enemy is in range
        hit = (comboHits >= 1 && rnd.nextDouble() < skill.crit) ? Hit.CRIT : Hit.SPRINT;
        critSince = t;
    }

    private void selectWeapon(Player me, LivingEntity tgt) {
        if (eating || swapCd > 0 || bot.isUsingItem() || kind == Kind.MACE) return;
        boolean enemyBlocking = tgt instanceof Player tp && tp.isBlocking();
        if (enemyBlocking) blockSeen++; else blockSeen = Math.max(0, blockSeen - 2);
        int want = 0;
        if (blockSeen > 4 && !kind.equals(Kind.AXE)) {
            for (int i = 0; i < 9; i++) { ItemStack s = me.getInventory().getItem(i); if (s != null && s.getType().name().endsWith("_AXE")) { want = i; break; } }
        }
        if (me.getInventory().getHeldItemSlot() != want) { me.getInventory().setHeldItemSlot(want); swapCd = 20; }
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
        if (hasShield(me()) && !shieldOnCooldown(me()) && s.bl() && !bot.isUsingItem()) bot.startUsingItem(InteractionHand.OFF_HAND);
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
        if (nav.blocked() && build.solve(te.position())) bot.zza *= 0.5f; else if (!nav.blocked()) build.stop();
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

    private double healAt() { return switch (skill) { case NOOB -> 0; case AVERAGE -> 5; case GOOD -> 8; case PRO -> 10; }; }
    /** Eats a golden apple when low, in a gap in the fight, and backs away while chewing. */
    private boolean maybeHeal(Player me, Entity te, double d) {
        if (eating) {
            Vec3 away = bot.position().subtract(te.position());
            if (d < 6) steer(new Vec3(away.x, 0, away.z), 0.8f);
            return true;
        }
        if (me.getHealth() <= healAt() && eatCd <= 0 && d > 3.3) {
            int s = me.getInventory().first(Material.GOLDEN_APPLE);
            if (s >= 0 && s < 9) {
                me.getInventory().setHeldItemSlot(s); bot.startUsingItem(InteractionHand.MAIN_HAND);
                eating = true; eatCd = 120; return true;
            }
        }
        return false;
    }

    // ===================================================================== fleeing
    private void flee(Player me, LivingEntity tgt) {
        Entity te = ((CraftEntity) tgt).getHandle();
        double d = bot.distanceTo(te);
        if (maybeHeal(me, te, d > 7 ? 99 : d)) return;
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
            if (bot.getAttackStrengthScale(0.5f) > 0.9f && rnd.nextFloat() < 0.6f) strike(me, te);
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
        if (act == Activity.CURIOUS && curious != null && curious.isOnline()) {
            Entity te = ((CraftEntity) curious).getHandle();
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
        if (bot.isInWater()) {   // common sense: get out of the water
            BlockPos shore = findShore();
            if (shore != null && nav.goToPos(shore)) { act = Activity.RUN; return; }
        }
        float r = rnd.nextFloat();
        act = r < 0.20f ? Activity.LOOK : r < 0.42f ? Activity.STROLL : r < 0.52f ? Activity.RUN : r < 0.68f ? Activity.PAUSE
                : r < 0.78f ? Activity.WIGGLE : r < 0.78f + 0.14f * pers.curiosity + 0.05f ? Activity.CURIOUS : Activity.LOOT;
        switch (act) {
            case STROLL, RUN -> {
                double ang = rnd.nextDouble() * Math.PI * 2, dist = 6 + rnd.nextDouble() * 10;
                if (!nav.goToPos(BlockPos.containing(bot.getX() + Math.cos(ang) * dist, bot.getY(), bot.getZ() + Math.sin(ang) * dist))) act = Activity.PAUSE;
            }
            case CURIOUS -> {
                curious = null; double bd = 20 * 20;
                for (Player p : me.getWorld().getPlayers()) {
                    if (p == me || Bots.isBot(p) || p.getGameMode() == GameMode.SPECTATOR) continue;
                    double dd = p.getLocation().distanceSquared(me.getLocation());
                    if (dd < bd) { bd = dd; curious = p; }
                }
                if (curious == null) act = Activity.LOOK;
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
    /** Finds nearby dry land with air above it. */
    private BlockPos findShore() {
        ServerLevel lv = bot.serverLevel(); BlockPos c = bot.blockPosition();
        for (int r = 2; r <= 14; r += 2)
            for (int k = 0; k < 10; k++) {
                double ang = rnd.nextDouble() * Math.PI * 2;
                BlockPos p = c.offset((int) (Math.cos(ang) * r), 0, (int) (Math.sin(ang) * r));
                for (int dy = 3; dy >= -3; dy--) {
                    BlockPos q = p.offset(0, dy, 0), below = q.below();
                    if (lv.getBlockState(q).isAir() && lv.getBlockState(q.above()).isAir()
                            && !lv.getBlockState(below).getCollisionShape(lv, below).isEmpty() && lv.getBlockState(below).getFluidState().isEmpty()) return q;
                }
            }
        return null;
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
            wobY = (float) rnd.nextGaussian() * skill.aimErr * 0.6f; wobP = (float) rnd.nextGaussian() * skill.aimErr * 0.3f;
        }
        turnTo(ty + wobY, tp + wobP, skill.turn * pers.turnVar * (0.7f + rnd.nextFloat() * 0.6f));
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
        double m = len < 0.99 ? len : 1.0;
        bot.zza += (float) ((dx * fx + dz * fz) * speed * m);
        bot.xxa += (float) ((dx * lx + dz * lz) * speed * m);
    }
}
