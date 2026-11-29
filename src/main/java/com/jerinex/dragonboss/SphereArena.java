package com.jerinex.dragonboss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Set;

public final class SphereArena {

    private final DragonBossPlugin plugin;
    private final Set<Location> barrierBlocks = new HashSet<>();
    private Location center;

    public SphereArena(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void ensureInitialized(Location dragonLocation) {
        if (this.center == null && plugin.getConfig().getBoolean("arena.sphere-enabled", false)) {
            this.center = dragonLocation.clone();
            buildWireframeRing(center, Math.min(plugin.getConfig().getInt("arena.sphere-radius", 65), 200));
        }
    }

    public void buildWireframeRing(Location origin, int radius) {
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        int clampedRadius = Math.min(radius, 200);
        int points = 72;
        for (int i = 0; i < points; i++) {
            double angle = (2.0 * Math.PI * i) / points;
            int x = origin.getBlockX() + (int) Math.round(Math.cos(angle) * clampedRadius);
            int z = origin.getBlockZ() + (int) Math.round(Math.sin(angle) * clampedRadius);
            int y = origin.getBlockY();

            Location point = new Location(world, x, y, z);
            if (point.distanceSquared(origin) <= DragonBossPlugin.ABILITY_RADIUS_SQ
                    && point.getBlock().getType() == Material.AIR) {
                point.getBlock().setType(Material.TINTED_GLASS, false);
                barrierBlocks.add(point);
                world.spawnParticle(Particle.PORTAL, point.clone().add(0.5, 0.5, 0.5), 3, 0.1, 0.1, 0.1, 0.01);
            }
        }
    }

    public boolean isOutsideArena(Player player) {
        if (center == null || player.getWorld() == null || !player.getWorld().equals(center.getWorld())) {
            return false;
        }
        return player.getLocation().distanceSquared(center) > DragonBossPlugin.ABILITY_RADIUS_SQ;
    }

    public void clearArena() {
        for (Location loc : barrierBlocks) {
            if (loc.getWorld() != null && loc.getBlock().getType() == Material.TINTED_GLASS) {
                loc.getBlock().setType(Material.AIR, false);
            }
        }
        barrierBlocks.clear();
        center = null;
    }
}
