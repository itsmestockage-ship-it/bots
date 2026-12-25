package me.bots;

import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Skins come straight from Mojang (works on offline-mode servers).
 *  - Downloaded skins are cached in memory AND on disk (skin-cache.json), so restarts keep all the variety.
 *  - A slow background task downloads the whole pool a few skins at a time, so there is always plenty to pick from.
 *  - Mojang rate limits are NOT treated as "this name is invalid": a temporary failure just reuses a skin we already have.
 *  - Random skins use a shuffled bag: no repeats until every name has been used.
 * Extra names: config.yml "skins:", plugins/Bots/skins.txt (one name per line), and players who joined your server.
 */
public final class SkinPool {
    private static final Map<String, List<ProfileProperty>> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> BAD = ConcurrentHashMap.newKeySet();
    private static final List<String> BAG = new ArrayList<>();
    private static final ExecutorService NET = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "Bots-skins"); t.setDaemon(true); return t; });
    private static volatile long coolUntil = 0;
    private static final Gson GSON = new Gson();
    private static final Random RND = new Random();

    private static final class R { List<ProfileProperty> props = new ArrayList<>(); boolean permanent, transientFail; }

    // ------------------------------------------------------------ lifecycle
    public static void init() {
        File txt = new File(Bots.I.getDataFolder(), "skins.txt");
        try {
            if (!txt.exists()) Files.writeString(txt.toPath(), "# Add Minecraft usernames here, one per line. Bots will use their skins.\n");
        } catch (Exception ignored) {}
        loadDisk();
        if (Bots.I.getConfig().getBoolean("skins-prefetch", true))
            Bukkit.getScheduler().runTaskTimerAsynchronously(Bots.I, SkinPool::prefetchOne, 200L, 240L);   // one new skin every 12 seconds
    }
    public static void shutdown() { NET.shutdown(); }

    private static File diskFile() { return new File(Bots.I.getDataFolder(), "skin-cache.json"); }
    private static void loadDisk() {
        try {
            File f = diskFile();
            if (!f.exists()) return;
            Map<String, List<String[]>> m = GSON.fromJson(Files.readString(f.toPath()), new TypeToken<Map<String, List<String[]>>>() {}.getType());
            if (m == null) return;
            for (Map.Entry<String, List<String[]>> e : m.entrySet()) {
                List<ProfileProperty> l = new ArrayList<>();
                for (String[] a : e.getValue()) if (a.length >= 2) l.add(new ProfileProperty(a[0], a[1], a.length > 2 ? a[2] : null));
                if (!l.isEmpty()) CACHE.put(e.getKey(), l);
            }
        } catch (Exception ex) { Bots.I.getLogger().warning("Could not read skin-cache.json: " + ex.getMessage()); }
    }
    private static void saveDiskAsync() {
        final Map<String, List<String[]>> snap = new HashMap<>();
        for (Map.Entry<String, List<ProfileProperty>> e : CACHE.entrySet()) {
            List<String[]> l = new ArrayList<>();
            for (ProfileProperty p : e.getValue()) l.add(new String[]{p.getName(), p.getValue(), p.getSignature()});
            snap.put(e.getKey(), l);
        }
        try { NET.execute(() -> { try { Files.writeString(diskFile().toPath(), GSON.toJson(snap)); } catch (Exception ignored) {} }); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ the pool
    private static synchronized List<String> poolNames() {
        Set<String> pool = new LinkedHashSet<>(Bots.skinNames);
        File txt = new File(Bots.I.getDataFolder(), "skins.txt");
        if (txt.exists()) try {
            for (String line : Files.readAllLines(txt.toPath())) { line = line.trim(); if (!line.isEmpty() && !line.startsWith("#")) pool.add(line); }
        } catch (Exception ignored) {}
        if (Bots.I.getConfig().getBoolean("skins-from-server-players", true))
            for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
                String n = op.getName();
                if (n != null && !Bots.BOTS.containsKey(n.toLowerCase())) pool.add(n);
            }
        pool.removeIf(n -> BAD.contains(n.toLowerCase()));
        return new ArrayList<>(pool);
    }
    private static synchronized String nextName() {
        if (BAG.isEmpty()) { BAG.addAll(poolNames()); Collections.shuffle(BAG); }
        return BAG.isEmpty() ? null : BAG.remove(BAG.size() - 1);
    }
    public static String stats() {
        return "Skin pool: " + poolNames().size() + " usable names, " + CACHE.size() + " skins downloaded, " + BAD.size()
                + " names rejected by Mojang (do not exist). Add names in plugins/Bots/skins.txt.";
    }
    private static void prefetchOne() {
        if (System.currentTimeMillis() < coolUntil) return;
        for (String n : poolNames()) if (!CACHE.containsKey(n.toLowerCase())) { fetchNet(n, r -> {}); return; }
    }

    // ------------------------------------------------------------ public API
    /** A random skin: a downloaded one if we are rate-limited or offline. */
    public static void random(Consumer<List<ProfileProperty>> cb) { tryRandom(cb, 8); }
    private static void tryRandom(Consumer<List<ProfileProperty>> cb, int tries) {
        String n = nextName();
        if (n == null) { cb.accept(randomCached()); return; }
        fetchNet(n, r -> {
            if (!r.props.isEmpty()) cb.accept(r.props);
            else if (r.transientFail || tries <= 0) cb.accept(randomCached());
            else tryRandom(cb, tries - 1);
        });
    }
    /** A specific player's skin. */
    public static void get(String name, Consumer<List<ProfileProperty>> cb) {
        fetchNet(name, r -> {
            if (r.props.isEmpty()) Bots.I.getLogger().warning("Could not fetch a skin for '" + name + "' (" + (r.transientFail ? "Mojang is rate-limiting or you are offline" : "that username does not exist") + "). Using a default skin.");
            cb.accept(r.props);
        });
    }
    private static List<ProfileProperty> randomCached() {
        if (CACHE.isEmpty()) {
            Bots.I.getLogger().warning("No skins downloaded yet (offline, or Mojang is rate-limiting). The bot will use a default skin.");
            return new ArrayList<>();
        }
        List<List<ProfileProperty>> all = new ArrayList<>(CACHE.values());
        return all.get(RND.nextInt(all.size()));
    }

    // ------------------------------------------------------------ networking
    private static void fetchNet(String name, Consumer<R> done) {
        String key = name.toLowerCase();
        List<ProfileProperty> hit = CACHE.get(key);
        if (hit != null) { R r = new R(); r.props = hit; done.accept(r); return; }
        NET.execute(() -> {
            R r;
            if (System.currentTimeMillis() < coolUntil) { r = new R(); r.transientFail = true; }
            else {
                try { Thread.sleep(250); } catch (InterruptedException ignored) {}
                r = fetch(name);
                if (r.transientFail) coolUntil = System.currentTimeMillis() + 30_000;
                if (!r.props.isEmpty()) { CACHE.put(key, r.props); saveDiskAsync(); }
                else if (r.permanent) BAD.add(key);
            }
            final R fr = r;
            Bukkit.getScheduler().runTask(Bots.I, () -> done.accept(fr));
        });
    }
    private static R fetch(String name) {
        R out = new R();
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
            HttpResponse<String> r1 = c.send(HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/" + name))
                    .timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
            int sc = r1.statusCode();
            if (sc == 404 || sc == 204) { out.permanent = true; return out; }
            if (sc != 200) { out.transientFail = true; return out; }
            String id = JsonParser.parseString(r1.body()).getAsJsonObject().get("id").getAsString();
            HttpResponse<String> r2 = c.send(HttpRequest.newBuilder(URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false"))
                    .timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
            sc = r2.statusCode();
            if (sc == 204 || sc == 404) { out.permanent = true; return out; }
            if (sc != 200) { out.transientFail = true; return out; }
            JsonArray arr = JsonParser.parseString(r2.body()).getAsJsonObject().getAsJsonArray("properties");
            for (JsonElement e : arr) {
                var o = e.getAsJsonObject();
                String sig = o.has("signature") && !o.get("signature").isJsonNull() ? o.get("signature").getAsString() : null;
                out.props.add(new ProfileProperty(o.get("name").getAsString(), o.get("value").getAsString(), sig));
            }
            if (out.props.isEmpty()) out.permanent = true;
        } catch (Exception e) { out.transientFail = true; }
        return out;
    }
}
