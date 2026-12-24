package me.bots;
import java.util.Random;

/** Every bot rolls its own habits so no two behave alike. */
public final class Personality {
    public enum Strafe { CIRCLE, BACK_AND_FORTH, ERRATIC, STRAIGHT }
    public final Strafe strafe; public final float jumpiness, turnVar, curiosity, caution; public final double range; public final boolean potUp;

    private Personality(Random r, Skill s) {
        strafe = Strafe.values()[r.nextInt(4)];
        jumpiness = 0.3f + r.nextFloat() * 0.7f;
        turnVar = 0.8f + r.nextFloat() * 0.4f;
        curiosity = r.nextFloat();
        caution = r.nextFloat();
        potUp = r.nextBoolean();   // some bots look UP when they throw a potion, others look DOWN at their feet
        range = 2.2 + s.ordinal() * 0.2 + r.nextDouble() * 0.4;   // better players keep spacing at the edge of reach
    }
    public static Personality random(Random r, Skill s) { return new Personality(r, s); }
}
