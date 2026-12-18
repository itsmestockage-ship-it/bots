package me.bots;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Records a real player's combat inputs every tick while an opponent is within 10 blocks. */
public final class Recorder implements Runnable {
    public final Player p; public final String name;
    public final Style style = new Style();
    public boolean swung;
    private Location prev; private double prevVy; private BukkitTask task;

    public Recorder(Player p, String name) { this.p = p; this.name = name; style.name = name; }

    public void start() { task = Bots.I.getServer().getScheduler().runTaskTimer(Bots.I, this, 1, 1); }
    public void stop() { if (task != null) task.cancel(); }

    @Override public void run() {
        Location c = p.getLocation();
        if (prev == null || !prev.getWorld().equals(c.getWorld())) { prev = c; return; }
        double vx = c.getX() - prev.getX(), vy = c.getY() - prev.getY(), vz = c.getZ() - prev.getZ();
        double yaw = Math.toRadians(c.getYaw());
        double fwd = (-Math.sin(yaw) * vx + Math.cos(yaw) * vz) / 0.2;
        double left = (Math.cos(yaw) * vx + Math.sin(yaw) * vz) / 0.2;
        boolean jump = vy > 0.33 && prevVy <= 0.33;
        prev = c; prevVy = vy;

        double nearest = 99;
        for (Entity e : p.getNearbyEntities(10, 10, 10))
            if (e instanceof Player o && o.getGameMode() != org.bukkit.GameMode.SPECTATOR)
                nearest = Math.min(nearest, c.distance(o.getLocation()) - 0.5);
        if (nearest > 10) { swung = false; return; }

        style.samples.add(new Style.Sample((float) nearest, sign(fwd), sign(left), jump,
                p.isSprinting(), p.isSneaking(), swung, p.isBlocking()));
        swung = false;
    }
    private static byte sign(double v) { return (byte) (v > 0.35 ? 1 : v < -0.35 ? -1 : 0); }
}
