package me.bots;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

/**
 * Skins come straight from Mojang (works on offline-mode servers) and are cached.
 * Random skins use a shuffled "bag" so the same skin is not rolled twice until every name was used.
 * Names that fail (typo, account does not exist) are skipped and another one is tried automatically.
 */
public final class SkinPool {
    private static final Map<String, List<ProfileProperty>> CACHE = new HashMap<>();
    private static final Set<String> BAD = new HashSet<>();
    private static final List<String> BAG = new ArrayList<>();

    private static synchronized String nextName() {
        if (BAG.isEmpty()) {
            Set<String> pool = new LinkedHashSet<>(Bots.skinNames);
            if (Bots.I.getConfig().getBoolean("skins-from-server-players", true))
                for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
                    String n = op.getName();
                    if (n != null && !Bots.BOTS.containsKey(n.toLowerCase())) pool.add(n);
                }
            for (String n : pool) if (!BAD.contains(n.toLowerCase())) BAG.add(n);
            Collections.shuffle(BAG);
        }
        return BAG.isEmpty() ? null : BAG.remove(BAG.size() - 1);
    }

    /** A random skin from the pool. */
    public static void random(Consumer<List<ProfileProperty>> cb) { tryRandom(cb, 8); }
    private static void tryRandom(Consumer<List<ProfileProperty>> cb, int tries) {
        String n = nextName();
        if (n == null) { cb.accept(new ArrayList<>()); return; }
        fetchCached(n, props -> {
            if (props.isEmpty() && tries > 0) tryRandom(cb, tries - 1);
            else {
                if (props.isEmpty()) Bots.I.getLogger().warning("Could not fetch any skin (no internet access?). Bots will use a default skin.");
                cb.accept(props);
            }
        });
    }

    /** A specific player's skin. */
    public static void get(String name, Consumer<List<ProfileProperty>> cb) {
        fetchCached(name, props -> {
            if (props.isEmpty()) Bots.I.getLogger().warning("Could not fetch a skin for '" + name + "' (no internet, or that username does not exist). Using a default skin.");
            cb.accept(props);
        });
    }

    private static void fetchCached(String name, Consumer<List<ProfileProperty>> cb) {
        List<ProfileProperty> hit = CACHE.get(name.toLowerCase());
        if (hit != null) { cb.accept(hit); return; }
        Bukkit.getScheduler().runTaskAsynchronously(Bots.I, () -> {
            List<ProfileProperty> props = fetch(name);
            if (props.isEmpty()) {
                try {
                    PlayerProfile done = Bukkit.createProfile(name).update().get(8, java.util.concurrent.TimeUnit.SECONDS);
                    props = new ArrayList<>(done.getProperties());
                } catch (Exception ignored) {}
            }
            final List<ProfileProperty> result = props;
            synchronized (SkinPool.class) { if (result.isEmpty()) BAD.add(name.toLowerCase()); else CACHE.put(name.toLowerCase(), result); }
            Bukkit.getScheduler().runTask(Bots.I, () -> cb.accept(result));
        });
    }

    private static List<ProfileProperty> fetch(String name) {
        List<ProfileProperty> out = new ArrayList<>();
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
            HttpResponse<String> r1 = c.send(HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/" + name))
                    .timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
            if (r1.statusCode() != 200) return out;
            String id = JsonParser.parseString(r1.body()).getAsJsonObject().get("id").getAsString();
            HttpResponse<String> r2 = c.send(HttpRequest.newBuilder(URI.create("https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false"))
                    .timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofString());
            if (r2.statusCode() != 200) return out;
            JsonArray arr = JsonParser.parseString(r2.body()).getAsJsonObject().getAsJsonArray("properties");
            for (JsonElement e : arr) {
                var o = e.getAsJsonObject();
                String sig = o.has("signature") && !o.get("signature").isJsonNull() ? o.get("signature").getAsString() : null;
                out.add(new ProfileProperty(o.get("name").getAsString(), o.get("value").getAsString(), sig));
            }
        } catch (Exception ignored) {}
        return out;
    }
}
