package me.bots;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;

import java.io.File;
import java.util.*;

public final class Cmd implements CommandExecutor, TabCompleter {
    private static final List<String> SUB = List.of("gui", "spawn", "remove", "list", "set", "walk", "fight", "teach", "style");
    private static final List<String> FIELDS = List.of("skill", "gear", "kit", "disposition", "walk");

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
                    try { r.count = Integer.parseInt(t); continue; } catch (NumberFormatException ignored) {}
                    Skill s = parse(Skill.class, t); if (s != null) { r.skill = s; continue; }
                    Gear g = parse(Gear.class, t); if (g != null) { r.gear = g; continue; }
                    Kind k = parse(Kind.class, t); if (k != null) { r.kind = k; continue; }
                    Disposition d = parse(Disposition.class, t); if (d != null) { r.disp = d; continue; }
                    if (t.toLowerCase().startsWith("name:")) { r.botName = t.substring(5); continue; }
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
            case "remove" -> {
                if (a.length < 2) { snd.sendMessage("/bot remove <name|all>"); return true; }
                for (BotPlayer b : targets(a[1])) Bots.remove(b);
            }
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
                        case "kit" -> { Kind k = parse(Kind.class, val); if (k == null) return bad(snd, val); br.kind = k; Kits.give(b.getBukkitEntity(), br.kind, br.gear, br.skill); }
                        case "disposition" -> { Disposition d = parse(Disposition.class, val); if (d == null) return bad(snd, val); br.disp = d; }
                        case "walk" -> br.walk = !val.equalsIgnoreCase("off");
                        default -> { return bad(snd, field); }
                    }
                }
            }
            case "fight" -> {
                Bots.fightBots = a.length < 2 || !a[1].equalsIgnoreCase("off");
                snd.sendMessage("Bots fight each other: " + Bots.fightBots);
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
                } else if (a[1].equalsIgnoreCase("list")) {
                    snd.sendMessage("Styles: " + String.join(", ", styleNames()));
                }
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
                for (Player op : Bukkit.getOnlinePlayers()) if (!Bots.isBot(op)) out.add(op.getName());
                out.addAll(names(Skill.class)); out.addAll(names(Gear.class)); out.addAll(names(Kind.class)); out.addAll(names(Disposition.class));
            }
            case "remove", "walk", "style" -> {
                if (a.length == 2) { out.add("all"); for (BotPlayer b : Bots.BOTS.values()) if (b != null) out.add(b.botName); }
                else if (sub.equals("walk")) out.addAll(List.of("on", "off"));
                else if (sub.equals("style")) { out.add("none"); out.addAll(styleNames()); }
            }
            case "set" -> {
                if (a.length == 2) { out.add("all"); for (BotPlayer b : Bots.BOTS.values()) if (b != null) out.add(b.botName); }
                else if (a.length == 3) out.addAll(FIELDS);
                else if (a.length == 4) switch (a[2].toLowerCase()) {
                    case "skill" -> out.addAll(names(Skill.class));
                    case "gear" -> out.addAll(names(Gear.class));
                    case "kit" -> out.addAll(names(Kind.class));
                    case "disposition" -> out.addAll(names(Disposition.class));
                    case "walk" -> out.addAll(List.of("on", "off"));
                    default -> {}
                }
            }
            case "fight" -> out.addAll(List.of("on", "off"));
            case "teach" -> { if (a.length == 2) out.addAll(List.of("start", "stop", "list")); }
            default -> {}
        }
        return StringUtil.copyPartialMatches(a[a.length - 1], out, new ArrayList<>());
    }
}
