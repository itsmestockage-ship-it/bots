package me.bots;
import java.util.Random;

public enum Skill {
    //     react miss  aimErr turn ease crit  wtap   block pearls blunder
    NOOB   (9, 0.30, 9f,  14f, 0.28f, 0.15, false, 0.10, false, 0.20),
    AVERAGE(5, 0.14, 4f,  26f, 0.40f, 0.50, false, 0.35, false, 0.10),
    GOOD   (3, 0.06, 2f,  42f, 0.55f, 0.75, true,  0.65, true,  0.04),
    PRO    (1, 0.02, 0.8f,62f, 0.75f, 0.92, true,  0.90, true,  0.01);

    public final int reaction; public final double miss; public final float aimErr, turn, ease;
    public final double crit, block, blunder; public final boolean wtap, pearls;

    Skill(int reaction, double miss, float aimErr, float turn, float ease, double crit, boolean wtap,
          double block, boolean pearls, double blunder) {
        this.reaction = reaction; this.miss = miss; this.aimErr = aimErr; this.turn = turn; this.ease = ease;
        this.crit = crit; this.wtap = wtap; this.block = block; this.pearls = pearls; this.blunder = blunder;
    }
    public static Skill random(Random r) { double x = r.nextDouble(); return x < .30 ? NOOB : x < .65 ? AVERAGE : x < .90 ? GOOD : PRO; }
}
