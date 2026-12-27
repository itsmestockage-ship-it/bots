package me.bots;
import java.util.Random;

public enum Gear {
    NONE, LEATHER, IRON, DIAMOND, NETHERITE;
    /** Gear loosely follows skill, but with variance. Rare tiers stay rare. */
    public static Gear randomFor(Skill s, Random r) {
        double x = r.nextDouble();
        return switch (s) {
            case NOOB -> x < 0.55 ? NONE : x < 0.90 ? LEATHER : x < 0.985 ? IRON : DIAMOND;
            case AVERAGE -> x < 0.15 ? NONE : x < 0.55 ? LEATHER : x < 0.90 ? IRON : x < 0.99 ? DIAMOND : NETHERITE;
            case GOOD -> x < 0.05 ? LEATHER : x < 0.35 ? IRON : x < 0.80 ? DIAMOND : x < 0.97 ? NETHERITE : NETHERITE;
            case PRO -> x < 0.10 ? IRON : x < 0.55 ? DIAMOND : NETHERITE;
        };
    }
}
