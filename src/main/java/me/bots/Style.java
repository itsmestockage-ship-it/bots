package me.bots;

import com.google.gson.Gson;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** A taught PvP style: per-tick input samples recorded from a real player. */
public final class Style {
    public record Sample(float d, byte f, byte s, boolean j, boolean sp, boolean sn, boolean sw, boolean bl) {}

    public String name;
    public List<Sample> samples = new ArrayList<>();
    private static final Gson GSON = new Gson();

    /** Picks a start index of a clip whose spacing matches the current distance. */
    public int pick(double dist, Random r) {
        List<Integer> near = new ArrayList<>();
        int best = 0; double bd = 1e9;
        for (int i = 0; i < samples.size(); i++) {
            double diff = Math.abs(samples.get(i).d() - dist);
            if (diff < 0.7) near.add(i);
            if (diff < bd) { bd = diff; best = i; }
        }
        return near.isEmpty() ? best : near.get(r.nextInt(near.size()));
    }

    public void save(File f) throws IOException {
        f.getParentFile().mkdirs();
        Files.writeString(f.toPath(), GSON.toJson(this));
    }

    public static Style load(File f) throws IOException {
        return GSON.fromJson(Files.readString(f.toPath()), Style.class);
    }
}
