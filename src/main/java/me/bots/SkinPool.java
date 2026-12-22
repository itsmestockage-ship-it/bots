package me.bots;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

/** Looks skins up by username straight from Mojang (works even on offline-mode servers) and caches them. */
public final class SkinPool {
    private static final Map<String, List<ProfileProperty>> CACHE = new HashMap<>();

    public static void get(String name, Consumer<List<ProfileProperty>> cb) {
        List<ProfileProperty> hit = CACHE.get(name.toLowerCase());
        if (hit != null) { cb.accept(hit); return; }
        Bukkit.getScheduler().runTaskAsynchronously(Bots.I, () -> {
            List<ProfileProperty> props = fetch(name);
            if (props.isEmpty()) {
                try {   // fallback: let Paper try
                    PlayerProfile pp = Bukkit.createProfile(name);
                    PlayerProfile done = pp.update().get(8, java.util.concurrent.TimeUnit.SECONDS);
                    props = new ArrayList<>(done.getProperties());
                } catch (Exception ignored) {}
            }
            final List<ProfileProperty> result = props;
            if (result.isEmpty()) Bots.I.getLogger().warning("Could not fetch a skin for '" + name + "' (no internet, or that username does not exist). The bot will use a default skin.");
            else CACHE.put(name.toLowerCase(), result);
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
