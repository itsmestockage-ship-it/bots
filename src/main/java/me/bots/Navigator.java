package me.bots;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * Pathfinding for a client-less player. It borrows vanilla's A* by asking a hidden, never-spawned
 * Zombie to compute the route from the bot's position, then the bot walks the nodes itself.
 */
final class Navigator {
    private final BotPlayer bot;
    private final Zombie helper;
    private Path path;
    private Entity goalEntity;
    private BlockPos goalPos;
    private int repath, noPath, stuck, check;
    private Vec3 lastPos = Vec3.ZERO, dir;
    private boolean jump;

    Navigator(BotPlayer bot) {
        this.bot = bot;
        this.helper = new Zombie(EntityType.ZOMBIE, bot.serverLevel());
    }

    void clear() { path = null; goalEntity = null; goalPos = null; dir = null; jump = false; noPath = 0; stuck = 0; }
    void followEntity(Entity e) { if (goalEntity != e) path = null; goalEntity = e; goalPos = null; }
    boolean goToPos(BlockPos p) {
        goalEntity = null; goalPos = p; noPath = 0; stuck = 0; repath = 15;
        path = compute();
        if (path == null) { goalPos = null; return false; }
        return true;
    }
    boolean active() { return goalEntity != null || goalPos != null; }
    Vec3 dir() { return dir; }
    boolean wantJump() { return jump; }
    /** True when there is no route to the goal, or the bot is not actually making progress. */
    boolean blocked() { return noPath >= 3 || stuck >= 30; }

    private Path compute() {
        try {
            helper.setPos(bot.getX(), bot.getY(), bot.getZ());
            helper.setOnGround(true);
            return goalEntity != null ? helper.getNavigation().createPath(goalEntity, 0)
                                      : helper.getNavigation().createPath(goalPos, 0);
        } catch (Throwable ex) { return null; }
    }

    void tick() {
        dir = null; jump = false;
        if (!active()) return;
        if (--repath <= 0 || path == null) {
            repath = 8 + bot.getRandom().nextInt(6);
            path = compute();
            if (path == null || !path.canReach()) noPath++; else noPath = 0;
        }
        if (path != null && !path.isDone()) {
            Vec3 p = bot.position();
            Node n = path.getNextNode();
            double dx = n.x + 0.5 - p.x, dz = n.z + 0.5 - p.z, h = Math.hypot(dx, dz);
            if (h < 0.45 && Math.abs(n.y - p.y) < 1.2) {
                path.advance();
                if (!path.isDone()) {
                    n = path.getNextNode();
                    dx = n.x + 0.5 - p.x; dz = n.z + 0.5 - p.z; h = Math.hypot(dx, dz);
                }
            }
            if (!path.isDone() && h > 1e-3) {
                dir = new Vec3(dx / h, 0, dz / h);
                jump = bot.onGround() && (n.y > p.y + 0.55 || bot.horizontalCollision);
            }
        }
        if (++check >= 10) {
            check = 0;
            if (dir != null && bot.position().distanceToSqr(lastPos) < 0.04) stuck += 10; else stuck = 0;
            lastPos = bot.position();
        }
    }
}
