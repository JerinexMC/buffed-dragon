package com.jerinex.dragonboss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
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

    /**
     * Builds a solid, sealed BLACK_CONCRETE spherical shell around the origin.
     * Capped within 200 blocks of the dragon.
     */
    public void buildSolidConcreteSphere(Location origin, int radius) {
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        clearArena();
        this.center = origin.clone();

        int r = Math.min(Math.max(radius, 18), 160);
        int cx = origin.getBlockX();
        int cy = origin.getBlockY();
        int cz = origin.getBlockZ();

        double outerSq = (r + 0.5) * (r + 0.5);
        double innerSq = (r - 1.35) * (r - 1.35);

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    double distSq = (dx * dx) + (dy * dy) + (dz * dz);
                    if (distSq > outerSq || distSq < innerSq) {
                        continue;
                    }

                    int bx = cx + dx;
                    int by = cy + dy;
                    int bz = cz + dz;

                    if (by < world.getMinHeight() + 2 || by >= world.getMaxHeight() - 2) {
                        continue;
                    }

                    Location loc = new Location(world, bx, by, bz);
                    if (loc.distanceSquared(origin) > DragonBossPlugin.ABILITY_RADIUS_SQ) {
                        continue;
                    }

                    Block block = world.getBlockAt(loc);
                    Material current = block.getType();
                    if (current.isAir() || current == Material.END_STONE || current == Material.OBSIDIAN) {
                        originalBlocks.put(loc, current);
                        block.setType(Material.BLACK_CONCRETE, false);
                    }
                }
            }
        }

        world.spawnParticle(Particle.PORTAL, origin, 200, r * 0.4, r * 0.4, r * 0.4, 0.3);
        world.playSound(origin, Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.HOSTILE, 30.0f, 0.55f);
    }

    public boolean isProtectedArenaBlock(Block block) {
        if (block == null) {
            return false;
        }
        return originalBlocks.containsKey(block.getLocation());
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
                if (block.getType() == Material.BLACK_CONCRETE) {
                    block.setType(entry.getValue(), false);
                }
            }
        }
        originalBlocks.clear();
        center = null;
    }
}
