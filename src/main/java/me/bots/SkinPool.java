package me.bots;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;

import java.util.*;
import java.util.function.Consumer;

/** Looks skins up by username (Paper fetches them from Mojang) and caches them. */
public final class SkinPool {
    private static final Map<String, List<ProfileProperty>> CACHE = new HashMap<>();

    public static void get(String name, Consumer<List<ProfileProperty>> cb) {
        List<ProfileProperty> hit = CACHE.get(name.toLowerCase());
        if (hit != null) { cb.accept(hit); return; }
        PlayerProfile prof = Bukkit.createProfile(name);
        prof.update().whenComplete((res, ex) -> Bukkit.getScheduler().runTask(Bots.I, () -> {
            List<ProfileProperty> props = (ex == null && res != null) ? new ArrayList<>(res.getProperties()) : new ArrayList<>();
            if (!props.isEmpty()) CACHE.put(name.toLowerCase(), props);
            cb.accept(props);
        }));
    }
}
