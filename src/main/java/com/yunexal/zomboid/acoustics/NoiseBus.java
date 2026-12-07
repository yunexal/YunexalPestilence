package com.yunexal.zomboid.acoustics;

import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;

import java.util.Collection;

public final class NoiseBus {

    private final StateManager stateManager;

    public NoiseBus(StateManager stateManager) {
        this.stateManager = stateManager;
    }

    public void emitNoise(Player source, Location origin, double radius) {
        if (origin == null || origin.getWorld() == null || radius <= 0.5) return;

        if (source != null) {
            PlayerSurvivalState state = stateManager.get(source);
            state.recordNoise(radius);
        }

        if (Bukkit.isPrimaryThread()) {
            alertMobsSync(source, origin, radius);
        } else {
            // Delay 0 on main thread cleanly if dispatched from voicechat audio thread
            org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("Zomboid");
            if (plugin != null && plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> alertMobsSync(source, origin, radius));
            }
        }
    }

    private void alertMobsSync(Player source, Location origin, double maxRadius) {
        World world = origin.getWorld();
        if (world == null) return;

        Collection<Entity> nearby = world.getNearbyEntities(origin, maxRadius, maxRadius * 0.7, maxRadius);
        for (Entity entity : nearby) {
            if (!(entity instanceof Mob mob) || !(entity instanceof Monster)) continue;
            if (mob.isDead()) continue;

            double dist = mob.getLocation().distance(origin);
            if (dist > maxRadius) continue;

            LivingEntity currentTarget = mob.getTarget();
            // Decoys (source == null) distract wandering or distant mobs that do not have close LOS
            if (source == null) {
                if (currentTarget == null || !mob.hasLineOfSight(currentTarget)
                        || currentTarget.getLocation().distance(mob.getLocation()) > 6.5) {
                    mob.setTarget(null);
                    mob.getPathfinder().moveTo(origin, 1.3);
                }
                continue;
            }

            if (currentTarget == null || currentTarget.getLocation().distance(mob.getLocation()) > dist + 2.0) {
                mob.getPathfinder().moveTo(origin, 1.25);
            }

            if (dist <= 11.0 && mob.hasLineOfSight(source)) {
                mob.setTarget(source);
            }
        }
    }
}
