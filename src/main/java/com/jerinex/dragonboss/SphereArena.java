package com.jerinex.dragonboss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;

public final class SphereArena {

    private final DragonBossPlugin plugin;
    private final Map<Location, Material> originalBlocks = new HashMap<>();
    private Location center;

    public SphereArena(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void ensureInitialized(Location dragonLocation) {
        if (this.center == null && plugin.getConfig().getBoolean("arena.sphere-enabled", true)) {
            int radius = Math.min(plugin.getConfig().getInt("arena.sphere-radius", 36), 180);
            this.center = dragonLocation.clone();
            build3DSphere(center, radius);
        }
    }

    public void build3DSphere(Location origin, int radius) {
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        clearArena();
        this.center = origin.clone();

        int clampedRadius = Math.min(radius, 180);
        int cx = origin.getBlockX();
        int cy = origin.getBlockY();
        int cz = origin.getBlockZ();

        // Latitude rings from -75 deg to +75 deg so it forms a real 3D sphere wireframe
        int latSteps = 10;
        int lonSteps = 36;

        for (int i = -latSteps; i <= latSteps; i++) {
            double phi = (i / (double) latSteps) * (Math.PI * 0.42);
            double ringY = Math.sin(phi) * clampedRadius;
            double ringRadius = Math.cos(phi) * clampedRadius;

            for (int j = 0; j < lonSteps; j++) {
                double theta = (2.0 * Math.PI * j) / lonSteps;
                int x = cx + (int) Math.round(Math.cos(theta) * ringRadius);
                int y = cy + (int) Math.round(ringY);
                int z = cz + (int) Math.round(Math.sin(theta) * ringRadius);

                Location loc = new Location(world, x, y, z);
                if (loc.distanceSquared(origin) > DragonBossPlugin.ABILITY_RADIUS_SQ) {
                    continue;
                }
                if (originalBlocks.containsKey(loc)) {
                    continue;
                }

                Block block = world.getBlockAt(loc);
                if (block.getType().isAir()) {
                    originalBlocks.put(loc.clone(), block.getType());
                    block.setType(Material.TINTED_GLASS, false);
                    world.spawnParticle(Particle.PORTAL, loc.clone().add(0.5, 0.5, 0.5), 2, 0.1, 0.1, 0.1, 0.01);
                }
            }
        }
    }

    public Location getCenter() {
        return center != null ? center.clone() : null;
    }

    public boolean isOutsideArena(Player player) {
        if (center == null || player.getWorld() == null || !player.getWorld().equals(center.getWorld())) {
            return false;
        }
        return player.getLocation().distanceSquared(center) > DragonBossPlugin.ABILITY_RADIUS_SQ;
    }

    public void clearArena() {
        for (Map.Entry<Location, Material> entry : originalBlocks.entrySet()) {
            Location loc = entry.getKey();
            if (loc.getWorld() != null) {
                Block block = loc.getBlock();
                if (block.getType() == Material.TINTED_GLASS) {
                    block.setType(entry.getValue(), false);
                }
            }
        }
        originalBlocks.clear();
        center = null;
    }
}
