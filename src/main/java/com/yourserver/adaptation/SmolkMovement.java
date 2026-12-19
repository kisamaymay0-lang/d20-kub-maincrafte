package com.yourserver.adaptation;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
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
    }

    // Vanilla AI has already moved and turned the host. Leave its corrected yaw for
    // RP Engine's next animation sample, regardless of plugin scheduler ordering.
    @EventHandler
    public void afterMovement(ServerTickEndEvent event) {
        tracked.values().removeIf(m -> !m.tick());
    }

    @EventHandler
    public void added(EntityAddToWorldEvent event) {
        // RP Engine applies scoreboard tags after spawning its host.
        if (event.getEntity() instanceof Zoglin mob) Bukkit.getScheduler().runTask(plugin, () -> track(mob));
    }

    private static final NamespacedKey RP_ID = new NamespacedKey("rpengine", "entity");

    private static boolean smolk(Zoglin mob) {
        if (mob.getScoreboardTags().contains("f8_smolk")) return true;
        String id = mob.getPersistentDataContainer().get(RP_ID, PersistentDataType.STRING);
        return "testpack:smolk".equals(id) || "smolk:smolk".equals(id);
    }

    private void track(Zoglin mob) {
        if (mob.isValid() && smolk(mob)) tracked.put(mob.getUniqueId(), new Motion(mob));
    }

    static float heading(float previous, double dx, double dz) {
        double desired = Math.toDegrees(Math.atan2(-dx, dz));
        double delta = Math.IEEEremainder(desired - previous, 360);
        return previous + (float) Math.clamp(delta, -35, 35);
    }

    static double launch(double rise, double distance) {
        if (rise < .55 || distance > 5.5) return 0;
        return Math.min(.78, Math.sqrt(.16 * (rise + .85)));
    }

    private static final class Motion {
        private final Zoglin mob;
        private Location last;
        private float yaw;
        private int cooldown, airborneTicks;
        private Vector push;

        // Brain-controlled zoglins can lose their attack target under an unreachable ledge.
        private LivingEntity prey(Location here) {
            var target = mob.getTarget();
            if (target != null && target.isValid() && target.getWorld() == mob.getWorld()) return target;
            Player nearest = null;
            double best = Double.POSITIVE_INFINITY;
            for (Player p : mob.getWorld().getNearbyPlayers(here, 5.5, 16, 5.5)) {
                if (p.isDead() || (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE)
                        || p.hasMetadata("vanished") || p.isInvisible() || p.getY() - here.getY() < .55) continue;
                double range = p.getLocation().distanceSquared(here);
                if (range < best) { best = range; nearest = p; }
            }
            return nearest;
        }

        private void face(Location here, double x, double z) {
            yaw = heading(yaw, x, z);
            mob.setRotation(yaw, here.getPitch());
            mob.setBodyYaw(yaw);
        }

        Motion(Zoglin mob) {
            this.mob = mob;
            last = mob.getLocation();
            yaw = last.getYaw();
        }

        boolean tick() {
            if (!mob.isValid() || mob.isDead() || !smolk(mob)) return false;
            Location here = mob.getLocation();
            double dx = here.getX() - last.getX(), dz = here.getZ() - last.getZ();
            last = here;
            double speed = Math.hypot(dx, dz);
            if (speed > .009 && speed < 1.2) face(here, dx, dz);
            else yaw = here.getYaw();
            if (cooldown > 0) cooldown--;
            if (airborneTicks > 0) {
                airborneTicks--;
                // A wall cancels horizontal momentum before the feet clear its lip.
                // Reapply the horizontal component only, never a second upward impulse.
                Vector v = mob.getVelocity();
                if (!mob.isOnGround() && v.getY() > 0 && !mob.isInWater() && !mob.isInsideVehicle()) {
                    if (speed < .05) mob.setVelocity(push.clone().setY(v.getY()));
                } else airborneTicks = 0;
            }
            if (cooldown > 0 || !mob.hasAI() || !mob.isOnGround() || mob.isInWater() || mob.isInsideVehicle()) return true;
            var target = prey(here);
            if (target == null) { cooldown = 5; return true; }
            Vector diff = target.getLocation().subtract(here).toVector();
            double distance = Math.hypot(diff.getX(), diff.getZ());
            double up = launch(diff.getY(), distance);
            if (up == 0) return true;
            // Attempt even when the top is occluded or too high. Collision is vanilla.
            push = diff.setY(0);
            if (distance > .01) {
                face(here, push.getX(), push.getZ());
                push.multiply(Math.min(.55, .16 + distance * .095) / distance);
            }
            mob.setVelocity(push.clone().setY(up));
            airborneTicks = 9;
            cooldown = 35;
            return true;
        }
    }
}
