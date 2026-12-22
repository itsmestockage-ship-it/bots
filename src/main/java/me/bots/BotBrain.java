package me.bots;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Random;
import java.util.UUID;

/**
 * Decision making. Combat is modelled on how real players fight: sprint into the first hit, hold W through the
 * exchange, strafe while sprinting, jump-crit when the cooldown is nearly back, keep hitting through knockback
 * (combo), swap to an axe to break shields. Everything that uses an item uses the real vanilla item-use path,
 * so animations and sounds match what a player does.
 */
public final class BotBrain {
    private enum Mode { IDLE, COMBAT, FLEE }
    private enum Activity { LOOK, STROLL, RUN, PAUSE, WIGGLE, CURIOUS, LOOT, CHOP, HIDE }
    private enum Hit { SPRINT, CRIT }
    private enum Dig { NONE, DOWN, SEAL, WAIT, EXIT }

    private final BotPlayer bot;
    private final Random rnd = new Random();
    public Skill skill; public Gear gear; public Kind kind; public Disposition disp;
    public final Personality pers;
    public Style style; public boolean walk;
    final Navigator nav; final Builder build;

    private LivingEntity target; private Player curious, hideFrom;
    private UUID provoker; private int provokedAt = -9999;
    private Mode lastMode = Mode.IDLE; private Activity act = Activity.PAUSE; private Hit hit = Hit.SPRINT; private Dig dig = Dig.NONE;
    private int t, engage, guardLeft, guardCd, wtap, hurtAt = -99, lastHit = -99, critSince, strafeLeft, wanderLeft, blunderLeft,
            eatCd, pearlCd = 80, bowCd, draw, lastLaunch = -200, clipIdx, clipLeft, wobbleLeft, fleeRepath,
            exStart, lastContact = -99, baitLeft, blockSeen, swapCd, stapLeft, comboHits, restoreAt, webCd, lastDig = -9999,
            holeY, waitLeft, chopped;
    private float strafeDir = 1f, wobY, wobP, wanderYaw, wanderPitch;
    private boolean eating, inExchange, styleSwing, forceLoot;
    private BlockPos chopLog;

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
        bot.setShiftKeyDown(false);                       // sneaking is set fresh each tick by whatever wants it (fixes "stuck crouching")
        if (Settings.on("paused")) { bot.setSprinting(false); return; }
        if (eatCd > 0) eatCd--;
        if (pearlCd > 0) pearlCd--;
        if (guardCd > 0) guardCd--;
        if (swapCd > 0) swapCd--;
        if (webCd > 0) webCd--;
        if (t % 100 == 0 && me.getFoodLevel() < 14) me.setFoodLevel(18);
        if (restoreAt > 0 && t >= restoreAt && !eating) { me.getInventory().setHeldItemSlot(mainSlot(me)); restoreAt = 0; }
        if (eating && !bot.isUsingItem()) { eating = false; me.getInventory().setHeldItemSlot(mainSlot(me)); }
        if (guardLeft > 0 && --guardLeft == 0 && !eating) bot.stopUsingItem();
        if (bot.isUsingItem() && guardLeft > 0 && shieldOnCooldown(me)) { bot.stopUsingItem(); guardLeft = 0; }

        LivingEntity tgt = chooseTarget(me);
        Mode mode = walk || tgt == null ? Mode.IDLE : shouldFlee(me) ? Mode.FLEE : Mode.COMBAT;
        if (mode != lastMode) {
            nav.clear(); build.stop(); wanderLeft = 0; lastMode = mode;
            if (mode != Mode.COMBAT) inExchange = false;
            if (mode != Mode.FLEE) dig = Dig.NONE;
        }
        switch (mode) {
            case COMBAT -> combat(me, tgt);
            case FLEE -> flee(me, tgt);
            default -> idle(me);
        }
        survival();

        // using an item (shield, eating, bow) slows you to 20%; sneaking to 30%. The server doesn't do that for us.
        if (bot.isUsingItem()) { bot.zza *= 0.2f; bot.xxa *= 0.2f; bot.setSprinting(false); }
        if (bot.isShiftKeyDown()) { bot.zza *= 0.3f; bot.xxa *= 0.3f; bot.setSprinting(false); }
        bot.zza = Mth.clamp(bot.zza, -1f, 1f);
        bot.xxa = Mth.clamp(bot.xxa, -1f, 1f);
    }

    private boolean shieldOnCooldown(Player me) { return me.hasCooldown(Material.SHIELD); }
    private boolean hasShield(Player me) { return me.getInventory().getItemInOffHand().getType() == Material.SHIELD; }
    private Player me() { return bot.getBukkitEntity(); }

    // ===================================================================== inventory helpers
    private int hotbarSlot(Player me, Material m) {
        for (int i = 0; i < 9; i++) { ItemStack s = me.getInventory().getItem(i); if (s != null && s.getType() == m) return i; }
        return -1;
    }
    /** Hotbar slot of this bot's main weapon (works with custom kits where the weapon is not in slot 0). */
    private int mainSlot(Player me) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = me.getInventory().getItem(i); if (s == null) continue;
            String n = s.getType().name();
            boolean ok = switch (kind) { case SWORD -> n.endsWith("_SWORD"); case AXE -> n.endsWith("_AXE"); case MACE -> n.equals("MACE"); case ARCHER -> n.endsWith("BOW"); };
            if (ok) return i;
        }
        for (int i = 0; i < 9; i++) { ItemStack s = me.getInventory().getItem(i); if (s != null && isWeapon(s.getType())) return i; }
        return 0;
    }
    private boolean isWeapon(Material m) { String n = m.name(); return n.endsWith("_SWORD") || n.endsWith("_AXE") || m == Material.MACE || m == Material.TRIDENT; }

    /** Uses an item the way a player does: right-click through the vanilla path (real throw, sound, arm swing). */
    private boolean useHotbar(Player me, int slot) {
        if (slot < 0 || slot > 8) return false;
        me.getInventory().setHeldItemSlot(slot);
        net.minecraft.world.item.ItemStack st = bot.getInventory().getItem(slot);
        if (st.isEmpty()) return false;
        bot.gameMode.useItem(bot, bot.level(), st, InteractionHand.MAIN_HAND);
        bot.swing(InteractionHand.MAIN_HAND);
        restoreAt = t + 8;
        return true;
    }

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
                    if (Bots.isBot(p) && !Settings.on("fight-bots")) continue;
                    double dd = p.getLocation().distanceSquared(me.getLocation());
                    if (dd < bd) { bd = dd; playerTarget = p; }
                }
            }
        } else if (disp == Disposition.PACIFIST) {
            playerTarget = nearestScary(me, 8);          // pacifists run from anyone who walks up to them
        }
        LivingEntity pick = playerTarget;
        if (mob != null && (playerTarget == null || mob.getLocation().distanceSquared(me.getLocation()) < playerTarget.getLocation().distanceSquared(me.getLocation())))
            pick = mob;
        return target = pick;
    }
    private LivingEntity threatMob(Player me) {
        LivingEntity best = null; double bd = 64;
        for (org.bukkit.entity.Entity e : me.getNearbyEntities(8, 4, 8)) {
            if (!(e instanceof Monster m) || !m.isValid()) continue;
            double dd = m.getLocation().distanceSquared(me.getLocation());
            if ((m.getTarget() == me || dd < 16) && dd < bd) { bd = dd; best = m; }
        }
        return best;
    }
    /** Nearest real player, or hostile bot, within range. */
    private Player nearestScary(Player me, double range) {
        Player best = null; double bd = range * range;
        for (Player p : me.getWorld().getPlayers()) {
            if (p == me || !valid(me, p)) continue;
            BotPlayer ob = Bots.bot(p);
            if (ob != null && (ob.brain == null || ob.brain.disp != Disposition.HOSTILE)) continue;
            double dd = p.getLocation().distanceSquared(me.getLocation());
            if (dd < bd) { bd = dd; best = p; }
        }
        return best;
    }
    private boolean valid(Player me, LivingEntity e) {
        if (e == me || !e.isValid() || e.isDead() || !e.getWorld().equals(me.getWorld())) return false;
        if (e.getLocation().distanceSquared(me.getLocation()) > 64 * 64) return false;
        if (e instanceof Player p) return p.isOnline() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
        return true;
    }
    private double power(Player me) {
        double armor = Mth.clamp(bot.getArmorValue() / 20.0, 0, 1);
        double hp = me.getHealth() / 20.0;
        ItemStack w = me.getInventory().getItem(mainSlot(me));
        boolean weapon = w != null && isWeapon(w.getType());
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

        if (contact) {
            if (!inExchange) {
                inExchange = true; exStart = t; comboHits = 0;
                hit = rnd.nextDouble() < skill.crit * 0.4 ? Hit.CRIT : Hit.SPRINT;   // good players sometimes open with a crit
                engage = skill.reaction + rnd.nextInt(3);
                baitLeft = rnd.nextDouble() < skill.ordinal() * 0.11 ? 3 + rnd.nextInt(4) : 0;
            }
            lastContact = t;
            if (engage > 0) engage--;
        } else if (inExchange && t - lastContact > 30) inExchange = false;

        if (maybeHeal(me, te, d)) return;
        maybeWeb(me, te, d);

        if (!contact) {
            approach(me, te, d);
            if (!los && nav.dir() != null) lookDir(nav.dir()); else aim(te, false);
            if (d > 6 && bot.onGround() && rnd.nextFloat() < 0.05f * pers.jumpiness) bot.setJumping(true);
        } else {
            nav.clear(); build.stop();
            fightMove(te, d);
            aim(te, false);
        }

        if (kind == Kind.MACE && d < 7 && bot.onGround()) windBoost(me);
        if (skill.pearls && Settings.on("pearls") && d > 14 && pearlCd <= 0) throwPearl(me, te, d);
        if (!contact) return;

        // ---- shield: used sparingly and unpredictably, like a person would
        if (hasShield(me) && !shieldOnCooldown(me) && !bot.isUsingItem() && guardLeft == 0 && guardCd == 0 && d < 4.5 && !eating) {
            boolean enemyAxe = tgt instanceof Player tp && tp.getInventory().getItemInMainHand().getType().name().endsWith("_AXE");
            double chance = skill.block * 0.012 * (enemyAxe ? 0.3 : 1.0);
            if (t - hurtAt < 5 && me.getHealth() < 12) chance = Math.max(chance, skill.block * 0.18);
            if (rnd.nextDouble() < chance) { bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 8 + rnd.nextInt(14); guardCd = 30 + rnd.nextInt(40); }
        }
        float scale = bot.getAttackStrengthScale(0.5f);
        if (guardLeft > 0 && scale >= 0.9f && d <= 3.0 && rnd.nextFloat() < 0.4f) { bot.stopUsingItem(); guardLeft = 0; }

        // ---- attack
        boolean inReach = d <= 3.0 && los;
        boolean aimOk = angleTo(te) < 10 + skill.aimErr;
        boolean falling = !bot.onGround() && bot.fallDistance > 0f && bot.getDeltaMovement().y < 0;
        boolean modeOk = kind == Kind.MACE ? (bot.fallDistance > 1.5f || t - lastLaunch > 80)
                : hit == Hit.SPRINT || falling || t - critSince > 26;
        boolean styled = style != null && !style.samples.isEmpty();
        if (inReach && engage <= 0 && scale >= 0.95f && aimOk && modeOk && !bot.isUsingItem() && blunderLeft == 0 && (!styled || styleSwing)) {
            if (!isWeapon(me.getInventory().getItemInMainHand().getType()) && !eating) {      // never punch with a pickaxe
                me.getInventory().setHeldItemSlot(mainSlot(me)); swapCd = 6;
            } else strike(me, te);
        }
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
        if (baitLeft > 0) { baitLeft--; fwd = -1; side *= 0.4; }
        else if (stapLeft > 0) { stapLeft--; fwd = -0.7; }
        else if (t - hurtAt < 5 && me().getHealth() < 7 && pers.caution > 0.5f) fwd = -0.6;
        if (blunderLeft > 0) fwd *= 0.2;
        steer(n.scale(fwd).add(tan.scale(side)), 1f);

        boolean airborne = !bot.onGround();
        // a jump crit only works when you are NOT sprinting at the moment of the hit
        bot.setSprinting(wtap <= 0 && fwd > 0 && !(hit == Hit.CRIT && airborne));
        if (wtap > 0) wtap--;

        if (hit == Hit.CRIT && bot.onGround() && d <= 3.8 && bot.getAttackStrengthScale(0.5f) >= 0.45f && !bot.isUsingItem() && fwd > 0) {
            bot.setSprinting(true); bot.setJumping(true);
        } else if (bot.onGround() && !bot.isUsingItem() && rnd.nextFloat() < 0.006f * pers.jumpiness) bot.setJumping(true);
    }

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
        if (Settings.on("debug"))
            Bots.debug(String.format("%s swings: damageAttr=%.1f cooldown=%.2f sprint=%b fall=%.2f onGround=%b held=%s", bot.botName,
                    bot.getAttributeValue(Attributes.ATTACK_DAMAGE), bot.getAttackStrengthScale(0.5f), bot.isSprinting(),
                    (double) bot.fallDistance, bot.onGround(), me.getInventory().getItemInMainHand().getType()));
        bot.swing(InteractionHand.MAIN_HAND);
        Bots.SWINGS.put(me.getUniqueId(), Bukkit.getCurrentTick());
        if (rnd.nextDouble() < skill.miss * 0.5) { bot.resetAttackStrengthTicker(); return; }
        boolean wasCrit = hit == Hit.CRIT;
        bot.attack(te);
        lastHit = t; comboHits++;
        if (skill.wtap) wtap = 1;
        if (skill.ordinal() >= 2 && !wasCrit && rnd.nextFloat() < 0.35f) stapLeft = 2 + rnd.nextInt(3);
        hit = (comboHits >= 1 && rnd.nextDouble() < skill.crit) ? Hit.CRIT : Hit.SPRINT;
        critSince = t;
    }

    private void selectWeapon(Player me, LivingEntity tgt) {
        if (eating || swapCd > 0 || bot.isUsingItem() || kind == Kind.MACE || restoreAt > 0) return;
        boolean enemyBlocking = tgt instanceof Player tp && tp.isBlocking();
        if (enemyBlocking) blockSeen++; else blockSeen = Math.max(0, blockSeen - 2);
        int want = mainSlot(me);
        if (blockSeen > 4 && kind != Kind.AXE) {
            for (int i = 0; i < 9; i++) { ItemStack s = me.getInventory().getItem(i); if (s != null && s.getType().name().endsWith("_AXE")) { want = i; break; } }
        }
        if (me.getInventory().getHeldItemSlot() != want) { me.getInventory().setHeldItemSlot(want); swapCd = 20; }
    }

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

    /** Smart chase: follow a real path; if there is none or we are stuck, use wind charges, dig or build toward the target. */
    private void approach(Player me, Entity te, double d) {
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
        if (nav.blocked()) {
            if (te.getY() - bot.getY() >= 3 && d < 14 && bot.onGround()) windBoost(me);          // climb a cliff with a wind charge
            if (build.solve(te.position())) bot.zza *= 0.5f;
        } else build.stop();
    }

    private void archer(Entity te, double d, boolean los) {
        aim(te, true);
        if (!los || d > 22) { approach(me(), te, d); return; }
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

    // ===================================================================== item tricks (real item use = real animation)
    /** Throws a wind charge at your own feet while jumping: the vanilla launch. */
    private void windBoost(Player me) {
        if (!Settings.on("wind-charges") || t - lastLaunch < 50) return;
        int s = hotbarSlot(me, Material.WIND_CHARGE);
        if (s < 0 || !bot.onGround()) return;
        turnTo(bot.getYRot(), 90f, 90f, 1f);
        bot.setJumping(true);
        useHotbar(me, s);
        lastLaunch = t;
    }
    private void throwPearl(Player me, Entity te, double d) {
        int s = hotbarSlot(me, Material.ENDER_PEARL);
        if (s < 0) return;
        Vec3 eye = bot.getEyePosition(), at = te.position().add(0, 1, 0);
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z, h = Math.sqrt(dx * dx + dz * dz);
        float ty = (float) (Mth.atan2(dz, dx) * 57.29578) - 90f;
        float tp = (float) -(Mth.atan2(dy, h) * 57.29578) - (float) Math.min(30, d * 0.9);
        turnTo(ty, tp, 90f, 1f);
        useHotbar(me, s);
        pearlCd = 200;
    }
    /** Weak, hurt bots drop a cobweb between themselves and whoever is chasing them. */
    private void maybeWeb(Player me, Entity te, double d) {
        if (!Settings.on("web-spam") || webCd > 0 || skill.ordinal() > 1) return;
        if (d < 1.5 || d > 5.5 || me.getHealth() > 9) return;
        Vec3 u = new Vec3(te.getX() - bot.getX(), 0, te.getZ() - bot.getZ());
        if (u.lengthSqr() < 1e-4) return;
        u = u.normalize();
        BlockPos wp = BlockPos.containing(bot.getX() + u.x * 1.3, bot.getY(), bot.getZ() + u.z * 1.3);
        if (build.placeMat(wp, Material.COBWEB)) webCd = 25 + rnd.nextInt(40);
    }

    private double healAt() { return switch (skill) { case NOOB -> 0; case AVERAGE -> 5; case GOOD -> 8; case PRO -> 10; }; }
    private boolean maybeHeal(Player me, Entity te, double d) {
        if (eating) {
            Vec3 away = bot.position().subtract(te.position());
            if (d < 6) steer(new Vec3(away.x, 0, away.z), 0.8f);
            return true;
        }
        if (me.getHealth() <= healAt() && eatCd <= 0 && d > 3.3) {
            int s = hotbarSlot(me, Material.GOLDEN_APPLE);
            if (s >= 0) {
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
        if (dig != Dig.NONE && digHide(me, d)) return;
        if (maybeHeal(me, te, d > 7 ? 99 : d)) return;
        maybeWeb(me, te, d);
        if (d < 7 && rnd.nextFloat() < 0.02f) windBoost(me);
        if (dig == Dig.NONE && disp == Disposition.PACIFIST && Settings.on("dig-down") && Settings.on("block-edit")
                && d > 4 && d < 20 && t - lastDig > 600 && bot.onGround() && rnd.nextFloat() < 0.012f) {
            dig = Dig.DOWN; holeY = bot.blockPosition().getY(); lastDig = t; nav.clear();
        }
        if (--fleeRepath <= 0) { fleeRepath = 12 + rnd.nextInt(8); pickFleePoint(te); }
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir == null) { Vec3 a = bot.position().subtract(te.position()); dir = new Vec3(a.x, 0, a.z); }
        if (dir.lengthSqr() > 1e-4) lookDir(dir);
        steer(dir, 1f); bot.setSprinting(true);
        if (nav.wantJump()) bot.setJumping(true);
        if (d < 2.8 && (nav.blocked() || nav.dir() == null) && t - lastHit > 14 && bot.hasLineOfSight(te)) {
            aim(te, false);
            if (bot.getAttackStrengthScale(0.5f) > 0.9f && rnd.nextFloat() < 0.6f) strike(me, te);
        }
    }
    /** Pacifist trick: dig a 2-deep hole, seal it over your head, wait, then dig/pillar back out. Uses real mining + place animations. */
    private boolean digHide(Player me, double d) {
        switch (dig) {
            case DOWN -> {
                if (!build.digDown()) { dig = Dig.NONE; build.stop(); return false; }
                if (bot.getY() <= holeY - 1.9 && bot.onGround()) { dig = Dig.SEAL; build.stop(); }
                return true;
            }
            case SEAL -> {
                turnTo(bot.getYRot(), -90f, 90f, 1f);
                Material m = build.pickBlock(me);
                if (m != null) build.placeMat(new BlockPos(bot.blockPosition().getX(), holeY, bot.blockPosition().getZ()), m);
                dig = Dig.WAIT; waitLeft = 100 + rnd.nextInt(140);
                return true;
            }
            case WAIT -> {
                bot.setShiftKeyDown(true);
                if (--waitLeft <= 0 || d < 3.5) dig = Dig.EXIT;
                return true;
            }
            case EXIT -> {
                if (bot.getY() >= holeY - 0.2 && bot.onGround()) { dig = Dig.NONE; build.stop(); return false; }
                if (!build.solve(new Vec3(bot.getX(), holeY + 1.0, bot.getZ()))) { dig = Dig.NONE; return false; }
                return true;
            }
            default -> { return false; }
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
        if (!Settings.on("idle-life")) { turnTo(wanderYaw, 0f, 2f); return; }
        if (--wanderLeft <= 0) pickActivity(me);
        switch (act) {
            case LOOK -> turnTo(wanderYaw, wanderPitch, 5f);
            case PAUSE -> { if (rnd.nextInt(40) == 0) wanderYaw += (rnd.nextFloat() - 0.5f) * 40f; turnTo(wanderYaw, 0f, 3f); }
            case WIGGLE -> {
                bot.setShiftKeyDown((t / 5) % 2 == 0);
                if (bot.onGround() && rnd.nextInt(25) == 0) bot.setJumping(true);
                turnTo(wanderYaw, wanderPitch, 6f);
            }
            case CHOP -> chop(me);
            case HIDE -> hide();
            default -> followActivity();
        }
    }
    private void followActivity() {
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
    /** Walk to cover, then crouch and keep an eye on whoever we are hiding from. */
    private void hide() {
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir != null) { lookDir(dir); steer(dir, 0.9f); if (nav.wantJump()) bot.setJumping(true); return; }
        bot.setShiftKeyDown(true);
        if (hideFrom != null && hideFrom.isOnline()) lookAt(((CraftEntity) hideFrom).getHandle().getEyePosition(), 0.12f);
    }
    private void chop(Player me) {
        if (chopLog == null) { wanderLeft = 0; return; }
        ServerLevel lv = bot.serverLevel();
        if (lv.getBlockState(chopLog).isAir()) {
            chopped++;
            chopLog = chopped < 12 ? nextLog(chopLog) : null;
            if (chopLog == null) {
                if (Settings.on("crafting")) Crafter.craft(bot);
                forceLoot = true; wanderLeft = 0; build.stop();
            }
            return;
        }
        double d = bot.position().distanceTo(Vec3.atCenterOf(chopLog));
        if (d > 4.2) {
            nav.tick();
            Vec3 dir = nav.dir();
            if (dir == null) { if (!nav.active() || nav.blocked()) { chopLog = null; wanderLeft = 0; } return; }
            lookDir(dir); steer(dir, 1f);
            if (nav.wantJump()) bot.setJumping(true);
        } else {
            nav.clear();
            if (!build.mineBlock(chopLog)) { chopLog = null; wanderLeft = 0; }
        }
    }
    private BlockPos nextLog(BlockPos p) {
        ServerLevel lv = bot.serverLevel();
        BlockPos[] c = {p.above(), p.north(), p.south(), p.east(), p.west(), p.above().north(), p.above().south(), p.above().east(), p.above().west()};
        for (BlockPos q : c) if (lv.getBlockState(q).is(BlockTags.LOGS)) return q;
        return null;
    }
    private BlockPos findLog() {
        ServerLevel lv = bot.serverLevel(); BlockPos c = bot.blockPosition();
        BlockPos best = null; double bd = Double.MAX_VALUE;
        for (int dx = -12; dx <= 12; dx++) for (int dz = -12; dz <= 12; dz++) for (int dy = -2; dy <= 6; dy++) {
            BlockPos p = c.offset(dx, dy, dz);
            if (!lv.getBlockState(p).is(BlockTags.LOGS)) continue;
            double dd = p.distSqr(c);
            if (dd < bd) { bd = dd; best = p; }
        }
        if (best == null) return null;
        while (lv.getBlockState(best.below()).is(BlockTags.LOGS)) best = best.below();   // start at the base of the trunk
        return best;
    }
    private void pickActivity(Player me) {
        nav.clear(); build.stop();
        wanderLeft = 40 + rnd.nextInt(100);
        wanderYaw = bot.getYRot() + (rnd.nextFloat() - 0.5f) * 160f;
        wanderPitch = (rnd.nextFloat() - 0.5f) * 30f;
        if (bot.isInWater()) {
            BlockPos shore = findShore();
            if (shore != null && nav.goToPos(shore)) { act = Activity.RUN; return; }
        }
        if (forceLoot) { forceLoot = false; if (startLoot(me)) return; }
        // weak bots hide from players that they can see
        if (Settings.on("hide") && (disp == Disposition.PACIFIST || (disp == Disposition.NEUTRAL && power(me) < 0.45))) {
            Player s = nearestScary(me, 30);
            if (s != null && bot.hasLineOfSight(((CraftEntity) s).getHandle()) && rnd.nextFloat() < 0.7f) {
                BlockPos cover = findCover(s);
                if (cover != null && nav.goToPos(cover)) { act = Activity.HIDE; hideFrom = s; wanderLeft = 120 + rnd.nextInt(120); return; }
            }
        }
        // low on wood: go chop a tree
        if (Settings.on("chop-trees") && Settings.on("block-edit") && Crafter.wood(me) < 16 && rnd.nextFloat() < 0.12f) {
            BlockPos log = findLog();
            if (log != null) {
                BlockPos stand = standNear(log);
                if (nav.goToPos(stand)) { chopLog = log; chopped = 0; act = Activity.CHOP; wanderLeft = 600; return; }
            }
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
            case LOOT -> { if (!startLoot(me)) act = Activity.LOOK; }
            default -> {}
        }
    }
    private boolean startLoot(Player me) {
        Item best = null; double bd = 14 * 14;
        for (var e : me.getNearbyEntities(14, 5, 14))
            if (e instanceof Item it) { double dd = it.getLocation().distanceSquared(me.getLocation()); if (dd < bd) { bd = dd; best = it; } }
        if (best == null || !nav.goToPos(BlockPos.containing(best.getX(), best.getY(), best.getZ()))) return false;
        act = Activity.LOOT; wanderLeft = 200;
        return true;
    }
    private BlockPos standNear(BlockPos log) {
        ServerLevel lv = bot.serverLevel();
        BlockPos[] s = {log.north(), log.south(), log.east(), log.west()};
        for (BlockPos q : s) if (lv.getBlockState(q).isAir() && lv.getBlockState(q.above()).isAir()) return q;
        return log;
    }
    /** Looks for a spot nearby that the given player cannot see (behind a hill, wall, tree...). */
    private BlockPos findCover(Player threat) {
        World w = threat.getWorld(); Location from = threat.getEyeLocation();
        ServerLevel lv = bot.serverLevel(); BlockPos c = bot.blockPosition();
        for (int i = 0; i < 30; i++) {
            double ang = rnd.nextDouble() * Math.PI * 2, r = 4 + rnd.nextDouble() * 9;
            BlockPos p = c.offset((int) (Math.cos(ang) * r), 0, (int) (Math.sin(ang) * r));
            BlockPos stand = null;
            for (int dy = 3; dy >= -3; dy--) {
                BlockPos q = p.offset(0, dy, 0), below = q.below();
                if (lv.getBlockState(q).isAir() && lv.getBlockState(q.above()).isAir() && !lv.getBlockState(below).getCollisionShape(lv, below).isEmpty()) { stand = q; break; }
            }
            if (stand == null) continue;
            Vector dir = new Vector(stand.getX() + 0.5 - from.getX(), stand.getY() + 1.2 - from.getY(), stand.getZ() + 0.5 - from.getZ());
            double len = dir.length();
            if (len < 3) continue;
            RayTraceResult res = w.rayTraceBlocks(from, dir.normalize(), len, FluidCollisionMode.NEVER, true);
            if (res != null) return stand;      // something solid is between the player and that spot
        }
        return null;
    }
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
            if (Math.abs(bot.zza) + Math.abs(bot.xxa) > 0.1f) bot.setSprinting(true);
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
