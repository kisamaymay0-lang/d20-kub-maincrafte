package com.yourserver.adaptation;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Zoglin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.util.Vector;

/** Steer the host, not its display passengers. RP Engine reads host yaw before rendering. */
final class SmolkMovement implements Listener {
    private final AdaptationPlugin plugin;
    private final Map<UUID, Motion> tracked = new HashMap<>();

    SmolkMovement(AdaptationPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getWorlds().forEach(w -> w.getEntitiesByClass(Zoglin.class).forEach(this::track));
        Bukkit.getScheduler().runTaskTimer(plugin, () -> tracked.values().removeIf(m -> !m.tick()), 1, 1);
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        // RP Engine applies scoreboard tags after spawning its host.
        if (event.getEntity() instanceof Zoglin mob) Bukkit.getScheduler().runTask(plugin, () -> track(mob));
    }

    private void track(Zoglin mob) {
        if (mob.isValid() && mob.getScoreboardTags().contains("f8_smolk")) tracked.put(mob.getUniqueId(), new Motion(mob));
    }

    static float heading(float previous, double dx, double dz) {
        double desired = Math.toDegrees(Math.atan2(-dx, dz));
        double delta = Math.IEEEremainder(desired - previous, 360);
        return previous + (float) Math.clamp(delta, -35, 35);
    }

    static double launch(double rise, double distance) {
        if (rise < .65 || rise > 2.5 || distance < .4 || distance > 4.5) return 0;
        return Math.sqrt(.16 * (rise + .55));
    }

    private static final class Motion {
        private final Zoglin mob;
        private Location last;
        private float yaw;
        private int cooldown;

        Motion(Zoglin mob) {
            this.mob = mob;
            last = mob.getLocation();
            yaw = last.getYaw();
        }

        boolean tick() {
            if (!mob.isValid() || mob.isDead() || !mob.getScoreboardTags().contains("f8_smolk")) return false;
            Location here = mob.getLocation();
            double dx = here.getX() - last.getX(), dz = here.getZ() - last.getZ();
            last = here;
            double speed = Math.hypot(dx, dz);
            if (speed > .025 && speed < 1.2) {
                yaw = heading(yaw, dx, dz);
                mob.setRotation(yaw, here.getPitch());
            } else yaw = here.getYaw();
            if (cooldown > 0) cooldown--;
            var prey = mob.getTarget();
            if (cooldown > 0 || !mob.hasAI() || !mob.isOnGround() || mob.isInWater() || mob.isInsideVehicle()
                    || prey == null || !prey.isValid() || prey.getWorld() != mob.getWorld()) return true;
            Vector diff = prey.getLocation().subtract(here).toVector();
            double distance = Math.hypot(diff.getX(), diff.getZ());
            double up = launch(diff.getY(), distance);
            if (up == 0 || !mob.hasLineOfSight(prey)) return true;
            var box = mob.getBoundingBox();
            var ceiling = new org.bukkit.util.BoundingBox(box.getMinX(), box.getMaxY() + .01, box.getMinZ(),
                    box.getMaxX(), box.getMaxY() + .9, box.getMaxZ());
            if (mob.getWorld().hasCollisionsIn(ceiling)) return true;
            double forward = Math.min(.57, .18 + distance * .095);
            mob.setVelocity(diff.setY(0).normalize().multiply(forward).setY(up));
            cooldown = 50;
            return true;
        }
    }
}
