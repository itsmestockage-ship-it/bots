package me.bots;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.*;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.*;

public final class Cmd implements CommandExecutor, TabCompleter {
    private static final List<String> SUB = List.of("gui", "spawn", "masspawn", "order", "remove", "clear", "list", "set", "walk", "kit", "toggle", "fight", "debug", "pause", "inspect", "skins", "teach", "style", "camp");
    private static final List<String> FIELDS = List.of("skill", "gear", "kit", "disposition", "style", "walk");

    static <E extends Enum<E>> E parse(Class<E> c, String s) {
        for (E e : c.getEnumConstants()) if (e.name().equalsIgnoreCase(s)) return e;
        return null;
    }
    private static List<String> names(Class<? extends Enum<?>> c) {
        List<String> l = new ArrayList<>();
        for (Enum<?> e : c.getEnumConstants()) l.add(e.name().toLowerCase());
        return l;
    }
    private static List<BotPlayer> targets(String n) {
        List<BotPlayer> out = new ArrayList<>();
        if (n.equalsIgnoreCase("all")) { for (BotPlayer b : Bots.BOTS.values()) if (b != null) out.add(b); }
        else { BotPlayer b = Bots.BOTS.get(n.toLowerCase()); if (b != null) out.add(b); }
        return out;
    }
    private static List<String> botNames() { List<String> l = new ArrayList<>(); for (BotPlayer b : Bots.BOTS.values()) if (b != null) l.add(b.botName); return l; }

    @Override public boolean onCommand(CommandSender snd, Command c, String l, String[] a) {
        Player me = snd instanceof Player p ? p : null;
        if (a.length == 0 || a[0].equalsIgnoreCase("gui")) {
            if (me == null) { snd.sendMessage("Run this in game."); return true; }
            Menus.openMain(me); return true;
        }
        switch (a[0].toLowerCase()) {
            case "spawn" -> {
                if (me == null) return true;
                Bots.SpawnReq r = new Bots.SpawnReq();
                for (int i = 1; i < a.length; i++) {
                    String t = a[i];
                    if (t.equalsIgnoreCase("random")) continue;
                    if (t.toLowerCase().startsWith("skin:")) { r.skin = t.substring(5); continue; }
                    if (t.toLowerCase().startsWith("name:")) { r.botName = t.substring(5); continue; }
                    if (t.toLowerCase().startsWith("kit:")) {
                        String kn = KitStore.clean(t.substring(4));
                        if (KitStore.get(kn) == null) { snd.sendMessage("No kit named '" + kn + "'. Try /bot kit list"); return true; }
                        r.kitName = kn; continue;
                    }
                    try { r.count = Integer.parseInt(t); continue; } catch (NumberFormatException ignored) {}
                    Skill s = parse(Skill.class, t); if (s != null) { r.skill = s; continue; }
                    Gear g = parse(Gear.class, t); if (g != null) { r.gear = g; continue; }
                    Kind k = parse(Kind.class, t); if (k != null) { r.kind = k; continue; }
                    Disposition d = parse(Disposition.class, t); if (d != null) { r.disp = d; continue; }
                    CombatStyle cs = parse(CombatStyle.class, t); if (cs != null) { r.style = cs; continue; }
                    if (t.matches("[A-Za-z0-9_]{3,16}")) {   // a player name: spawn a bot that looks like them
                        r.skin = t;
                        if (Bukkit.getPlayerExact(t) != null) { r.cloneFrom = t; r.botName = (t.length() > 11 ? t.substring(0, 11) : t) + "_bot"; }
                        else r.botName = t;
                        continue;
                    }
                    snd.sendMessage("Unknown option: " + t);
                }
                Bots.spawn(spawnPoint(me), r);
                snd.sendMessage("Spawning " + r.count + " bot(s)...");
            }
            case "masspawn" -> {
                if (me == null) return true;
                int count = a.length > 1 ? parseInt(a[1], 10) : 10;
                Disposition disp = a.length > 2 ? parse(Disposition.class, a[2]) : null;
                String kitName = null;
                CombatStyle style = null;
                for (int i = 2; i < a.length; i++) {
                    if (a[i].toLowerCase().startsWith("kit:")) {
                        String kn = KitStore.clean(a[i].substring(4));
                        if (KitStore.get(kn) != null) kitName = kn;
                    }
                    CombatStyle cs = parse(CombatStyle.class, a[i]);
                    if (cs != null) style = cs;
                }
                massSpawn(me, count, disp, kitName, style);
                snd.sendMessage("Spawning " + Math.max(1, Math.min(50, count)) + " bots in formation...");
            }
            case "order" -> {
                if (a.length < 3) { snd.sendMessage("/bot order <name|all> <guard|roam|hunt|follow|dig|clear> [args]"); return true; }
                String cmd = a[2].toLowerCase();
                for (BotPlayer b : targets(a[1])) {
                    BotBrain br = b.brain;
                    switch (cmd) {
                        case "clear", "none", "stop" -> br.clearOrder();
                        case "guard" -> {
                            Location anchor = me != null ? me.getLocation() : b.getBukkitEntity().getLocation();
                            if (me != null) {
                                org.bukkit.block.Block tb = me.getTargetBlock(null, 20);
                                if (tb != null && tb.getType().isSolid()) anchor = tb.getLocation().add(0.5, 1, 0.5);
                            }
                            br.setOrder(BotBrain.Order.GUARD, anchor, null, null, null, a.length > 3 ? parseInt(a[3], 12) : 12);
                        }
                        case "roam" -> {
                            int radius = a.length > 3 ? parseInt(a[3], 20) : 20;
                            Location anchor = me != null ? me.getLocation() : b.getBukkitEntity().getLocation();
                            if (me != null && a.length > 5) try {
                                anchor = new Location(me.getWorld(), Double.parseDouble(a[4]), anchor.getY(), Double.parseDouble(a[5]));
                            } catch (NumberFormatException ignored) {}
                            br.setOrder(BotBrain.Order.ROAM_AREA, anchor, null, null, null, radius);
                        }
                        case "hunt" -> {
                            if (a.length < 4) { snd.sendMessage("/bot order <name|all> hunt <player|bot>"); return true; }
                            Player tp = Bukkit.getPlayerExact(a[3]);
                            BotPlayer tb = Bots.BOTS.get(a[3].toLowerCase());
                            LivingEntity le = tp != null ? tp : tb != null ? tb.getBukkitEntity() : null;
                            if (le == null) { snd.sendMessage("No such player or bot: " + a[3]); return true; }
                            br.setOrder(BotBrain.Order.HUNT, null, le.getUniqueId(), le.getName(), null, 0);
                        }
                        case "follow", "dig" -> {
                            Player follow = me;
                            if (a.length > 3) { Player other = Bukkit.getPlayerExact(a[3]); if (other != null) follow = other; }
                            if (follow == null) { snd.sendMessage("Specify a player to " + cmd + "."); return true; }
                            br.setOrder(cmd.equals("dig") ? BotBrain.Order.DIG_FOR : BotBrain.Order.FOLLOW, null, null, null, follow, 0);
                        }
                        default -> { snd.sendMessage("Unknown order: " + cmd); return true; }
                    }
                }
                snd.sendMessage("Order updated: " + cmd);
            }
            case "remove" -> {
                if (a.length < 2) { snd.sendMessage("/bot remove <name|all>"); return true; }
                for (BotPlayer b : targets(a[1])) Bots.remove(b);
            }
            case "clear" -> { for (BotPlayer b : targets("all")) Bots.remove(b); snd.sendMessage("Removed all bots."); }
            case "list" -> {
                StringBuilder sb = new StringBuilder("Bots: ");
                for (BotPlayer b : Bots.BOTS.values()) if (b != null)
                    sb.append(b.botName).append(" [").append(b.brain.skill).append("/").append(b.brain.gear).append("/").append(b.brain.kind).append("/").append(b.brain.disp).append("] ");
                snd.sendMessage(sb.toString());
            }
            case "set", "walk" -> {
                boolean walkCmd = a[0].equalsIgnoreCase("walk");
                if (!walkCmd && a.length < 4) { snd.sendMessage("/bot set <name|all> <skill|gear|kit|disposition|walk> <value>"); return true; }
                if (walkCmd && a.length < 2) { snd.sendMessage("/bot walk <name|all> [on|off]"); return true; }
                String field = walkCmd ? "walk" : a[2].toLowerCase();
                String val = walkCmd ? (a.length > 2 ? a[2] : "on") : a[3];
                for (BotPlayer b : targets(a[1])) {
                    BotBrain br = b.brain;
                    switch (field) {
                        case "skill" -> { Skill s = parse(Skill.class, val); if (s == null) return bad(snd, val); br.skill = s; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                        case "gear" -> { Gear g = parse(Gear.class, val); if (g == null) return bad(snd, val); br.gear = g; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                        case "kit" -> {
                            Kind k = parse(Kind.class, val);
                            if (k != null) { br.kind = k; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                            else if (KitStore.get(val) != null) Bots.equip(b, KitStore.clean(val));
                            else return bad(snd, val);
                        }
                        case "disposition" -> { Disposition d = parse(Disposition.class, val); if (d == null) return bad(snd, val); br.disp = d; }
                        case "style" -> {
                            CombatStyle cs = parse(CombatStyle.class, val); if (cs == null) return bad(snd, val);
                            br.combatStyle = cs;
                            Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill, cs);
                            if (cs.usesElytra()) Kits.giveElytraGear(b.getBukkitEntity(), Settings.on("elytras"));
                            if (cs.isTrapper()) Traps.plantInitial(b);
                        }
                        case "walk" -> br.walk = !val.equalsIgnoreCase("off");
                        default -> { return bad(snd, field); }
                    }
                }
            }
            case "kit" -> {
                if (a.length < 2) { snd.sendMessage("/bot kit <list|save|delete|give> ..."); return true; }
                switch (a[1].toLowerCase()) {
                    case "list" -> snd.sendMessage("Kits: " + String.join(", ", KitStore.names()));
                    case "save" -> {
                        if (me == null || a.length < 3) { snd.sendMessage("/bot kit save <name>  (saves your current inventory)"); return true; }
                        snd.sendMessage(KitStore.save(a[2], me) ? "Saved kit '" + KitStore.clean(a[2]) + "'." : "Could not save (invalid name or built-in kit).");
                    }
                    case "delete" -> {
                        if (a.length < 3) return true;
                        snd.sendMessage(KitStore.delete(a[2]) ? "Deleted." : "Could not delete (built-in or not found).");
                    }
                    case "give" -> {
                        if (a.length < 3) { snd.sendMessage("/bot kit give <kit> [me|all|botname]"); return true; }
                        Map<Integer, org.bukkit.inventory.ItemStack> kit = KitStore.get(a[2]);
                        if (kit == null) { snd.sendMessage("No such kit."); return true; }
                        String who = a.length > 3 ? a[3] : "me";
                        if (who.equalsIgnoreCase("me")) { if (me != null) { KitStore.apply(me, kit); snd.sendMessage("Equipped."); } }
                        else for (BotPlayer b : targets(who)) Bots.equip(b, KitStore.clean(a[2]));
                    }
                    default -> snd.sendMessage("/bot kit <list|save|delete|give> ...");
                }
            }
            case "toggle" -> {
                if (a.length < 2 || !Settings.ALL.containsKey(a[1].toLowerCase())) { snd.sendMessage("Settings: " + String.join(", ", Settings.ALL.keySet())); return true; }
                boolean v = Settings.toggle(a[1].toLowerCase());
                snd.sendMessage(Settings.ALL.get(a[1].toLowerCase()).name + ": " + (v ? "ON" : "OFF"));
            }
            case "fight" -> { Settings.ALL.get("fight-bots").value = a.length < 2 || !a[1].equalsIgnoreCase("off"); snd.sendMessage("Bots fight each other: " + Settings.on("fight-bots")); }
            case "inspect" -> {
                List<BotPlayer> list = targets(a.length > 1 ? a[1] : "all");
                if (list.isEmpty()) snd.sendMessage("No bots to inspect.");
                for (BotPlayer b : list) snd.sendMessage(Bots.inspect(b));
            }
            case "skins" -> snd.sendMessage(SkinPool.stats());
            case "debug" -> snd.sendMessage("Combat debug: " + (Settings.toggle("debug") ? "ON" : "OFF"));
            case "pause" -> snd.sendMessage("Bots paused: " + (Settings.toggle("paused") ? "YES" : "NO"));
            case "camp" -> {
                if (me == null) return true;
                Bandits.Camp camp = Bandits.generate(me);
                snd.sendMessage(camp == null ? "Could not build a bandit camp nearby (no flat space, or the camp limit was reached)." : "A bandit camp was built nearby.");
            }
            case "teach" -> {
                if (me == null || a.length < 2) return true;
                if (a[1].equalsIgnoreCase("start") && a.length > 2) {
                    Recorder r = new Recorder(me, a[2]); Bots.RECORDERS.put(me.getUniqueId(), r); r.start();
                    snd.sendMessage("Recording. Fight a bot or friend normally, then /bot teach stop.");
                } else if (a[1].equalsIgnoreCase("stop")) {
                    Recorder r = Bots.RECORDERS.remove(me.getUniqueId()); if (r == null) return true; r.stop();
                    try { r.style.save(new File(Bots.I.styleDir, r.name + ".json")); snd.sendMessage("Saved style '" + r.name + "' (" + r.style.samples.size() + " ticks). Use /bot style all " + r.name); }
                    catch (Exception ex) { snd.sendMessage("Save failed: " + ex.getMessage()); }
                } else if (a[1].equalsIgnoreCase("list")) snd.sendMessage("Styles: " + String.join(", ", styleNames()));
            }
            case "style" -> {
                if (a.length < 3) { snd.sendMessage("/bot style <name|all> <style|none>"); return true; }
                for (BotPlayer b : targets(a[1])) {
                    if (a[2].equalsIgnoreCase("none")) b.brain.style = null;
                    else try { b.brain.style = Style.load(new File(Bots.I.styleDir, a[2] + ".json")); } catch (Exception ex) { snd.sendMessage("No such style."); return true; }
                }
            }
            default -> snd.sendMessage("Unknown subcommand. Try /bot gui");
        }
        return true;
    }
    private boolean bad(CommandSender s, String v) { s.sendMessage("Invalid value: " + v); return true; }
    private static int parseInt(String s, int def) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; } }
    /** Spawns a formation of bots in rows of five ahead of the player, for mass spawning. */
    static void massSpawn(Player p, int count, Disposition disp, String kitName, CombatStyle style) {
        count = Math.max(1, Math.min(50, count));
        Location center = spawnPoint(p);
        Vector fwd = p.getLocation().getDirection().setY(0).normalize();
        if (fwd.lengthSquared() < 1e-4) fwd = new Vector(0, 0, 1);
        Vector right = new Vector(-fwd.getZ(), 0, fwd.getX());
        for (int i = 0; i < count; i++) {
            int row = i / 5, col = (i % 5) - 2;
            Location loc = center.clone().add(right.clone().multiply(col * 1.5)).add(fwd.clone().multiply(row * 1.5));
            Bots.SpawnReq r = new Bots.SpawnReq();
            r.disp = disp; r.kitName = kitName; r.style = style;
            Bots.spawn(loc, r);
        }
    }
    static Location spawnPoint(Player me) {
        Location base = me.getLocation().add(me.getLocation().getDirection().setY(0).normalize().multiply(4));
        return base.getBlock().isPassable() && base.clone().add(0, 1, 0).getBlock().isPassable() ? base : me.getLocation();
    }
    private static List<String> styleNames() {
        String[] f = Bots.I.styleDir.list();
        List<String> out = new ArrayList<>();
        if (f != null) for (String s : f) out.add(s.replace(".json", ""));
        return out;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        List<String> out = new ArrayList<>();
        String sub = a.length > 0 ? a[0].toLowerCase() : "";
        if (a.length == 1) out.addAll(SUB);
        else switch (sub) {
            case "spawn" -> {
                out.addAll(List.of("1", "2", "3", "5", "10", "random", "skin:", "name:"));
                for (String k : KitStore.names()) out.add("kit:" + k);
                for (Player op : Bukkit.getOnlinePlayers()) if (!Bots.isBot(op)) out.add(op.getName());
                out.addAll(names(Skill.class)); out.addAll(names(Gear.class)); out.addAll(names(Kind.class));
                out.addAll(names(Disposition.class)); out.addAll(names(CombatStyle.class));
            }
            case "masspawn" -> {
                if (a.length == 2) out.addAll(List.of("5", "10", "20", "35", "50"));
                else if (a.length == 3) out.addAll(names(Disposition.class));
                else { for (String k : KitStore.names()) out.add("kit:" + k); out.addAll(names(CombatStyle.class)); }
            }
            case "order" -> {
                if (a.length == 2) { out.add("all"); out.addAll(botNames()); }
                else if (a.length == 3) out.addAll(List.of("guard", "roam", "hunt", "follow", "dig", "clear"));
                else if (a.length == 4 && !a[2].equalsIgnoreCase("guard") && !a[2].equalsIgnoreCase("roam") && !a[2].equalsIgnoreCase("clear")) {
                    for (Player op : Bukkit.getOnlinePlayers()) out.add(op.getName());
                }
            }
            case "remove", "walk", "style", "inspect" -> {
                if (a.length == 2) { out.add("all"); out.addAll(botNames()); }
                else if (sub.equals("walk")) out.addAll(List.of("on", "off"));
                else if (sub.equals("style")) { out.add("none"); out.addAll(styleNames()); }
            }
            case "set" -> {
                if (a.length == 2) { out.add("all"); out.addAll(botNames()); }
                else if (a.length == 3) out.addAll(FIELDS);
                else if (a.length == 4) switch (a[2].toLowerCase()) {
                    case "skill" -> out.addAll(names(Skill.class));
                    case "gear" -> out.addAll(names(Gear.class));
                    case "kit" -> { out.addAll(names(Kind.class)); out.addAll(KitStore.names()); }
                    case "disposition" -> out.addAll(names(Disposition.class));
                    case "style" -> out.addAll(names(CombatStyle.class));
                    case "walk" -> out.addAll(List.of("on", "off"));
                    default -> {}
                }
            }
            case "kit" -> {
                if (a.length == 2) out.addAll(List.of("list", "save", "delete", "give"));
                else if (a.length == 3 && (a[1].equalsIgnoreCase("give") || a[1].equalsIgnoreCase("delete"))) out.addAll(KitStore.names());
                else if (a.length == 4 && a[1].equalsIgnoreCase("give")) { out.add("me"); out.add("all"); out.addAll(botNames()); }
            }
            case "toggle" -> { if (a.length == 2) out.addAll(Settings.ALL.keySet()); }
            case "fight" -> out.addAll(List.of("on", "off"));
            case "teach" -> { if (a.length == 2) out.addAll(List.of("start", "stop", "list")); }
            default -> {}
        }
        return StringUtil.copyPartialMatches(a[a.length - 1], out, new ArrayList<>());
    }
}
