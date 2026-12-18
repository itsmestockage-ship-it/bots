package me.bots;

public enum Difficulty {
    //        react miss  aimErr turn  block crit  reach gate  wtap   pearls pressure
    EASY  (7,  0.30, 7.0f, 14f, 0.15, 0.15, 3.0, 0.75, false, false, false),
    NORMAL(4,  0.12, 3.5f, 26f, 0.40, 0.50, 3.0, 0.92, false, false, true),
    HARD  (1,  0.03, 1.2f, 55f, 0.85, 0.85, 3.0, 0.98, true,  true,  true);

    public final int reaction; public final double miss; public final float aimErr, turn;
    public final double block, crit, reach, gate; public final boolean wtap, pearls, pressure;

    Difficulty(int reaction, double miss, float aimErr, float turn, double block, double crit,
               double reach, double gate, boolean wtap, boolean pearls, boolean pressure) {
        this.reaction = reaction; this.miss = miss; this.aimErr = aimErr; this.turn = turn;
        this.block = block; this.crit = crit; this.reach = reach; this.gate = gate;
        this.wtap = wtap; this.pearls = pearls; this.pressure = pressure;
    }
}
