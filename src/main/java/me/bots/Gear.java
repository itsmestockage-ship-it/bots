package me.bots;
import java.util.Random;

public enum Gear {
    NONE, LEATHER, IRON, DIAMOND, NETHERITE;
    /** Gear loosely follows skill, but with variance: sometimes a pro is under-geared, a noob well-geared. */
    public static Gear randomFor(Skill s, Random r) {
        int base = s.ordinal() + 1;
        double x = r.nextDouble();
        int shift = x < 0.2 ? -1 : x < 0.8 ? 0 : 1;
        if (x < 0.04) shift = -2;
        return values()[Math.max(0, Math.min(4, base + shift))];
    }
}
