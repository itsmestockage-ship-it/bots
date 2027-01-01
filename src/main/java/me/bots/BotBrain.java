package me.bots;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Item;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Decision making. Combat is modelled on how real players fight: sprint into the first hit, hold W through the
 * exchange, strafe while sprinting, jump-crit when the cooldown is nearly back, keep hitting through knockback,
 * and swap between sword / axe / mace / bow depending on the situation. Bots track you by sight and sound and can
 * lose you. Everything that uses an item uses the real vanilla item-use path so the animations match a player's.
 */
public final class BotBrain {
    private enum Mode { IDLE, COMBAT, FLEE }
    private enum Activity { LOOK, STROLL, RUN, PAUSE, WIGGLE, CURIOUS, LOOT, CHOP, HIDE }
    private enum Hit { SPRINT, CRIT }
    private enum Dig { NONE, DOWN, SEAL, WAIT, EXIT, TUNNEL, TUNNEL_OUT }
    private enum W { SWORD, AXE, MACE, BOW }

    private final BotPlayer bot;
    private final Random rnd = new Random();
    public Skill skill; public Gear gear; public Kind kind; public Disposition disp;
    public CombatStyle combatStyle = CombatStyle.CLASSIC;
    public boolean bandit, roaming;
    public Bandits.Camp camp;
    public final Personality pers;
    public Style style; public boolean walk;
    final Navigator nav; final Builder build;

    private LivingEntity target; private Player curious;
    private UUID provoker, fearOf, ignoredId, lastTargetId;
    private int provokedAt = -9999, fearUntil, ignoreUntil;
    private Mode lastMode = Mode.IDLE; private Activity act = Activity.PAUSE; private Hit hit = Hit.SPRINT; private Dig dig = Dig.NONE;
    private W plan; private int planUntil;
    private int t, engage, guardLeft, guardCd, wtap, hurtAt = -99, lastHit = -99, critSince, strafeLeft, wanderLeft, blunderLeft,
            eatCd, pearlCd = 80, bowCd, draw, lastLaunch = -200, clipIdx, clipLeft, wobbleLeft, fleeRepath,
            exStart, lastContact = -99, baitLeft, blockSeen, swapCd, stapLeft, comboHits, restoreAt, webCd, lastDig = -9999,
            holeY, waitLeft, chopped, retreatLeft, lastSensed, searchRepath;
    private float strafeDir = 1f, wobY, wobP, wanderYaw, wanderPitch;
    private double exRoll = 0.5, recentDamage, lastHp = -1;
    private boolean eating, inExchange, styleSwing, forceLoot, diveWanted;
    private BlockPos chopLog;
    private Vec3 lastKnown, prevTargetPos, targetVel = Vec3.ZERO;
    private static final int UTIL = 7;                 // hotbar slot that potions get swapped into
    private int holeDepth = 2, potCd, potWait, webTrapCd, syncAt, maceGuardUntil, moleLen, moleTarget, unseenTicks, moleDx, moleDz;
    private boolean willPot, potted, fleePotsDone;
    private Material syncedHeld, minedMat;
    private BlockPos moleEntrance, lastCell, curMinePos;
    private final Set<PotionType> noPot = new HashSet<>();
    private final List<PotionType> fleeQ = new ArrayList<>();
    private final Set<BlockPos> dug = new HashSet<>();
    private int fleeRepickAt, forceFightUntil, potHealCd, webWaterCd, scoopAt, scoopSlot;
    private Vec3 fleeDir;
    private BlockPos scoopPos;

    // modern styles: carts, crossbows, elytra flights and ground traps
    private int cartCd, cartUntil = -999, xbowCd, xbowCharge, elytraCd = 200, elytraTime, lastAlert = -999;
    private boolean trapBaiting, trapChasing;
    private Traps.Trap trapGoal;
    private Vec3 roamGoal;

    // player-issued orders (via /bot command or the per-bot control menu)
    public enum Order { NONE, GUARD, ROAM_AREA, HUNT, FOLLOW, DIG_FOR }
    public Order order = Order.NONE;
    public Vec3 orderPos;
    public UUID orderTargetId;
    public String orderTargetName;
    public Player orderPlayer;
    public int orderRadius = 12;
    private Vec3 orderRoamPoint;
    private int orderRepickAt;
    // bandit encounter: stare -> surround -> jump
    private int banditSeenSince = -9999, banditJumpAt = -9999;
    private UUID banditFocus;
    // elytra-mace chain
    private ItemStack savedChest;
    private int elytraMaceCd;

    public BotBrain(BotPlayer bot, Skill s, Gear g, Kind k, Disposition d, Personality p) {
        this.bot = bot; this.skill = s; this.gear = g; this.kind = k; this.disp = d; this.pers = p;
        this.nav = new Navigator(bot);
        this.build = new Builder(bot, this);
    }

    /** Called when something damages this bot (a player OR a mob). */
    public void provoke(LivingEntity attacker) { provoker = attacker.getUniqueId(); provokedAt = t; hurtAt = t; }
    /** Called when this bot sees someone attack another (non-hostile) bot. */
    public void witness(LivingEntity aggressor) {
        if (disp == Disposition.HOSTILE || disp == Disposition.DUMMY) return;
        if (disp == Disposition.NEUTRAL && power(me()) >= 0.45) return;
        fearOf = aggressor.getUniqueId(); fearUntil = t + 2400;
    }
    public boolean inCombat() { return lastMode == Mode.COMBAT; }

    /** A trap belonging to this bot was pulled: stop baiting and rush the victim. */
    public void trapDone() { trapGoal = null; trapBaiting = false; trapChasing = false; }
    public void trapPulled(Player victim, Traps.Trap trap) {
        provoker = victim.getUniqueId(); provokedAt = t; hurtAt = t;
        target = victim;
        trapGoal = trap; trapBaiting = false; trapChasing = true;
        engage = 0; baitLeft = 0; hit = Hit.SPRINT;
        nav.clear(); build.stop();
    }

    /** Issues an order to this bot. pos = guard/roam/dig anchor, target = hunt UUID, follower = follow/dig-for player. */
    public void setOrder(Order o, Location pos, UUID target, String targetName, Player follower, int radius) {
        order = o == null ? Order.NONE : o;
        orderPos = pos == null ? null : new Vec3(pos.getX(), pos.getY(), pos.getZ());
        orderTargetId = target; orderTargetName = targetName; orderPlayer = follower;
        orderRadius = Math.max(3, radius);
        orderRoamPoint = null; orderRepickAt = 0;
        nav.clear(); build.stop(); wanderLeft = 0; dig = Dig.NONE;
        if (order == Order.HUNT && target != null) {
            org.bukkit.entity.Entity e = Bukkit.getEntity(target);
            if (e instanceof LivingEntity le && valid(me(), le)) {
                this.target = le; provoker = e.getUniqueId(); provokedAt = t; engage = 0; lastMode = null;
            }
        }
        if (order != Order.NONE) walk = false;
    }
    public void clearOrder() { setOrder(Order.NONE, null, null, null, null, 12); }
    public String orderLabel() {
        if (order == Order.NONE) return "none";
        String extra = orderTargetName != null ? " " + orderTargetName
                : orderPlayer != null ? " " + orderPlayer.getName()
                : orderPos != null ? String.format(" (%.0f, %.0f, %.0f)", orderPos.x, orderPos.y, orderPos.z) : "";
        return order.name().toLowerCase().replace('_', ' ') + extra;
    }
    /** A bandit spotted an intruder: camp mates become aware (they may still stare/close in before jumping). */
    public void spotBanditTarget(Player p) {
        if (p == null || !p.isValid() || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) return;
        if (banditFocus == null || !banditFocus.equals(p.getUniqueId())) {
            banditFocus = p.getUniqueId();
            banditSeenSince = t;
            banditJumpAt = t + 40 + rnd.nextInt(50);
        }
        target = p;
        lastKnown = handle(p).position(); lastSensed = t;
    }

    // ===================================================================== main tick
    public void tick() {
        t++;
        Player me = bot.getBukkitEntity();
        bot.zza = 0; bot.xxa = 0; bot.setJumping(false);
        bot.setShiftKeyDown(false);
        diveWanted = false;
        if (Settings.on("paused")) { bot.setSprinting(false); return; }
        if (eatCd > 0) eatCd--;
        if (pearlCd > 0) pearlCd--;
        if (guardCd > 0) guardCd--;
        if (swapCd > 0) swapCd--;
        if (webCd > 0) webCd--;
        if (potCd > 0) potCd--;
        if (potHealCd > 0) potHealCd--;
        if (webTrapCd > 0) webTrapCd--;
        double hp = me.getHealth();
        if (lastHp > 0 && hp < lastHp) recentDamage += lastHp - hp;
        recentDamage *= 0.985; lastHp = hp;
        if (t % 100 == 0 && me.getFoodLevel() < 14) me.setFoodLevel(18);
        if (restoreAt > 0 && t >= restoreAt && !eating) { me.getInventory().setHeldItemSlot(restoreSlot(me)); restoreAt = 0; }
        if (eating && !bot.isUsingItem()) { eating = false; me.getInventory().setHeldItemSlot(restoreSlot(me)); }
        if (guardLeft > 0 && --guardLeft == 0 && !eating) bot.stopUsingItem();
        if (bot.isUsingItem() && guardLeft > 0 && shieldOnCooldown(me)) { bot.stopUsingItem(); guardLeft = 0; }
        syncWeaponStats(me);
        if (webWaterCd > 0) webWaterCd--;
        if (cartCd > 0) cartCd--;
        if (xbowCd > 0) xbowCd--;
        if (elytraCd > 0) elytraCd--;
        if (disp == Disposition.DUMMY) { dummyTick(me); finish(); return; }
        if (webEscape(me)) { survival(); finish(); return; }

        // hiding in a hole is its own routine: it keeps running until the danger is gone
        if (dig != Dig.NONE && digHide(me)) { survival(); finish(); return; }

        LivingEntity tgt = chooseTarget(me);
        double dist = tgt == null ? 99 : bot.distanceTo(handle(tgt));
        Mode mode = walk || tgt == null ? Mode.IDLE : shouldFlee(me, dist) ? Mode.FLEE : Mode.COMBAT;
        if (mode != lastMode) {
            nav.clear(); build.stop(); wanderLeft = 0; lastMode = mode;
            if (mode != Mode.COMBAT) inExchange = false;
            if (mode == Mode.COMBAT) { potted = false; potCd = 0; potWait = 0; willPot = skill.ordinal() >= 2 || rnd.nextDouble() < 0.25; noPot.clear(); }
            if (mode == Mode.FLEE) { fleePotsDone = false; fleeQ.clear(); unseenTicks = 0; fleeDir = null; fleeRepickAt = 0; }
        }
        switch (mode) {
            case COMBAT -> combat(me, tgt);
            case FLEE -> flee(me, tgt);
            default -> idle(me);
        }
        survival();
        vehicleTick(me, mode == Mode.COMBAT);
        elytraTick(me, mode == Mode.COMBAT);
        finish();
    }
    private void finish() {
        // using an item (shield, eating, bow) slows you to 20%; sneaking to 30%. The server doesn't do that for us.
        if (bot.isUsingItem()) { bot.zza *= 0.2f; bot.xxa *= 0.2f; bot.setSprinting(false); }
        if (bot.isShiftKeyDown() && !bot.isInWater()) { bot.zza *= 0.3f; bot.xxa *= 0.3f; bot.setSprinting(false); }
        bot.zza = Mth.clamp(bot.zza, -1f, 1f);
        bot.xxa = Mth.clamp(bot.xxa, -1f, 1f);
    }

    void restoreHeldLater(int ticks) { restoreAt = t + ticks; }

    /**
     * Makes sure the weapon in hand really counts: its damage AND its own attack speed (so its own cooldown).
     * Vanilla does this itself, but a client-less player can miss it; this is a harmless no-op when it is already right.
     */
    private void syncWeaponStats(Player me) {
        Material held = me.getInventory().getItemInMainHand().getType();
        if (held == syncedHeld && t < syncAt) return;
        syncedHeld = held; syncAt = t + 40;
        final int[] fixed = {0};
        final Set<ResourceLocation> seen = new HashSet<>();
        bot.getMainHandItem().forEachModifier(EquipmentSlot.MAINHAND, (attr, mod) -> {
            if (!attr.equals(Attributes.ATTACK_DAMAGE) && !attr.equals(Attributes.ATTACK_SPEED)) return;
            AttributeInstance inst = bot.getAttribute(attr);
            if (inst == null) return;
            seen.add(mod.id());
            AttributeModifier cur = inst.getModifier(mod.id());
            if (cur == null) { inst.addTransientModifier(mod); fixed[0]++; }
            else if (cur.amount() != mod.amount()) { inst.removeModifier(mod.id()); inst.addTransientModifier(mod); fixed[0]++; }
        });
        for (var attr : List.of(Attributes.ATTACK_DAMAGE, Attributes.ATTACK_SPEED)) {      // an old weapon's numbers must not linger
            AttributeInstance inst = bot.getAttribute(attr);
            if (inst == null) continue;
            for (AttributeModifier m : new ArrayList<>(inst.getModifiers())) {
                String path = m.id().getPath();
                if ((path.equals("base_attack_damage") || path.equals("base_attack_speed")) && !seen.contains(m.id())) { inst.removeModifier(m.id()); fixed[0]++; }
            }
        }
        if (fixed[0] > 0 && Settings.on("debug")) Bots.debug(bot.botName + ": re-synced weapon stats (" + fixed[0] + " fixes) for " + held);
    }
    /** How charged the attack must be before a crit-jump: slow weapons (axe, mace) have to jump later than a sword. */
    private float jumpAt() {
        double speed = Math.max(0.1, bot.getAttributeValue(Attributes.ATTACK_SPEED));
        float delay = (float) (20.0 / speed);
        return Mth.clamp(1f - 8f / delay, 0.3f, 0.9f);
    }

    private boolean shieldOnCooldown(Player me) { return me.hasCooldown(Material.SHIELD); }
    private boolean hasShield(Player me) { return me.getInventory().getItemInOffHand().getType() == Material.SHIELD; }
    private Player me() { return bot.getBukkitEntity(); }
    private Entity handle(LivingEntity e) { return ((CraftEntity) e).getHandle(); }

    // ===================================================================== inventory / weapons
    private int hotbarSlot(Player me, Material m) {
        for (int i = 0; i < 9; i++) { ItemStack s = me.getInventory().getItem(i); if (s != null && s.getType() == m) return i; }
        return -1;
    }
    private int findInInventory(Player me, Material m) {
        for (int i = 0; i < 36; i++) { ItemStack s = me.getInventory().getItem(i); if (s != null && s.getType() == m) return i; }
        return -1;
    }
    private void consume(Player me, Material m) { me.getInventory().removeItem(new ItemStack(m, 1)); }
    private int slotFor(Player me, W w) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = me.getInventory().getItem(i); if (s == null) continue;
            String n = s.getType().name();
            boolean ok = switch (w) { case SWORD -> n.endsWith("_SWORD"); case AXE -> n.endsWith("_AXE"); case MACE -> n.equals("MACE"); case BOW -> n.equals("BOW"); };
            if (ok) return i;
        }
        return -1;
    }
    private boolean has(Player me, W w) { return slotFor(me, w) >= 0; }
    private int mainSlot(Player me) {
        W base = switch (kind) { case SWORD -> W.SWORD; case AXE -> W.AXE; case MACE -> W.MACE; case ARCHER -> W.BOW; };
        int s = slotFor(me, base);
        if (s >= 0) return s;
        for (W w : W.values()) { s = slotFor(me, w); if (s >= 0) return s; }
        return 0;
    }
    private int restoreSlot(Player me) {
        if (plan != null) { int s = slotFor(me, plan); if (s >= 0) return s; }
        return mainSlot(me);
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

    /** Which weapon fits this moment? Every role mostly uses its own weapon but also the others. */
    private W pickWeapon(Player me, LivingEntity tgt, double d) {
        boolean sword = has(me, W.SWORD), axe = has(me, W.AXE);
        boolean mace = has(me, W.MACE) && (combatStyle.isMace() || (Settings.on("wind-charges") && hotbarSlot(me, Material.WIND_CHARGE) >= 0));
        boolean bow = has(me, W.BOW) && me.getInventory().contains(Material.ARROW);
        boolean blocking = tgt instanceof Player tp && tp.isBlocking();
        boolean shieldDown = tgt instanceof Player tp2 && tp2.hasCooldown(Material.SHIELD);
        if (blocking) blockSeen++; else blockSeen = Math.max(0, blockSeen - 2);

        if (combatStyle.isMace() && mace && (d < 14 || !bot.onGround())) return W.MACE;                   // dedicated mace fighters
        if (kind == Kind.ARCHER && bow && (d > 5.5 || (tgt.getHealth() <= 5 && d > 1.5))) return W.BOW;   // shoot from range, or finish you off
        if (bot.isUsingItem() || eating) return plan != null ? plan : W.SWORD;
        if (shieldDown && mace) return W.MACE;                      // stun slam: shield is disabled, now smash
        if (blockSeen > 3 && axe) return W.AXE;                      // break the shield first
        if (plan != null && t < planUntil && has(me, plan) && plan != W.BOW) return plan;

        W w = switch (kind) {
            case SWORD -> (mace && exRoll < 0.18 && d < 9) ? W.MACE : W.SWORD;
            case AXE -> (sword && exRoll < 0.35) ? W.SWORD : W.AXE;
            case MACE -> (mace && exRoll < 0.28) ? W.MACE : sword ? W.SWORD : axe ? W.AXE : W.MACE;
            case ARCHER -> sword ? W.SWORD : W.BOW;
        };
        if (!has(me, w)) { w = null; for (W o : W.values()) if (o != W.BOW && has(me, o)) { w = o; break; } if (w == null) w = W.SWORD; }
        if (w != plan) swapCd = Math.max(swapCd, 0);
        plan = w; planUntil = t + 40;
        return w;
    }
    private void applyWeapon(Player me, W w) {
        if (eating || bot.isUsingItem() || swapCd > 0 || restoreAt > 0) return;
        int s = slotFor(me, w);
        if (s >= 0 && me.getInventory().getHeldItemSlot() != s) { me.getInventory().setHeldItemSlot(s); swapCd = 12; }
    }

    // ===================================================================== targeting / mood
    private boolean ignored(LivingEntity e) { return ignoredId != null && t < ignoreUntil && ignoredId.equals(e.getUniqueId()); }

    private LivingEntity chooseTarget(Player me) {
        if (walk || disp == Disposition.DUMMY) return null;
        if (order == Order.HUNT && orderTargetId != null) {
            org.bukkit.entity.Entity oe = Bukkit.getEntity(orderTargetId);
            if (oe instanceof LivingEntity le && valid(me, le) && !ignored(le)) return le;
            order = Order.NONE; orderTargetId = null; orderTargetName = null;
        }
        LivingEntity prov = null;
        if (provoker != null && Bukkit.getEntity(provoker) instanceof LivingEntity le) prov = le;
        boolean provoked = prov != null && prov != me && valid(me, prov) && t - provokedAt < 400 && !ignored(prov);
        LivingEntity mob = threatMob(me);

        LivingEntity playerTarget = null;
        if (provoked) playerTarget = prov;
        else if (disp == Disposition.HOSTILE) {
            if (target instanceof Player && valid(me, target) && !ignored(target)
                    && !(bandit && target.hasPotionEffect(PotionEffectType.INVISIBILITY))) playerTarget = target;
            else {
                double range = order == Order.GUARD ? 18 : bandit || roaming ? Math.max(Bots.aggro, Bandits.aggroRange()) : Bots.aggro;
                double bd = Double.MAX_VALUE;
                for (Player p : me.getWorld().getPlayers()) {
                    if (p == me || !valid(me, p) || ignored(p)) continue;
                    if (Bots.isBot(p) && !Settings.on("fight-bots")) continue;
                    Entity pe = handle(p);
                    double dd = bot.distanceToSqr(pe);
                    boolean invisible = p.hasPotionEffect(PotionEffectType.INVISIBILITY);
                    boolean seen = dd < range * range && bot.hasLineOfSight(pe) && (!invisible || dd < 9);
                    // bandits don't aggro on sight/noise alone: they notice, stare, then close in (unless provoked)
                    boolean heard = !bandit && !invisible && (dd < 100 || (dd < 400 && Bots.noisy(p, 40)));
                    if ((seen || heard) && dd < bd) { bd = dd; playerTarget = p; }
                }
            }
        } else {
            LivingEntity fear = fearEntity(me);                          // only fear someone who was seen attacking a bot
            if (fear != null && bot.distanceTo(handle(fear)) < 20) playerTarget = fear;
        }
        if (bandit && camp != null && playerTarget instanceof Player tp && !Bots.isBot(tp)
                && !tp.hasPotionEffect(PotionEffectType.INVISIBILITY) && t - lastAlert > 40) {
            // alert mates to be aware/stare; actual aggression is gated below
            if (banditFocus == null || !banditFocus.equals(tp.getUniqueId())) {
                banditFocus = tp.getUniqueId(); banditSeenSince = t; banditJumpAt = t + 50 + rnd.nextInt(60);
            }
            lastAlert = t; Bandits.alert(camp, tp);
        }
        // Bandits: stare if player lingers, surround, then jump. Provoked bandits fight back immediately.
        if (bandit && !provoked && playerTarget instanceof Player tp) {
            if (banditFocus == null || !banditFocus.equals(tp.getUniqueId())) {
                banditFocus = tp.getUniqueId(); banditSeenSince = t; banditJumpAt = t + 50 + rnd.nextInt(60);
            }
            double dd = bot.distanceToSqr(handle(tp));
            boolean linger = dd < 14 * 14 && bot.hasLineOfSight(handle(tp));
            boolean close = dd < 5.5 * 5.5;
            boolean timeUp = t >= banditJumpAt && t - banditSeenSince > 45;
            if (!(close || timeUp)) {
                // stare / surround (no attack yet)
                LivingEntity pickMob = mob;
                if (pickMob != null && mob.getLocation().distanceSquared(me.getLocation()) < 64) return target = pickMob;
                target = null;
                banditStare(me, tp, dd);
                return null;
            }
        } else {
            if (banditFocus != null && (playerTarget == null || !(playerTarget instanceof Player) || !banditFocus.equals(playerTarget.getUniqueId()))) {
                if (playerTarget == null) { banditFocus = null; banditSeenSince = -9999; banditJumpAt = -9999; }
            }
        }
        LivingEntity pick = playerTarget;
        if (mob != null && (playerTarget == null || mob.getLocation().distanceSquared(me.getLocation()) < playerTarget.getLocation().distanceSquared(me.getLocation())))
            pick = mob;
        return target = pick;
    }
    private LivingEntity fearEntity(Player me) {
        if (fearOf == null || t >= fearUntil) return null;
        if (Bukkit.getEntity(fearOf) instanceof LivingEntity le && le != me && le.isValid() && !le.isDead()
                && le.getWorld().equals(me.getWorld()) && le.getLocation().distanceSquared(me.getLocation()) < 45 * 45) return le;
        return null;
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
    private boolean desperate() { return Settings.on("desperate-pacifists") && (recentDamage > 7 || me().getHealth() <= 6); }
    private boolean shouldFlee(Player me, double dist) {
        if (order == Order.HUNT) return false;                                              // explicit hunt order overrides pacifist caution
        // Found while hiding: break out (handled by digHide) and keep running, don't turn into a fighter.
        return switch (disp) {
            case DUMMY -> false;
            case PACIFIST -> !(desperate() && t - hurtAt < 160 && dist < 4.5);              // a cornered, hurt pacifist fights back
            case NEUTRAL -> (power(me) < 0.45 || me.getHealth() <= 5) && !(desperate() && t - hurtAt < 160 && dist < 4.5);
            case HOSTILE -> me.getHealth() <= 4 && pers.caution > 0.6f && !me.getInventory().contains(Material.GOLDEN_APPLE);
        };
    }

    // ===================================================================== awareness (sight, sound, losing track)
    private boolean sense(LivingEntity tgt, Entity te, boolean los) {
        double d = bot.distanceTo(te);
        if (tgt.hasPotionEffect(PotionEffectType.INVISIBILITY)) {            // invisible: only spotted up close (armor gives you away a bit)
            boolean armored = tgt.getEquipment() != null && tgt.getEquipment().getChestplate() != null;
            if (d > (armored ? 14 : 6)) los = false;
        }
        if (los && d < 70) return true;
        if (d < 5) return true;
        boolean sneaking = tgt instanceof Player p && p.isSneaking();
        double hear = 10 + skill.ordinal() * 4 + (Bots.noisy(tgt, 40) ? 10 : 0) - (sneaking ? 6 : 0);
        return d < hear;
    }
    /** The target is out of sight and out of earshot: go to the last place we knew, tunnel if needed, and eventually give up. */
    private void search(Player me, LivingEntity tgt) {
        int since = t - lastSensed;
        boolean sneaking = tgt instanceof Player p && p.isSneaking();
        int[] memory = {60, 140, 300, 600};
        if (since > memory[skill.ordinal()] / (sneaking ? 2 : 1) || lastKnown == null) { lose(tgt); return; }
        if (since > 30 && t % 20 == 0) {
            double[] chance = {0.25, 0.15, 0.07, 0.03};
            if (rnd.nextDouble() < chance[skill.ordinal()] * (sneaking ? 2 : 1)) { lose(tgt); return; }
        }
        double dl = bot.position().distanceTo(lastKnown);
        diveWanted = bot.isInWater() && lastKnown.y + 0.5 < bot.getY();
        if (dl > 2.5) {
            if (--searchRepath <= 0) { searchRepath = 15; nav.goToPos(BlockPos.containing(lastKnown)); }
            nav.tick();
            Vec3 dir = nav.dir();
            if (dir != null) { lookDir(dir); steer(dir, 1f); bot.setSprinting(true); if (nav.wantJump() || bot.isInWater()) bot.setJumping(true); }
            if (nav.blocked() || (bot.isInWater() && Math.abs(lastKnown.y - bot.getY()) > 0.7)) { if (build.solve(lastKnown)) bot.zza *= 0.5f; } else build.stop();
        } else {
            nav.clear();
            turnTo(bot.getYRot() + (float) Math.sin(t / 6.0) * 40f, 0f, 12f);      // look around where we last saw them
        }
    }
    private void banditStare(Player me, Player tp, double distSq) {
        Entity te = handle(tp);
        lookAt(te.getEyePosition(), 0.35f);
        nav.clear(); build.stop();
        bot.setSprinting(false);
        // surround: hold a loose ring around the player, don't rush in yet
        double d = Math.sqrt(Math.max(0, distSq));
        Vec3 to = te.position().subtract(bot.position());
        Vec3 n = new Vec3(to.x, 0, to.z);
        if (n.lengthSqr() > 1e-6) n = n.normalize();
        Vec3 tan = new Vec3(-n.z, 0, n.x);
        double want = 5.5 + (Math.abs((bot.getId() % 5)) * 0.4);
        double radial = d < want - 0.8 ? -0.35 : d > want + 1.5 ? 0.35 : 0.0;
        double side = ((bot.getId() % 2) == 0 ? 1.0 : -1.0) * 0.55;
        if (d > 2.5) steer(n.scale(radial).add(tan.scale(side)), 0.7f);
        // small "jump" / agitation hops occasionally when close-ish
        if (bot.onGround() && d < 7.0 && rnd.nextFloat() < 0.02f) bot.setJumping(true);
        // if player leaves, cool down
        if (d > 22) { banditFocus = null; banditSeenSince = -9999; banditJumpAt = -9999; }
    }

    private void lose(LivingEntity tgt) {
        ignoredId = tgt.getUniqueId(); ignoreUntil = t + 300;
        target = null; provoker = null; lastKnown = null; lastTargetId = null;
        trapDone();
        nav.clear(); build.stop();
    }

    // ===================================================================== combat
    private void combat(Player me, LivingEntity tgt) {
        Entity te = handle(tgt);
        double d = reach(te);
        boolean los = bot.hasLineOfSight(te);
        if (lastTargetId == null || !lastTargetId.equals(tgt.getUniqueId())) { lastTargetId = tgt.getUniqueId(); lastKnown = te.position(); lastSensed = t; prevTargetPos = null; }
        boolean sensed = !Settings.on("lose-track") || sense(tgt, te, los);
        if (sensed) { lastKnown = te.position(); lastSensed = t; }
        Vec3 pos = te.position();
        targetVel = prevTargetPos == null ? Vec3.ZERO : pos.subtract(prevTargetPos);
        prevTargetPos = pos;
        if (!sensed) { search(me, tgt); return; }
        if (trapCombat(me, tgt, d)) return;

        // A sprung flat-ground trap: rush the victim in the pit and finish them instead of backing off.
        if (trapChasing && trapGoal != null && tgt instanceof Player p && p.getUniqueId().equals(trapGoal.victim)) {
            aim(te, false);
            if (d > 4.6) {
                nav.clear(); build.stop();
                Vec3 to = te.position().subtract(bot.position());
                Vec3 flat = new Vec3(to.x, 0, to.z);
                if (flat.lengthSqr() > 1e-4) steer(flat.normalize(), 1f);
                bot.setSprinting(true);
                if (bot.onGround() && Math.abs(te.getY() - bot.getY()) > 0.6) bot.setJumping(true);
                if (d > 14 || t - hurtAt > 220) trapDone();
            } else bot.setSprinting(false);
        }

        diveWanted = bot.isInWater() && te.getY() + 0.5 < bot.getY();
        if (blunderLeft > 0) blunderLeft--; else if (rnd.nextFloat() < skill.blunder / 20f) blunderLeft = 3 + rnd.nextInt(8);
        updateStrafe();

        // ---- a diving mace is coming: raise the shield BEFORE it lands (a shield needs ~5 ticks to come up)
        boolean enemyMace = tgt instanceof Player tpm && tpm.getInventory().getItemInMainHand().getType() == Material.MACE;
        boolean enemyDiving = enemyMace && te.getY() - bot.getY() > 1.5 && d < 12 && (targetVel.y < -0.05 || !tgt.isOnGround());
        double[] maceGuard = {0.0, 0.25, 0.85, 0.97};
        if (enemyDiving && t >= maceGuardUntil && hasShield(me) && !shieldOnCooldown(me) && !bot.isUsingItem() && rnd.nextDouble() < maceGuard[skill.ordinal()]) {
            bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 26; maceGuardUntil = t + 30;
        }

        // X-bow cart: load and fire a crossbow while rolling (or from range)
        if (combatStyle == CombatStyle.XBOW_CART && Settings.on("combat-styles") && d > 3.5 && d < 26 && los
                && hotbarSlot(me, Material.CROSSBOW) >= 0 && me.getInventory().contains(Material.ARROW)) {
            shootXbow(me, tgt, te, d, los);
            return;
        }
        W w = pickWeapon(me, tgt, d);
        if (w != W.BOW && draw > 0 && bot.isUsingItem() && me.getInventory().getItemInMainHand().getType() == Material.BOW) {   // never keep a bow drawn once we switched to melee
            bot.stopUsingItem(); draw = 0; bowCd = 10;
        }
        if (w == W.BOW) { shoot(me, tgt, te, d, los); return; }
        applyWeapon(me, w);
        boolean contact = d < 4.2 && los;
        if (potUpTick(me, d)) return;                     // pot up & repot (fire resistance, speed, strength)

        if (contact) {
            if (!inExchange) {
                inExchange = true; exStart = t; comboHits = 0; exRoll = rnd.nextDouble();
                hit = rnd.nextDouble() < skill.crit * 0.4 ? Hit.CRIT : Hit.SPRINT;
                engage = skill.reaction + rnd.nextInt(3);
                baitLeft = rnd.nextDouble() < skill.ordinal() * 0.11 ? 3 + rnd.nextInt(4) : 0;
            }
            lastContact = t;
            if (engage > 0) engage--;
        } else if (inExchange && t - lastContact > 30) inExchange = false;

        if (maybeHeal(me, tgt, te, d)) return;
        maybeWeb(me, te, d);
        maybeWebTrap(me, te, d);

        if (!contact) {
            approach(me, te, d);
            if (!los && nav.dir() != null) lookDir(nav.dir()); else aim(te, false);
            if (d > 6 && bot.onGround() && rnd.nextFloat() < 0.05f * pers.jumpiness) bot.setJumping(true);
        } else {
            nav.clear(); build.stop();
            fightMove(te, d);
            aim(te, false);
        }

        if (combatStyle.isMace() && Settings.on("combat-styles")) maceDive(me, te, d);
        if (plan == W.MACE && d < 8 && bot.onGround() && swapCd == 0) windBoost(me);
        if (skill.pearls && Settings.on("pearls") && d > 14 && pearlCd <= 0) throwPearl(me, te, d);

        if (!contact) return;

        // ---- shield: blocks while the swing recharges and flinch-blocks after taking a hit (unpredictable, but common)
        float scale = bot.getAttackStrengthScale(0.5f);
        if (hasShield(me) && !shieldOnCooldown(me) && !bot.isUsingItem() && guardLeft == 0 && guardCd == 0 && d < 4.0 && !eating) {
            boolean enemyAxe = tgt instanceof Player tp && tp.getInventory().getItemInMainHand().getType().name().endsWith("_AXE");
            double chance = 0;
            if (scale < 0.8f && d < 3.6) chance = skill.block * 0.10;
            if (t - hurtAt < 6) chance = Math.max(chance, skill.block * 0.25);
            if (enemyAxe) chance *= 0.4;
            if (rnd.nextDouble() < chance) { bot.startUsingItem(InteractionHand.OFF_HAND); guardLeft = 10 + rnd.nextInt(12); guardCd = 14 + rnd.nextInt(24); }
        }
        if (guardLeft > 0 && t >= maceGuardUntil && scale >= 0.93f && d <= 3.1) { bot.stopUsingItem(); guardLeft = 0; }   // drop it to swing

        // ---- attack
        boolean inCombo = comboHits >= 1 && t - lastHit < 30 && skill.ordinal() >= 2;     // good players keep the pressure on during a combo
        // Real players swing from ~2.4-3.0 blocks: weaker bots misjudge reach, good ones hit at the edge.
        double maxReach = 2.4 + skill.ordinal() * 0.2 + (inCombo ? 0.1 : 0);
        boolean inReach = d <= maxReach && los;
        boolean aimOk = angleTo(te) < 8 + skill.aimErr;
        boolean falling = !bot.onGround() && bot.fallDistance > 0f && bot.getDeltaMovement().y < 0;
        // A mace still swings normally on the ground; the smash bonus needs the fall, but bots must not stand there unable to hit.
        boolean modeOk = bot.isInWater() || (plan == W.MACE
                ? (bot.fallDistance > 1.5f || (bot.onGround() && d < 2.8f))
                : (hit == Hit.SPRINT || falling || t - critSince > 26));
        boolean styled = style != null && !style.samples.isEmpty();
        if (inReach && engage <= 0 && scale >= (inCombo ? 0.9f : 0.95f) && aimOk && modeOk && !bot.isUsingItem() && blunderLeft == 0 && t >= maceGuardUntil && (!styled || styleSwing)) {
            if (!isWeapon(me.getInventory().getItemInMainHand().getType()) && !eating) {      // never punch with a pickaxe
                me.getInventory().setHeldItemSlot(restoreSlot(me)); swapCd = 6;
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
        if (retreatLeft > 0) { retreatLeft--; fwd = -1; side *= 0.6; }                       // archers peel away after a hit
        else if (baitLeft > 0) { baitLeft--; fwd = -1; side *= 0.4; }
        else if (stapLeft > 0) { stapLeft--; fwd = -0.7; }
        else if (t - hurtAt < 5 && me().getHealth() < 7 && pers.caution > 0.5f) fwd = -0.6;
        if (blunderLeft > 0) fwd *= 0.2;
        steer(n.scale(fwd).add(tan.scale(side)), 1f);

        boolean airborne = !bot.onGround();
        bot.setSprinting(wtap <= 0 && fwd > 0 && !(hit == Hit.CRIT && airborne));
        if (wtap > 0) wtap--;

        if (hit == Hit.CRIT && bot.onGround() && !bot.isInWater() && d <= 3.8 && bot.getAttackStrengthScale(0.5f) >= jumpAt() && !bot.isUsingItem() && fwd > 0) {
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

    private boolean meleeBlocked(Entity te) {
        Location from = me().getEyeLocation();
        org.bukkit.entity.Entity be = te.getBukkitEntity();
        org.bukkit.util.Vector to = be.getLocation().add(0, be.getHeight() * 0.5, 0).toVector().subtract(from.toVector());
        double len = to.length();
        if (len < 1e-4) return false;
        org.bukkit.util.RayTraceResult hit = me().getWorld().rayTraceBlocks(from, to.normalize(), len, org.bukkit.FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlock() == null) return false;
        Material m = hit.getHitBlock().getType();
        return m == Material.COBWEB || (m.isSolid() && m.isOccluding());
    }

    private void strike(Player me, Entity te) {
        if (meleeBlocked(te)) return;
        // make sure the game sees exactly the state we intend: airborne + falling + not sprinting = crit; sprinting = sprint hit
        boolean airborne = !bot.onGround() && !bot.isInWater() && !bot.onClimbable();
        if (airborne) bot.fallDistance = (float) Math.max(bot.fallDistance, bot.myFall());
        if (hit == Hit.CRIT && airborne && bot.getDeltaMovement().y < 0) { bot.setSprinting(false); bot.fallDistance = (float) Math.max(bot.fallDistance, 0.3); }
        else if (hit == Hit.SPRINT && !bot.isUsingItem()) bot.setSprinting(true);
        if (Settings.on("debug"))
            Bots.debug(String.format("%s swings (%s): strong=%b cooldown=%.2f delay=%.1ft dmgAttr=%.1f sprint=%b fall=%.2f ground=%b held=%s", bot.botName, hit,
                    bot.getAttackStrengthScale(0.5f) > 0.9f, bot.getAttackStrengthScale(0.5f), 20.0 / Math.max(0.1, bot.getAttributeValue(Attributes.ATTACK_SPEED)),
                    bot.getAttributeValue(Attributes.ATTACK_DAMAGE), bot.isSprinting(), (double) bot.fallDistance, bot.onGround(), me.getInventory().getItemInMainHand().getType()));
        // Vanilla's handleInteract calls player.swing(hand, true) - the 2-arg LivingEntity method - which only
        // broadcasts the arm animation. ServerPlayer.swing(hand) also resets attackStrengthTicker to 0, so using
        // it here would make every attack a ~20% weak hit with no crits and no sprint-hit knockback.
        bot.swing(InteractionHand.MAIN_HAND, true);
        Bots.SWINGS.put(me.getUniqueId(), Bukkit.getCurrentTick());
        double reach = bot.distanceTo(te);
        double miss = skill.miss + Math.max(0, reach - 2.3) * 0.22 + (disp == Disposition.PACIFIST ? 0.30 : 0);
        if (rnd.nextDouble() < miss) { bot.resetAttackStrengthTicker(); return; }
        boolean wasCrit = hit == Hit.CRIT;
        bot.attack(te);
        lastHit = t; comboHits++;
        if (skill.wtap) wtap = 1;
        if (skill.ordinal() >= 2 && !wasCrit && rnd.nextFloat() < 0.35f) stapLeft = 2 + rnd.nextInt(3);
        hit = (comboHits >= 1 && rnd.nextDouble() < skill.crit) ? Hit.CRIT : Hit.SPRINT;
        critSince = t;
        if (kind == Kind.ARCHER) retreatLeft = 8 + rnd.nextInt(6);                      // archers try to make space for the bow
        if (plan == W.MACE) planUntil = t;                                               // after a smash, go back to the usual weapon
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

    /** Smart chase: follow a real path (swim, climb, jump); sprint-jump behind runners; tunnel or build if there is no route. */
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
        boolean runningAway = d > 3 && targetVel.horizontalDistanceSqr() > 0.012 && targetVel.dot(te.position().subtract(bot.position())) > 0;
        if (runningAway && bot.onGround() && !bot.isInWater() && rnd.nextFloat() < 0.3f) bot.setJumping(true);     // sprint-jump chase
        if (nav.blocked()) {
            if (te.getY() - bot.getY() >= 3 && d < 14 && bot.onGround()) windBoost(me);
            if (build.solve(te.position())) bot.zza *= 0.5f;
        } else build.stop();
    }

    /** Bow work: shoot from range, keep distance. Close up, archers switch to their sword (see pickWeapon). */
    private void shoot(Player me, LivingEntity tgt, Entity te, double d, boolean los) {
        applyWeapon(me, W.BOW);
        aim(te, true);
        if (!los || d > 24) { if (bot.isUsingItem() && draw > 0) { bot.stopUsingItem(); draw = 0; } approach(me, te, d); return; }
        nav.clear();
        Vec3 to = te.position().subtract(bot.position());
        Vec3 n = new Vec3(to.x, 0, to.z);
        n = n.lengthSqr() < 1e-6 ? Vec3.ZERO : n.normalize();
        Vec3 tan = new Vec3(-n.z, 0, n.x);
        double radial = d < 9 ? -1 : d > 16 ? 0.7 : 0;
        steer(n.scale(radial).add(tan.scale(strafeDir * 0.7)), 1f);
        bot.setSprinting(false);
        if (me.getInventory().getItemInMainHand().getType() != Material.BOW) return;
        if (!bot.isUsingItem()) { if (--bowCd <= 0) { bot.startUsingItem(InteractionHand.MAIN_HAND); draw = 0; } }
        else if (++draw >= 20 + rnd.nextInt(4)) { bot.releaseUsingItem(); bowCd = 4 + rnd.nextInt(6); draw = 0; }
    }

    // ===================================================================== modern styles (traps, carts, x-bow, maces, elytras)
    /** Trapper: lure a player toward an armed pressure-plate pad and let Traps.tick decide when to spring it. */
    private boolean trapCombat(Player me, LivingEntity tgt, double d) {
        if (!Settings.on("traps") || !Settings.on("combat-styles") || !combatStyle.isTrapper()) {
            trapBaiting = false; trapChasing = false; return false;
        }
        if (trapGoal != null && trapGoal.state != Traps.State.ARMED && !trapChasing) trapDone();
        // don't get killed baiting: if hurt up close, low HP, or already on the pad, fight normally.
        if (trapBaiting && (t - hurtAt < 20 || me.getHealth() < 8 || d < 3.0)) { trapBaiting = false; return false; }
        if (trapBaiting && trapGoal != null && Traps.onPadPublic(me, trapGoal)) { trapBaiting = false; return false; }
        if (!trapBaiting && !trapChasing && tgt instanceof Player p && !Bots.isBot(p)
                && !p.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            Traps.Trap nearPlayer = Traps.nearPlayer(p, 18);
            Traps.Trap nearBot = Traps.nearest(bot, 44);
            if (nearPlayer != null && nearBot != null && nearPlayer.owner.equalsIgnoreCase(bot.botName)) {
                trapGoal = nearPlayer; trapBaiting = true;
                Bots.debug(bot.botName + " is baiting a player toward its trap");
            }
        }
        if (!trapBaiting || trapGoal == null) return false;
        Entity te = handle(tgt);
        Location pad = trapGoal.location();
        aim(te, false);
        if (d > 20) { approach(me, te, d); return true; }
        // Never walk backward onto the pad. Stand beside/far side of the pad and make the player cross it.
        Vec3 padC = new Vec3(pad.getX(), bot.getY(), pad.getZ());
        Vec3 fromPadToMe = bot.position().subtract(padC); fromPadToMe = new Vec3(fromPadToMe.x, 0, fromPadToMe.z);
        Vec3 fromPadToTgt = new Vec3(te.getX() - pad.getX(), 0, te.getZ() - pad.getZ());
        if (fromPadToMe.lengthSqr() < 0.2) fromPadToMe = fromPadToTgt.lengthSqr() < 0.2 ? new Vec3(1, 0, 0) : fromPadToTgt.scale(-1);
        fromPadToMe = fromPadToMe.normalize();
        Vec3 stand = padC.add(fromPadToMe.scale(4.8));
        // If player is already between bot and pad, sidestep away from pad center instead of retreating through it.
        boolean playerBetween = d < 6.0 && fromPadToTgt.lengthSqr() > 0.2 && fromPadToMe.dot(fromPadToTgt.normalize()) < -0.2;
        nav.clear(); build.stop();
        if (playerBetween) {
            Vec3 side = new Vec3(-fromPadToMe.z, 0, fromPadToMe.x);
            Vec3 escape = fromPadToMe.scale(0.5).add(side.scale((bot.getId() % 2 == 0 ? 1 : -1) * 0.8));
            steer(escape, 0.8f);
            bot.setSprinting(false);
        } else {
            Vec3 toStand = stand.subtract(bot.position());
            if (toStand.horizontalDistanceSqr() > 2.5) { steer(toStand, 0.95f); bot.setSprinting(toStand.horizontalDistanceSqr() > 16); }
            else {
                // hold position and look vulnerable; do NOT backpedal into trap
                if (d < 4.8) steer(fromPadToTgt.lengthSqr() < 1e-4 ? fromPadToMe : fromPadToTgt.normalize().scale(0.15), 0.25f);
                else bot.zza = 0; bot.xxa = 0;
                bot.setSprinting(false);
            }
        }
        bot.setJumping(false);
        engage = Math.max(engage, 6);
        return true;
    }

    /** X-bow cart: charge a crossbow, then fire a real arrow projectile from the cart or while strafing. */
    private void shootXbow(Player me, LivingEntity tgt, Entity te, double d, boolean los) {
        aim(te, true);
        if (!los || d > 26) { if (bot.isUsingItem()) bot.stopUsingItem(); approach(me, te, d); return; }
        nav.clear();
        int s = hotbarSlot(me, Material.CROSSBOW);
        if (s < 0) return;
        me.getInventory().setHeldItemSlot(s);
        if (me.getVehicle() == null) {
            Vec3 to = te.position().subtract(bot.position());
            Vec3 n = new Vec3(to.x, 0, to.z);
            n = n.lengthSqr() < 1e-6 ? Vec3.ZERO : n.normalize();
            Vec3 tan = new Vec3(-n.z, 0, n.x);
            double radial = d < 9 ? -0.8 : d > 16 ? 0.5 : 0;
            steer(n.scale(radial).add(tan.scale(strafeDir * 0.6)), 1f);
        }
        bot.setSprinting(false);
        if (!bot.isUsingItem()) {
            if (xbowCd <= 0) { bot.startUsingItem(InteractionHand.MAIN_HAND); xbowCharge = 0; }
        } else if (++xbowCharge >= 20) {
            bot.stopUsingItem();
            fireXbow(me, te);
            xbowCd = 36 + rnd.nextInt(18);
            xbowCharge = 0;
        }
    }
    private void fireXbow(Player me, Entity te) {
        Location eye = me.getEyeLocation();
        double d = bot.distanceTo(te), lead = d / 45.0;
        Vector to = new Vector(te.getX() + targetVel.x * lead - eye.getX(),
                te.getY() + te.getBbHeight() * 0.55 + targetVel.y * lead - eye.getY(),
                te.getZ() + targetVel.z * lead - eye.getZ());
        if (to.lengthSquared() < 1e-6) return;
        Vector dir = to.normalize();
        // Don't shoot through walls/cobwebs and don't fire blind.
        org.bukkit.util.RayTraceResult blockHit = me.getWorld().rayTraceBlocks(eye, dir.clone(), Math.max(1.0, d - 0.2), org.bukkit.FluidCollisionMode.NEVER, true);
        if (blockHit != null && blockHit.getHitBlock() != null) return;
        Arrow a = me.getWorld().spawnArrow(eye.clone().add(dir.clone().multiply(0.6)), dir.multiply(3.0), 1.0f, 0.0f);
        a.setShooter(me);
        a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        me.getWorld().playSound(me.getLocation(), Sound.ITEM_CROSSBOW_SHOOT, 1f, 1f);
        bot.swing(InteractionHand.MAIN_HAND, true);
    }

    /** Mace PvP: launch with a wind charge, then dive toward the target so the smash lands on them. */
    private void maceDive(Player me, Entity te, double d) {
        if (!Settings.on("wind-charges") || !has(me, W.MACE)) return;
        if (elytraMaceCd > 0) elytraMaceCd--;
        float skillFactor = 0.6f + skill.ordinal() * 0.25f;
        // Ground launch for mace engage (non-elytra or fallback).
        if (bot.onGround() && d > 3.0 && d < 14 && t - lastLaunch > (70 - skill.ordinal() * 8)
                && rnd.nextFloat() < 0.03f * skillFactor) { windBoost(me); return; }
        // Normal macing: jump toward the target so the falling smash actually lands in melee range.
        if (bot.onGround() && d > 1.5 && d < 5.0 && bot.getAttackStrengthScale(0.5f) > 0.75f
                && !bot.isUsingItem() && rnd.nextFloat() < 0.12f * skillFactor) {
            Vec3 to = te.position().subtract(bot.position());
            Vec3 flat = new Vec3(to.x, 0, to.z);
            if (flat.lengthSqr() > 1e-4) steer(flat.normalize(), 0.9f);
            bot.setSprinting(false); bot.setJumping(true);
            if (plan != W.MACE) { plan = W.MACE; planUntil = t + 24; }
        }
        if (!bot.onGround() && bot.getDeltaMovement().y < -0.05) {
            Vec3 to = te.position().subtract(bot.position());
            if (to.horizontalDistanceSqr() > 0.25) steer(new Vec3(to.x, 0, to.z).normalize(), 0.85f + 0.15f * skill.ordinal());
            lookAt(te.position().add(0, 0.9, 0), 0.65f);
            bot.fallDistance = (float) Math.max(bot.fallDistance, bot.myFall());
            if (plan != W.MACE) { plan = W.MACE; planUntil = t + 24; }
            // Swap to chestplate before impact so the mace damage is not nerfed by elytra.
            ItemStack chest = me.getInventory().getChestplate();
            if (chest != null && chest.getType() == Material.ELYTRA && bot.fallDistance > 1.4f) {
                savedChest = chest.clone();
                ItemStack best = bestChestplate(me);
                me.getInventory().setChestplate(best);
            }
            // keep falling toward target; no early ground slap
            if (d < 2.0 && bot.fallDistance < 1.5f) bot.setDeltaMovement(bot.getDeltaMovement().add(0, -0.08, 0));
        }
        // after landing, re-equip elytra for chain only when safe and this bot actually uses elytra-mace style
        if (bot.onGround() && combatStyle == CombatStyle.ELYTRA_MACE && savedChest != null && savedChest.getType() == Material.ELYTRA) {
            ItemStack chest = me.getInventory().getChestplate();
            boolean safe = t - hurtAt > 25 && d > 6.5 && me.getHealth() > 8;
            if (safe && (chest == null || chest.getType() != Material.ELYTRA)) me.getInventory().setChestplate(savedChest);
            if (chest != null && chest.getType() == Material.ELYTRA) savedChest = null;
            if (safe) elytraCd = Math.min(elytraCd, 20 - Math.min(10, skill.ordinal() * 3));
        }
    }
    /** Cart PvP means TNT minecart PvP. X-bow/insta carts use minecarts for mobility. */
    private void vehicleTick(Player me, boolean combat) {
        org.bukkit.entity.Entity veh = me.getVehicle();
        if (veh instanceof Minecart cart) {
            boolean done = !combat || t >= cartUntil
                    || (target != null && target.isValid() && bot.distanceTo(handle(target)) < 2.2 && combatStyle != CombatStyle.INSTA_CART);
            if (done) { me.leaveVehicle(); cart.remove(); cartUntil = -999; return; }
            Vec3 goal = target != null && target.isValid() ? handle(target).position() : null;
            Vec3 dir = goal == null
                    ? new Vec3(-Math.sin(Math.toRadians(bot.getYRot())), 0, Math.cos(Math.toRadians(bot.getYRot())))
                    : new Vec3(goal.x - bot.getX(), 0, goal.z - bot.getZ());
            if (dir.lengthSqr() > 1e-4) {
                dir = dir.normalize();
                double speed = combatStyle == CombatStyle.INSTA_CART ? 1.45 : 1.15;
                cart.setVelocity(new Vector(dir.x * speed, cart.getVelocity().getY() * 0.5, dir.z * speed));
                float ty = (float) (Mth.atan2(dir.z, dir.x) * 57.29578) - 90f;
                bot.setYRot(ty); bot.setYHeadRot(ty);
            }
            if (combatStyle == CombatStyle.CART_PVP && cartCd <= 0 && t % 10 == 0 && target != null) maybePlaceTntCart(me, handle(target));
            return;
        }
        if (!combat || !Settings.on("combat-styles") || !combatStyle.isCart() || cartCd > 0
                || target == null || !target.isValid() || !bot.onGround()) return;
        double d = bot.distanceTo(handle(target));
        boolean insta = combatStyle == CombatStyle.INSTA_CART;
        boolean webbed = me.getWorld().getBlockAt(bot.blockPosition().getX(), bot.blockPosition().getY(), bot.blockPosition().getZ()).getType() == Material.COBWEB;

        if (combatStyle == CombatStyle.CART_PVP) {
            if (d > 2.5 && d < 11 && rnd.nextFloat() < 0.10f) { maybePlaceTntCart(me, handle(target)); return; }
            if (d > 6 && d < 18 && rnd.nextFloat() < 0.03f) tryPlaceRideCart(me, false);
            return;
        }

        boolean chance = insta
                ? ((d < 8 && rnd.nextFloat() < 0.05f) || (t - hurtAt < 4 && d < 12 && rnd.nextFloat() < 0.45f) || webbed)
                : (d > 5 && d < 24 && rnd.nextFloat() < 0.10f); // xbow cart mobility
        if (!chance) return;
        tryPlaceRideCart(me, insta);
    }

    private void tryPlaceRideCart(Player me, boolean insta) {
        int railSlot = hotbarSlot(me, Material.RAIL);
        int cartSlot = hotbarSlot(me, Material.MINECART);
        if (cartSlot < 0) cartSlot = hotbarSlot(me, Material.TNT_MINECART);
        if (railSlot < 0 || cartSlot < 0) return;
        BlockPos feet = bot.blockPosition();
        Location railPos = new Location(me.getWorld(), feet.getX(), feet.getY(), feet.getZ());
        org.bukkit.block.Block railBlock = railPos.getBlock();
        lookAt(new Vec3(railPos.getX() + 0.5, railPos.getY() + 0.2, railPos.getZ() + 0.5), 0.8f);
        if (railBlock.getType() != Material.RAIL && railBlock.getType() != Material.POWERED_RAIL) {
            if (!(railBlock.isEmpty() || railBlock.isReplaceable())) return;
            me.getInventory().setHeldItemSlot(railSlot);
            railBlock.setType(Material.RAIL);
            consume(me, Material.RAIL);
            me.getWorld().playSound(railPos, Sound.BLOCK_STONE_PLACE, 0.9f, 1f);
            bot.swing(InteractionHand.MAIN_HAND, true);
        }
        Location spawnAt = new Location(me.getWorld(), feet.getX() + 0.5, feet.getY() + 0.35, feet.getZ() + 0.5);
        me.getInventory().setHeldItemSlot(cartSlot);
        ItemStack cartItem = me.getInventory().getItem(cartSlot);
        org.bukkit.entity.Entity cart;
        if (cartItem != null && cartItem.getType() == Material.TNT_MINECART) {
            cart = me.getWorld().spawn(spawnAt, org.bukkit.entity.minecart.ExplosiveMinecart.class);
            consume(me, Material.TNT_MINECART);
        } else {
            cart = me.getWorld().spawn(spawnAt, Minecart.class);
            consume(me, Material.MINECART);
        }
        if (!cart.addPassenger(me)) { cart.remove(); return; }
        me.getWorld().playSound(spawnAt, Sound.BLOCK_METAL_PLACE, 1f, 1f);
        cartUntil = t + (insta ? 90 : 180);
        cartCd = insta ? 100 : 220;
        Bots.debug(bot.botName + " dropped an " + (insta ? "insta cart" : "cart") + " (" + combatStyle.label + ")");
    }

    private void maybePlaceTntCart(Player me, Entity te) {
        int railSlot = hotbarSlot(me, Material.RAIL);
        int tntCartSlot = hotbarSlot(me, Material.TNT_MINECART);
        if (railSlot < 0 || tntCartSlot < 0) return;
        Location tl = te.getBukkitEntity().getLocation();
        Block base = tl.getBlock().getRelative(0, -1, 0);
        if (!base.getType().isSolid() || base.isLiquid()) base = me.getLocation().getBlock().getRelative(0, -1, 0);
        Block rail = base.getRelative(0, 1, 0);
        if (rail.getType() != Material.AIR && !Tag.RAILS.isTagged(rail.getType())) return;
        if (rail.getLocation().distanceSquared(me.getLocation()) > 36) return;
        lookAt(new Vec3(rail.getX() + 0.5, rail.getY() + 0.2, rail.getZ() + 0.5), 0.9f);
        me.getInventory().setHeldItemSlot(railSlot);
        rail.setType(Material.RAIL);
        consume(me, Material.RAIL);
        bot.swing(InteractionHand.MAIN_HAND, true);
        me.getInventory().setHeldItemSlot(tntCartSlot);
        me.getWorld().spawn(rail.getLocation().add(0.5, 0.1, 0.5), org.bukkit.entity.minecart.ExplosiveMinecart.class);
        consume(me, Material.TNT_MINECART);
        me.getWorld().playSound(rail.getLocation(), Sound.BLOCK_METAL_PLACE, 1f, 1f);
        cartCd = 100 + rnd.nextInt(60);
    }

    /** Elytra mace: rocket up, glide above, unequip elytra, dive for mace hit, re-equip and chain. */
    private int findElytraSlot(Player me) {
        for (int i = 0; i < 36; i++) { ItemStack it = me.getInventory().getItem(i); if (it != null && it.getType() == Material.ELYTRA) return i; }
        return -1;
    }

    /** Elytra+mace: keep chestplate on normally, equip elytra only to launch/glide, swap chestplate back before mace hit. */
    private void elytraTick(Player me, boolean combat) {
        if (!Settings.on("elytras") || !Settings.on("combat-styles") || combatStyle != CombatStyle.ELYTRA_MACE) return;
        ItemStack chest = me.getInventory().getChestplate();
        boolean wearingElytra = chest != null && chest.getType() == Material.ELYTRA;
        boolean hasElytraItem = wearingElytra || findElytraSlot(me) >= 0 || (savedChest != null && savedChest.getType() == Material.ELYTRA);
        if (!hasElytraItem) return;

        // If we landed after a dive, put chestplate back on.
        if (wearingElytra && bot.onGround() && !bot.isFallFlying()) {
            ItemStack old = chest.clone();
            ItemStack best = bestChestplate(me);
            me.getInventory().setChestplate(best);
            if (best != null) me.getInventory().removeItem(best);
            if (savedChest == null || savedChest.getType() != Material.ELYTRA) savedChest = old;
            // store elytra back in inventory
            if (findElytraSlot(me) < 0) putBack(me, old);
            wearingElytra = false;
            elytraCd = Math.max(elytraCd, 20 + rnd.nextInt(20) - skill.ordinal() * 3);
        }

        if (bot.isFallFlying()) {
            elytraTime++;
            Entity te = target != null && target.isValid() && !target.isDead() ? handle(target) : null;
            double altitude = bot.getY() - me.getWorld().getHighestBlockYAt((int) bot.getX(), (int) bot.getZ());
            Vec3 goal;
            if (combat && te != null) {
                double hd = Math.hypot(te.getX() - bot.getX(), te.getZ() - bot.getZ());
                double diveChance = 0.30 + skill.ordinal() * 0.18;
                if (hd < (7 + skill.ordinal()) && bot.getY() - te.getY() > 4.5 && rnd.nextDouble() < diveChance) {
                    // Commit to mace dive: swap to chestplate before impact, keep elytra.
                    ItemStack ely = me.getInventory().getChestplate();
                    if (ely != null && ely.getType() == Material.ELYTRA) savedChest = ely.clone();
                    ItemStack best = bestChestplate(me);
                    me.getInventory().setChestplate(best);
                    if (best != null) me.getInventory().removeItem(best);
                    bot.stopFallFlying();
                    elytraCd = 45 + rnd.nextInt(35) - skill.ordinal() * 5;
                    lookAt(te.position().add(0, 0.9, 0), 0.9f);
                    if (has(me, W.MACE)) { plan = W.MACE; planUntil = t + 30; }
                    return;
                }
                goal = te.position().add(0, 12, 0);
            } else {
                if (roamGoal == null || bot.position().distanceToSqr(roamGoal) < 100 || elytraTime > 500) {
                    double ang = rnd.nextDouble() * Math.PI * 2, r = 60 + rnd.nextDouble() * 80;
                    roamGoal = bot.position().add(Math.cos(ang) * r, 12 + rnd.nextDouble() * 14, Math.sin(ang) * r);
                    elytraTime = 0;
                }
                goal = roamGoal;
            }
            if (altitude < 4 || elytraTime > 650) { bot.stopFallFlying(); elytraCd = 120; return; }
            Vec3 to = goal.subtract(bot.position());
            double h = Math.hypot(to.x, to.z);
            float ty = (float) (Mth.atan2(to.z, to.x) * 57.29578) - 90f;
            float tp = Mth.clamp((float) (-(to.y / Math.max(8, h)) * 55), -30f, 28f);
            turnTo(ty, tp, 45f + skill.ordinal() * 8f, 0.45f);
            Vec3 v = bot.getDeltaMovement();
            double minSpeed = 0.85 + skill.ordinal() * 0.08;
            if (Math.hypot(v.x, v.z) < minSpeed) {
                Vec3 f = bot.getLookAngle();
                bot.setDeltaMovement(v.x + f.x * 0.24, v.y, v.z + f.z * 0.24);
            }
            if (Settings.on("wind-charges") && t - lastLaunch > (35 - skill.ordinal() * 4)
                    && Math.hypot(v.x, v.z) < 1.1 && hotbarSlot(me, Material.WIND_CHARGE) >= 0 && rnd.nextFloat() < 0.08f * (0.7f + skill.ordinal() * 0.25f)) {
                useHotbar(me, hotbarSlot(me, Material.WIND_CHARGE));
                Vec3 look = bot.getLookAngle();
                bot.setDeltaMovement(bot.getDeltaMovement().add(look.x * 0.7, Math.max(0.2, look.y * 0.4), look.z * 0.7));
                lastLaunch = t;
            }
            return;
        }

        // Not flying. Launch only when we want to start an elytra+mace chain.
        if (!bot.onGround() && elytraCd < 180) bot.tryToStartFallFlying();
        if (!bot.onGround() || elytraCd > 0) return;
        boolean wantLaunch = combat && target != null && target.isValid()
                && bot.distanceTo(handle(target)) > 8 && bot.distanceTo(handle(target)) < 46 && t - hurtAt > 15 && me.getHealth() > 8;
        if (!wantLaunch) return;
        int elySlot = findElytraSlot(me);
        if (elySlot < 0 && !(savedChest != null && savedChest.getType() == Material.ELYTRA) && !wearingElytra) return;
        if (!wearingElytra) {
            ItemStack oldChest = me.getInventory().getChestplate();
            ItemStack ely = (savedChest != null && savedChest.getType() == Material.ELYTRA) ? savedChest.clone() : me.getInventory().getItem(elySlot);
            if (ely == null || ely.getType() != Material.ELYTRA) return;
            me.getInventory().setChestplate(ely.clone());
            if (elySlot >= 0) me.getInventory().setItem(elySlot, oldChest);
            else putBack(me, oldChest);
            savedChest = ely.clone();
        }
        if (Settings.on("wind-charges") && hotbarSlot(me, Material.WIND_CHARGE) >= 0) {
            windBoost(me);
            elytraCd = 90 - Math.min(35, skill.ordinal() * 10);
            elytraTime = 0;
        }
    }

    private void putBack(Player me, ItemStack it) {
        if (it == null || it.getType().isAir()) return;
        for (int i = 0; i < 36; i++) { ItemStack cur = me.getInventory().getItem(i); if (cur == null || cur.getType().isAir()) { me.getInventory().setItem(i, it); return; } }
        me.getWorld().dropItemNaturally(me.getLocation(), it);
    }
    // ===================================================================== item tricks (real item use = real animation)
    private ItemStack bestChestplate(Player me) {
        ItemStack best = null; int bestScore = -1;
        ItemStack[] items = me.getInventory().getContents();
        for (ItemStack it : items) {
            if (it == null) continue;
            Material m = it.getType();
            String n = m.name();
            if (!n.endsWith("_CHESTPLATE")) continue;
            int score = n.contains("NETHERITE") ? 5 : n.contains("DIAMOND") ? 4 : n.contains("IRON") ? 3 : n.contains("CHAINMAIL") ? 2 : n.contains("GOLD") ? 1 : 0;
            if (score > bestScore) { bestScore = score; best = it.clone(); }
        }
        return best;
    }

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
    /** Defensive web: a weak, hurt bot drops a cobweb on the ground between itself and whoever is chasing it. */
    private void maybeWeb(Player me, Entity te, double d) {
        if (!Settings.on("web-spam") || webCd > 0 || skill.ordinal() > 1) return;
        if (d < 1.5 || d > 5.5 || me.getHealth() > 12) return;
        Vec3 u = new Vec3(te.getX() - bot.getX(), 0, te.getZ() - bot.getZ());
        if (u.lengthSqr() < 1e-4) return;
        u = u.normalize();
        BlockPos wp = BlockPos.containing(bot.getX() + u.x * 1.3, bot.getY(), bot.getZ() + u.z * 1.3);
        if (build.placeMat(wp, Material.COBWEB)) webCd = 25 + rnd.nextInt(40);
    }
    /** Offensive web: right after landing a hit, drop a cobweb at the target's feet so they get stuck. Only onto solid ground. */
    private void maybeWebTrap(Player me, Entity te, double d) {
        if (!Settings.on("web-spam") || webTrapCd > 0 || skill.ordinal() > 1) return;
        if (t - lastHit > 8 || d < 1.2 || d > 4.5 || rnd.nextFloat() > 0.35f) return;
        if (build.placeMat(BlockPos.containing(te.getX(), te.getY(), te.getZ()), Material.COBWEB)) webTrapCd = 60 + rnd.nextInt(60);
    }

    /** Good players heal early, especially against a mace, or when HP is dropping fast. */
    private double healAt(LivingEntity tgt) {
        double base = switch (skill) { case NOOB -> 0; case AVERAGE -> 6; case GOOD -> 11; case PRO -> 14; };
        if (skill.ordinal() >= 2) {
            if (tgt instanceof Player tp && tp.getInventory().getItemInMainHand().getType() == Material.MACE) base += 6;
            if (recentDamage > 6) base += 3;
        }
        return Math.min(18, base);
    }
    private boolean maybeHeal(Player me, LivingEntity tgt, Entity te, double d) {
        if (eating) {
            Vec3 away = bot.position().subtract(te.position());
            // Keep creating space while eating; don't stand still and get comboed, and never attack mid-gap.
            if (d < 9) steer(new Vec3(away.x, 0, away.z), 1f);
            bot.setSprinting(d < 9);
            // Good/pro bots finish the whole gap to full health and saturation when far enough away.
            if (me.getHealth() >= me.getMaxHealth() - 0.5 && me.getFoodLevel() >= 20 && (skill.ordinal() < 2 || d > 7.5)) {
                bot.stopUsingItem(); eating = false;
            }
            return true;
        }
        double hp = me.getHealth();
        double start = healAt(tgt), critical = Math.max(5.0, start * 0.5);
        boolean hasGap = hotbarSlot(me, Material.GOLDEN_APPLE) >= 0;
        boolean overwhelmed = recentDamage > 8 || (me.getHealth() < 12 && d < 4.5 && t - hurtAt < 20);
        PotionType ht = null;
        if (skill.ordinal() >= 2 && Settings.on("potions"))
            ht = findPotion(me, PotionType.STRONG_HEALING) >= 0 ? PotionType.STRONG_HEALING : findPotion(me, PotionType.HEALING) >= 0 ? PotionType.HEALING : null;
        // dangerously low: no time to chew, splash health now (not repeatedly)
        if (ht != null && hp <= critical && potHealCd <= 0 && d > 1.2 && (d < 6 || !hasGap)) {
            if (throwPotion(me, ht, true)) { potHealCd = 45; return true; }
        }
        // hurt: eat a gap when there is enough distance, or when overwhelmed and we can disengage.
        boolean canDisengage = d > 4.0 || !bot.hasLineOfSight(te) || overwhelmed;
        boolean shouldEat = hp <= start || (skill.ordinal() >= 2 && hasGap && d > 8.5 && (hp < me.getMaxHealth() - 2 || me.getFoodLevel() < 18));
        if (shouldEat && eatCd <= 0 && hasGap && canDisengage) {
            int s = hotbarSlot(me, Material.GOLDEN_APPLE);
            me.getInventory().setHeldItemSlot(s); bot.startUsingItem(InteractionHand.MAIN_HAND);
            eating = true; eatCd = (skill.ordinal() >= 2 && d > 8.5) ? 40 : 90; return true;
        }
        // no golden apples left: potions are the only option
        if (ht != null && !hasGap && hp <= start * 0.7 && potHealCd <= 0 && d > 1.2 && throwPotion(me, ht, true)) { potHealCd = 45; return true; }
        return false;
    }

    // ===================================================================== potions (real splash potions: real throw, real splash sound)
    private int findPotion(Player me, PotionType type) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = me.getInventory().getItem(i);
            if (st != null && st.getType() == Material.SPLASH_POTION && st.getItemMeta() instanceof PotionMeta pm && pm.getBasePotionType() == type) return i;
        }
        return -1;
    }
    /** Throws a splash potion. Some bots look straight UP (and wait for it to land), others look straight DOWN at their feet. */
    private boolean throwPotion(Player me, PotionType type, boolean forceDown) {
        int idx = findPotion(me, type);
        if (idx < 0) return false;
        boolean up = pers.potUp && !forceDown;
        // Snap the pitch BEFORE using the item: easing over ticks would throw the potion several blocks in front.
        bot.setXRot(up ? -84f : 89f);
        bot.setYHeadRot(bot.getYRot());
        if (idx > 8) {                                   // pull it into the hotbar the way a player would
            ItemStack a = me.getInventory().getItem(UTIL), b = me.getInventory().getItem(idx);
            me.getInventory().setItem(UTIL, b); me.getInventory().setItem(idx, a);
            idx = UTIL;
        }
        boolean ok = useHotbar(me, idx);
        if (ok) potWait = up ? 36 : 4;                   // stand still until the splash actually lands
        return ok;
    }
    private PotionType nextBuffPot(Player me) {
        PotionType[][] want = {{PotionType.FIRE_RESISTANCE}, {PotionType.STRONG_SWIFTNESS, PotionType.SWIFTNESS}, {PotionType.STRONG_STRENGTH, PotionType.STRENGTH}};
        PotionEffectType[] eff = {PotionEffectType.FIRE_RESISTANCE, PotionEffectType.SPEED, PotionEffectType.STRENGTH};
        for (int i = 0; i < 3; i++) {
            org.bukkit.potion.PotionEffect active = me.getPotionEffect(eff[i]);
            if (active != null && active.getDuration() > 70) continue;   // repot as soon as a buff is about to run out
            for (PotionType p : want[i]) if (!noPot.contains(p) && findPotion(me, p) >= 0) return p;
        }
        return null;
    }
    /** Pot up before and during fights; repot fire resistance, speed and strength whenever they run out. */
    private boolean potUpTick(Player me, double d) {
        if (!Settings.on("potions")) return false;
        if (potWait > 0) { potWait--; return true; }
        if (!willPot || potCd > 0 || d < 4.5) return false;
        PotionType need = nextBuffPot(me);
        if (need == null) { potted = true; return false; }
        if (throwPotion(me, need, false)) { potCd = 14; return true; }
        noPot.add(need);
        return false;
    }
    /** When a bot starts running it may splash itself with invisibility and speed to get away. */
    private boolean fleePots(Player me, double d) {
        if (!Settings.on("potions")) return false;
        if (potWait > 0) { potWait--; return true; }
        if (!fleePotsDone) {
            fleePotsDone = true; fleeQ.clear();
            if (rnd.nextDouble() < 0.35 + 0.15 * skill.ordinal() && d > 2.5) {
                if (!me.hasPotionEffect(PotionEffectType.INVISIBILITY) && findPotion(me, PotionType.INVISIBILITY) >= 0) fleeQ.add(PotionType.INVISIBILITY);
                if (!me.hasPotionEffect(PotionEffectType.SPEED)) {
                    if (findPotion(me, PotionType.STRONG_SWIFTNESS) >= 0) fleeQ.add(PotionType.STRONG_SWIFTNESS);
                    else if (findPotion(me, PotionType.SWIFTNESS) >= 0) fleeQ.add(PotionType.SWIFTNESS);
                }
            }
        }
        if (fleeQ.isEmpty() || potCd > 0) return false;
        PotionType p = fleeQ.remove(0);
        if (throwPotion(me, p, false)) { potCd = 8; return true; }
        return false;
    }

    // ===================================================================== fleeing / hiding
    private void flee(Player me, LivingEntity tgt) {
        Entity te = handle(tgt);
        double d = bot.distanceTo(te);
        boolean los = bot.hasLineOfSight(te);
        unseenTicks = los ? 0 : unseenTicks + 1;
        diveWanted = bot.isInWater() && Settings.on("water-escape") && d < 16;      // go under the water to get away
        if (fleePots(me, d)) return;
        if (maybeHeal(me, tgt, te, d > 7 ? 99 : d)) return;
        maybeWeb(me, te, d);
        if (d < 7 && rnd.nextFloat() < 0.02f) windBoost(me);
        // hiding spots only make sense once the threat can no longer see us, and never while it is right behind us
        if (dig == Dig.NONE && disp == Disposition.PACIFIST && Settings.on("block-edit") && t - lastDig > 600
                && bot.onGround() && !bot.isInWater() && ((unseenTicks > 40 && d > 10) || d > 28)) {
            if (Settings.on("mole-escape") && rnd.nextFloat() < 0.5f && startMole(me, te)) return;
            if (Settings.on("dig-down")) { startHole(me); return; }
        }
        if (!nav.active() || nav.blocked() || t >= fleeRepickAt) { pickFleePoint(te); fleeRepickAt = t + 70 + rnd.nextInt(50); }   // commit to a route
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir == null) { Vec3 a = bot.position().subtract(te.position()); dir = new Vec3(a.x, 0, a.z); }
        if (dir.lengthSqr() > 1e-4) {
            dir = dir.normalize();
            fleeDir = fleeDir == null ? dir : fleeDir.scale(0.8).add(dir.scale(0.2));       // smooth the turns: no twitching
            if (fleeDir.lengthSqr() > 1e-4) dir = fleeDir.normalize();
            lookDir(dir);
        }
        steer(dir, 1f); bot.setSprinting(true);
        if (nav.wantJump()) bot.setJumping(true);
        if (bot.isInWater()) bot.setJumping(!diveWanted);
        else if (bot.onGround() && rnd.nextFloat() < 0.09f) bot.setJumping(true);      // sprint-jump while running, like a player
        if (eating && bot.isUsingItem()) { bot.stopUsingItem(); eating = false; }
        if (!eating && d < 2.8 && (nav.blocked() || nav.dir() == null) && t - lastHit > 14 && bot.hasLineOfSight(te)) {
            aim(te, false);
            if (bot.getAttackStrengthScale(0.5f) > 0.9f && rnd.nextFloat() < 0.6f) strike(me, te);
        }
    }
    private double threatDistance(Player me) {
        LivingEntity th = fearEntity(me);
        if (th == null && provoker != null && t - provokedAt < 1200 && Bukkit.getEntity(provoker) instanceof LivingEntity le && le.isValid() && le.getWorld().equals(me.getWorld())) th = le;
        return th == null ? 999 : bot.distanceTo(handle(th));
    }
    private void startHole(Player me) {
        holeDepth = build.pickBlock(me) == null ? 2 : 3 + rnd.nextInt(2);        // deeper holes need blocks to climb back out
        dig = Dig.DOWN; holeY = bot.blockPosition().getY(); lastDig = t; moleEntrance = null; nav.clear();
    }
    /** Looks for a hillside/wall away from the threat to tunnel into. */
    private boolean startMole(Player me, Entity te) {
        Vec3 away = bot.position().subtract(te.position());
        away = new Vec3(away.x, 0, away.z);
        if (away.lengthSqr() < 0.01) return false;
        away = away.normalize();
        ServerLevel lv = bot.serverLevel(); BlockPos c = bot.blockPosition();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int best = -1; double bestDot = 0.2;
        for (int i = 0; i < 4; i++) {
            double dot = dirs[i][0] * away.x + dirs[i][1] * away.z;
            if (dot < bestDot) continue;
            for (int k = 1; k <= 6; k++) {
                BlockPos f = c.offset(dirs[i][0] * k, 0, dirs[i][1] * k), h = f.above();
                boolean sf = !lv.getBlockState(f).getCollisionShape(lv, f).isEmpty() && lv.getBlockState(f).getDestroySpeed(lv, f) >= 0;
                boolean sh = !lv.getBlockState(h).getCollisionShape(lv, h).isEmpty() && lv.getBlockState(h).getDestroySpeed(lv, h) >= 0;
                if (sf && sh) { best = i; bestDot = dot; break; }
                if (sf != sh) break;                       // a ledge or a bump, not a wall worth tunnelling into
            }
        }
        if (best < 0) return false;
        moleDx = dirs[best][0]; moleDz = dirs[best][1]; moleLen = 0; moleTarget = 8 + rnd.nextInt(5);
        moleEntrance = c; lastCell = c; dug.clear(); curMinePos = null; minedMat = null;
        dig = Dig.TUNNEL; lastDig = t; nav.clear();
        return true;
    }
    private void noteMined(BlockPos pos) {
        if (pos.equals(curMinePos)) return;
        curMinePos = pos;
        minedMat = bot.getBukkitEntity().getWorld().getBlockAt(pos.getX(), pos.getY(), pos.getZ()).getType();
    }
    /** What to patch a tunnel with: what we are digging through (stone -> cobblestone) if we have it. */
    private void patch(Player me, BlockPos pos) {
        Material m = minedMat;
        if (m == Material.STONE) m = Material.COBBLESTONE;
        else if (m == Material.DEEPSLATE) m = Material.COBBLED_DEEPSLATE;
        else if (m == Material.GRASS_BLOCK || m == Material.PODZOL || m == Material.MYCELIUM || m == Material.DIRT_PATH || m == Material.ROOTED_DIRT) m = Material.DIRT;
        if (m == null || !m.isBlock() || !me.getInventory().contains(m)) m = build.pickBlock(me);
        if (m != null) build.placeMat(pos, m);
    }

    /** Hide in a deep sealed hole, or a 1x1 tunnel patched shut behind us, until the danger is far away or gone. */
    private boolean digHide(Player me) {
        switch (dig) {
            case DOWN -> {
                double cx = bot.blockPosition().getX() + 0.5, cz = bot.blockPosition().getZ() + 0.5;
                if (bot.onGround() && Math.hypot(bot.getX() - cx, bot.getZ() - cz) > 0.14) {      // line up with the middle of the block first
                    steer(new Vec3(cx - bot.getX(), 0, cz - bot.getZ()), 0.35f); return true;
                }
                if (!build.digDown()) { dig = Dig.NONE; build.stop(); return false; }
                if (bot.getY() <= holeY - (holeDepth - 0.1) && bot.onGround()) { dig = Dig.SEAL; build.stop(); }
                return true;
            }
            case SEAL -> {
                turnTo(bot.getYRot(), -90f, 90f, 1f);
                Material m = build.pickBlock(me);
                if (m != null) build.placeMat(new BlockPos(bot.blockPosition().getX(), holeY, bot.blockPosition().getZ()), m);
                dig = Dig.WAIT; waitLeft = 160 + rnd.nextInt(120);
                return true;
            }
            case WAIT -> {
                if (t - hurtAt < 20 || threatDistance(me) < 4.5) {      // someone found us: break out of the hole and run
                    forceFightUntil = 0;
                    dig = bot.getY() < holeY - 0.5 || moleEntrance == null ? Dig.EXIT : Dig.TUNNEL_OUT;
                    build.stop(); return true;
                }
                bot.setShiftKeyDown(true);
                if (waitLeft > 0) waitLeft--;
                else if (threatDistance(me) > 40) dig = moleEntrance != null ? Dig.TUNNEL_OUT : Dig.EXIT;      // stay put until they are gone or far away
                return true;
            }
            case EXIT -> {
                if (bot.getY() >= holeY - 0.2 && bot.onGround()) { dig = Dig.NONE; build.stop(); fearOf = null; provoker = null; return false; }
                if (!build.solve(new Vec3(bot.getX(), holeY + 1.0, bot.getZ()))) { dig = Dig.NONE; return false; }
                return true;
            }
            case TUNNEL -> {
                ServerLevel lv = bot.serverLevel();
                BlockPos feet = bot.blockPosition();
                if (!feet.equals(lastCell) && feet.equals(lastCell.offset(moleDx, 0, moleDz))) {          // stepped into the next cell
                    if (dug.contains(lastCell)) { patch(me, lastCell); patch(me, lastCell.above()); }      // patch the tunnel shut behind us
                    if (dug.contains(feet)) moleLen++;
                    lastCell = feet;
                }
                if (moleLen >= moleTarget) { dig = Dig.WAIT; waitLeft = 160 + rnd.nextInt(120); bot.setSprinting(false); return true; }
                BlockPos aheadF = feet.offset(moleDx, 0, moleDz), aheadH = aheadF.above();
                boolean solidF = !lv.getBlockState(aheadF).getCollisionShape(lv, aheadF).isEmpty();
                boolean solidH = !lv.getBlockState(aheadH).getCollisionShape(lv, aheadH).isEmpty();
                Vec3 dirv = new Vec3(moleDx, 0, moleDz);
                if (!solidF && !solidH && dug.isEmpty()) {                 // still running to the wall
                    bot.setSprinting(true); steer(dirv, 1f); lookDir(dirv); return true;
                }
                bot.setSprinting(false);                                   // inside a 1x1 tunnel you move at digging pace, never sprinting
                double off = moleDx != 0 ? bot.getZ() - (feet.getZ() + 0.5) : bot.getX() - (feet.getX() + 0.5);
                if (Math.abs(off) > 0.15 && bot.onGround()) { steer(moleDx != 0 ? new Vec3(0, 0, -off) : new Vec3(-off, 0, 0), 0.3f); return true; }
                lookAt(Vec3.atCenterOf(aheadH), 0.6f);
                if (solidH) { noteMined(aheadH); dug.add(aheadF); if (!build.mineBlock(aheadH)) { dig = Dig.NONE; return false; } return true; }
                if (solidF) { noteMined(aheadF); dug.add(aheadF); if (!build.mineBlock(aheadF)) { dig = Dig.NONE; return false; } return true; }
                steer(dirv, 0.5f);                                         // walk into the freshly dug cell
                return true;
            }
            case TUNNEL_OUT -> {
                if (moleEntrance == null || bot.position().distanceTo(Vec3.atCenterOf(moleEntrance)) < 1.8) {
                    dig = Dig.NONE; moleEntrance = null; build.stop(); fearOf = null; provoker = null; return false;
                }
                bot.setSprinting(false);
                if (!build.solve(Vec3.atCenterOf(moleEntrance))) { dig = Dig.NONE; return false; }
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
        if (Settings.on("water-escape") && rnd.nextFloat() < 0.8f) {              // lakes and rivers are great escape routes
            BlockPos w = findWaterEscape(a);
            if (w != null && nav.goToPos(w)) return;
        }
        for (int i = 0; i < 3; i++) {
            double ang = (rnd.nextDouble() - 0.5) * 1.2 * (i + 1);
            double cx = a.x * Math.cos(ang) - a.z * Math.sin(ang), cz = a.x * Math.sin(ang) + a.z * Math.cos(ang);
            BlockPos bp = BlockPos.containing(bot.getX() + cx * 14, bot.getY(), bot.getZ() + cz * 14);
            if (nav.goToPos(bp)) return;
        }
    }
    /** Finds deep water that lies roughly away from the threat. */
    private BlockPos findWaterEscape(Vec3 away) {
        ServerLevel lv = bot.serverLevel(); BlockPos c = bot.blockPosition();
        for (int i = 0; i < 50; i++) {
            double ang = rnd.nextDouble() * Math.PI * 2, r = 5 + rnd.nextDouble() * 14;
            double dx = Math.cos(ang), dz = Math.sin(ang);
            if (dx * away.x + dz * away.z < 0.2) continue;
            BlockPos p = c.offset((int) (dx * r), rnd.nextInt(6) - 3, (int) (dz * r));
            if (lv.getFluidState(p).is(FluidTags.WATER) && lv.getFluidState(p.above()).is(FluidTags.WATER)) return p;
        }
        return null;
    }

    // ===================================================================== idle life
    private void idle(Player me) {
        if (orderIdle(me)) return;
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
    /** Player-issued standing orders, handled when no enemy needs fighting. */
    private boolean orderIdle(Player me) {
        if (order == Order.NONE || order == Order.HUNT) return false;
        if (order == Order.FOLLOW || order == Order.DIG_FOR) {
            if (orderPlayer == null || !orderPlayer.isOnline() || !me.getWorld().equals(orderPlayer.getWorld())) return false;
            Entity te = handle(orderPlayer);
            Vec3 to = te.position().subtract(bot.position());
            double d = Math.hypot(to.x, to.z);
            if (order == Order.DIG_FOR && Settings.on("block-edit") && d < 8) {
                RayTraceResult hit = orderPlayer.rayTraceBlocks(6.0, FluidCollisionMode.NEVER);
                if (hit != null && hit.getHitBlock() != null) {
                    org.bukkit.block.Block targetBlock = hit.getHitBlock();
                    BlockPos bp = new BlockPos(targetBlock.getX(), targetBlock.getY(), targetBlock.getZ());
                    Material m = targetBlock.getType();
                    if (!m.isInteractable() && !m.name().contains("BED") && m.getHardness() >= 0
                            && bot.getEyePosition().distanceToSqr(Vec3.atCenterOf(bp)) < 4.8 * 4.8) {
                        return build.mineBlock(bp);
                    }
                    if (d > 2.2) {
                        nav.clear(); lookAt(Vec3.atCenterOf(bp), 0.6f);
                        steer(new Vec3(to.x, 0, to.z).normalize(), 0.9f);
                    }
                    return true;
                }
            }
            if (d > 3.2) {
                nav.followEntity(te);
                nav.tick();
                Vec3 dir = nav.dir();
                if (dir == null) dir = new Vec3(to.x, 0, to.z).normalize();
                lookDir(dir); steer(dir, 1f); bot.setSprinting(d > 6);
                if (nav.wantJump()) bot.setJumping(true);
            } else {
                nav.clear(); lookAt(te.getEyePosition(), 0.5f); bot.setSprinting(false);
            }
            return true;
        }
        if (orderPos == null) return false;
        Vec3 here = bot.position();
        double dist = Math.hypot(orderPos.x - here.x, orderPos.z - here.z);
        if (order == Order.GUARD) {
            if (dist > 4.0) {
                nav.clear(); Vec3 dir = new Vec3(orderPos.x - here.x, 0, orderPos.z - here.z).normalize();
                lookDir(dir); steer(dir, 0.95f); bot.setSprinting(dist > 9);
                if (bot.onGround() && dist > 5 && rnd.nextFloat() < 0.04f) bot.setJumping(true);
            } else {
                nav.clear(); bot.setSprinting(false);
                wanderYaw += (rnd.nextFloat() - 0.5f) * 12f;
                turnTo(wanderYaw, -6f, 3f);
            }
            return true;
        }
        if (order == Order.ROAM_AREA) {
            if (dist > orderRadius) orderRoamPoint = null;
            if (orderRoamPoint == null || bot.position().distanceToSqr(orderRoamPoint) < 4 || t >= orderRepickAt || nav.blocked()) {
                double ang = rnd.nextDouble() * Math.PI * 2;
                double r = 2 + rnd.nextDouble() * Math.max(2, orderRadius - 2);
                orderRoamPoint = new Vec3(orderPos.x + Math.cos(ang) * r, orderPos.y, orderPos.z + Math.sin(ang) * r);
                orderRepickAt = t + 180 + rnd.nextInt(120);
                nav.clear();
            }
            Vec3 flat = new Vec3(orderRoamPoint.x - here.x, 0, orderRoamPoint.z - here.z);
            if (flat.lengthSqr() > 1) {
                nav.tick();
                Vec3 dir = nav.active() ? nav.dir() : flat.normalize();
                if (dir == null) dir = flat.normalize();
                lookDir(dir); steer(dir, 0.9f); bot.setSprinting(rnd.nextFloat() < 0.2f);
                if (nav.wantJump()) bot.setJumping(true);
            }
            return true;
        }
        return false;
    }

    private void followActivity() {
        if (act == Activity.CURIOUS && curious != null && curious.isOnline()) {
            Entity te = handle(curious);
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
    /** Hide in cover while whoever scared us is still around; carry on once they are gone or far away. */
    private void hide() {
        LivingEntity f = fearEntity(me());
        if (f == null) { wanderLeft = 0; return; }
        wanderLeft = Math.max(wanderLeft, 30);
        nav.tick();
        Vec3 dir = nav.dir();
        if (dir != null) { lookDir(dir); steer(dir, 0.9f); if (nav.wantJump()) bot.setJumping(true); return; }
        bot.setShiftKeyDown(true);
        lookAt(handle(f).getEyePosition(), 0.12f);
    }
    private void chop(Player me) {
        if (chopLog == null) { wanderLeft = 0; return; }
        ServerLevel lv = bot.serverLevel();
        if (lv.getBlockState(chopLog).isAir()) {
            collectLogs(me);                       // take the dropped logs right away (even ones stuck up in the canopy)
            chopped++;
            chopLog = chopped < 12 ? nextLog(chopLog) : null;
            if (chopLog == null) {
                if (Settings.on("crafting")) Crafter.craft(bot);
                collectLogs(me);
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
            // Break through leaves in the way first: bots should not get stuck staring at a leaf wall.
            BlockPos leaf = leafInWay(chopLog);
            if (leaf != null) {
                if (!build.mineBlock(leaf)) { chopLog = null; wanderLeft = 0; }
                return;
            }
            if (!build.mineBlock(chopLog)) { chopLog = null; wanderLeft = 0; }
        }
    }
    /** First leaf blocking the line to the log, or a leaf hugging the log (so the next log is exposed). */
    private BlockPos leafInWay(BlockPos target) {
        ServerLevel lv = bot.serverLevel();
        Vec3 from = bot.getEyePosition(), to = Vec3.atCenterOf(target);
        BlockPos nearest = null; double best = Double.MAX_VALUE;
        for (int i = 1; i <= 12; i++) {
            BlockPos p = BlockPos.containing(from.lerp(to, i / 12.0));
            if (lv.getBlockState(p).is(BlockTags.LEAVES)) {
                double dd = p.distSqr(bot.blockPosition());
                if (dd < best) { best = dd; nearest = p; }
            }
        }
        if (nearest != null) return nearest;
        BlockPos[] around = {target.above(), target.north(), target.south(), target.east(), target.west(), target.above().north(), target.above().east()};
        for (BlockPos q : around) if (lv.getBlockState(q).is(BlockTags.LEAVES)) return q;
        return null;
    }
    /** Picks up every dropped log around the bot so chopped wood actually ends up in its inventory. */
    private void collectLogs(Player me) {
        for (org.bukkit.entity.Entity e : me.getNearbyEntities(16, 16, 16)) {
            if (!(e instanceof Item it) || !it.isValid()) continue;
            ItemStack st = it.getItemStack();
            if (st == null || !Tag.LOGS.isTagged(st.getType())) continue;
            Map<Integer, ItemStack> left = me.getInventory().addItem(st.clone());
            if (left.isEmpty()) { it.remove(); continue; }
            int rem = 0;
            for (ItemStack s : left.values()) if (s != null) rem += s.getAmount();
            if (rem == 0) it.remove();
            else if (rem < st.getAmount()) { ItemStack rest = st.clone(); rest.setAmount(rem); it.setItemStack(rest); }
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
        while (lv.getBlockState(best.below()).is(BlockTags.LOGS)) best = best.below();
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
        // someone scared us (we saw violence): hide, dig in, or get away
        LivingEntity fear = disp == Disposition.HOSTILE ? null : fearEntity(me);
        if (fear != null) {
            if (Settings.on("hide")) {
                BlockPos cover = findCover(fear);
                if (cover != null && nav.goToPos(cover)) { act = Activity.HIDE; wanderLeft = 100; return; }
            }
            if (disp == Disposition.PACIFIST && Settings.on("dig-down") && Settings.on("block-edit") && t - lastDig > 300 && bot.onGround() && !bot.isInWater()) {
                startHole(me); return;
            }
            pickFleePoint(handle(fear)); act = Activity.RUN; wanderLeft = 80;
            return;
        }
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
    /** Looks for a spot nearby that the threat cannot see (behind a hill, wall, tree...). */
    private BlockPos findCover(LivingEntity threat) {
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
            if (res != null) return stand;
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

    // ===================================================================== training dummy
    /** Never moves, never attacks. Faces the nearest player, keeps the shield up and heals back up, for practising stun slams and combos. */
    private void dummyTick(Player me) {
        bot.setSprinting(false);
        Player near = null; double bd = 24 * 24;
        for (Player p : me.getWorld().getPlayers()) {
            if (p == me || Bots.isBot(p)) continue;
            double dd = p.getLocation().distanceSquared(me.getLocation());
            if (dd < bd) { bd = dd; near = p; }
        }
        if (near != null) lookAt(handle(near).getEyePosition(), 0.35f);
        if (hasShield(me)) {
            if (shieldOnCooldown(me)) { if (bot.isUsingItem()) bot.stopUsingItem(); }
            else if (!bot.isUsingItem()) bot.startUsingItem(InteractionHand.OFF_HAND);       // back up the moment the cooldown ends
        }
        if (t - hurtAt > 60 && me.getHealth() < me.getMaxHealth() && t % 10 == 0) me.setHealth(Math.min(me.getMaxHealth(), me.getHealth() + 2));
    }

    // ===================================================================== getting out of cobwebs
    /** Stuck in a cobweb? Pour a bucket of water over it (breaks the web), then scoop the water back up a moment later. */
    private boolean webEscape(Player me) {
        World w = me.getWorld();
        BlockPos feet = bot.blockPosition();
        if (scoopPos != null && t >= scoopAt) {                    // pick the water back up
            org.bukkit.block.Block sb = w.getBlockAt(scoopPos.getX(), scoopPos.getY(), scoopPos.getZ());
            ItemStack it = me.getInventory().getItem(scoopSlot);
            if (sb.getType() == Material.WATER && it != null && it.getType() == Material.BUCKET) {
                lookAt(Vec3.atCenterOf(scoopPos), 0.8f);
                Location eye = me.getEyeLocation();
                org.bukkit.util.Vector dir = sb.getLocation().add(0.5, 0.8, 0.5).toVector().subtract(eye.toVector());
                double len = dir.length();
                org.bukkit.util.RayTraceResult hit = len < 1e-4 ? null : w.rayTraceBlocks(eye, dir.normalize(), len + 0.5, org.bukkit.FluidCollisionMode.SOURCE_ONLY, true);
                boolean blocked = hit != null && hit.getHitBlock() != null && hit.getHitBlock().getType().isOccluding();
                if (!blocked && len <= 5.5) {
                    sb.setType(Material.AIR);
                    w.playSound(sb.getLocation(), Sound.ITEM_BUCKET_FILL, 1f, 1f);
                    bot.swing(InteractionHand.MAIN_HAND);
                    me.getInventory().setItem(scoopSlot, new ItemStack(Material.WATER_BUCKET));
                }
            }
            scoopPos = null;
        }
        if (webWaterCd > 0) return false;
        org.bukkit.block.Block fb = w.getBlockAt(feet.getX(), feet.getY(), feet.getZ()), hb = w.getBlockAt(feet.getX(), feet.getY() + 1, feet.getZ());
        boolean feetWeb = fb.getType() == Material.COBWEB, headWeb = hb.getType() == Material.COBWEB;
        if (!feetWeb && !headWeb) return false;
        int slot = hotbarSlot(me, Material.WATER_BUCKET);
        if (slot < 0) slot = findInInventory(me, Material.WATER_BUCKET);
        if (slot < 0) return false;
        ItemStack bucket = me.getInventory().getItem(slot);
        if (bucket == null || bucket.getType() != Material.WATER_BUCKET) return false; // never spawn water from nowhere
        org.bukkit.block.Block target = feetWeb ? fb : hb;
        Location eye = me.getEyeLocation();
        org.bukkit.util.Vector dir = target.getLocation().add(0.5, 0.5, 0.5).toVector().subtract(eye.toVector());
        double len = dir.length();
        if (len > 5.0) return false;
        org.bukkit.util.RayTraceResult hit = len < 1e-4 ? null : w.rayTraceBlocks(eye, dir.normalize(), len, org.bukkit.FluidCollisionMode.NEVER, true);
        if (hit != null && hit.getHitBlock() != null) {
            org.bukkit.block.Block hb2 = hit.getHitBlock();
            if (!(hb2.getX() == target.getX() && hb2.getY() == target.getY() && hb2.getZ() == target.getZ()) && hb2.getType() != Material.COBWEB) return false;
        }
        if (slot > 8) {
            ItemStack a = me.getInventory().getItem(UTIL), b = me.getInventory().getItem(slot);
            me.getInventory().setItem(UTIL, b); me.getInventory().setItem(slot, a);
            slot = UTIL;
        }
        me.getInventory().setHeldItemSlot(slot);
        lookAt(new Vec3(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5), 0.9f);
        target.setType(Material.WATER);
        me.getInventory().setItem(slot, new ItemStack(Material.BUCKET));
        bot.swing(InteractionHand.MAIN_HAND);
        w.playSound(target.getLocation(), Sound.ITEM_BUCKET_EMPTY, 1f, 1f);
        scoopPos = new BlockPos(target.getX(), target.getY(), target.getZ()); scoopAt = t + 25; scoopSlot = slot;
        webWaterCd = 60; restoreAt = t + 30;
        return true;
    }

    // ===================================================================== survival
    /**
     * In water: float by default, but dive when the target is below us (or when running away through water).
     * The server has no "hold shift to sink" for a client-less player, so we push the bot down ourselves and
     * sprint, because a sprinting swimmer follows the direction it is looking. Bots surface when they run low on air.
     */
    private void survival() {
        if (bot.isInWater()) {
            boolean surface = bot.getAirSupply() < 100;
            if (diveWanted && !surface) {
                bot.setJumping(false);
                Vec3 v = bot.getDeltaMovement();
                if (v.y > -0.3) bot.setDeltaMovement(v.x, v.y - 0.05, v.z);
                bot.setSprinting(true);
            } else bot.setJumping(true);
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
        if (lead) at = at.add(targetVel.scale(eye.distanceTo(at) / 1.6));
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












