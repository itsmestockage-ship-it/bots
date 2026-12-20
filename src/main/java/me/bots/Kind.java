package me.bots;
import java.util.Random;

public enum Kind {
    SWORD, AXE, ARCHER, MACE;
    public static Kind random(Random r) { double x = r.nextDouble(); return x < .4 ? SWORD : x < .65 ? AXE : x < .8 ? ARCHER : MACE; }
}
