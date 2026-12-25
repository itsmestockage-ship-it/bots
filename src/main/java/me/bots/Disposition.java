package me.bots;
import java.util.Random;

public enum Disposition {
    HOSTILE, NEUTRAL, PACIFIST,
    /** A training dummy: never moves or fights, faces you, keeps its shield up, heals back up. For practising stun slams and combos. */
    DUMMY;
    public static Disposition random(Random r) { double x = r.nextDouble(); return x < .5 ? HOSTILE : x < .8 ? NEUTRAL : PACIFIST; }
}
