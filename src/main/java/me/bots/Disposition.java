package me.bots;
import java.util.Random;

public enum Disposition {
    HOSTILE, NEUTRAL, PACIFIST;
    public static Disposition random(Random r) { double x = r.nextDouble(); return x < .5 ? HOSTILE : x < .8 ? NEUTRAL : PACIFIST; }
}
