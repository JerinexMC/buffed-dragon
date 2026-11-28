package com.jerinex.dragonboss;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

public class SphereArena {

    private final DragonBossPlugin plugin;
    private final Set<Location> sphereBlocks = new HashSet<>();
    private Location sphereCenter;
    private int radius = 65; // ~130 blocks diameter

    public SphereArena(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    public Location getSphereCenter() {
        return sphereCenter;
    }

    public int getRadius() {
        return radius;
    }

    public boolean isSphereBlock(Block block) {
        if (block == null || sphereBlocks.isEmpty()) return false;
        return sphereBlocks.contains(block.getLocation());
    }

    public void spawnBlackConcreteSphere(World world, Location center) {
        this.sphereCenter = center.clone();
        this.radius = plugin.getConfig().getInt("phase2.sphere-radius", 65);
        sphereBlocks.clear();

        int cx = center.getBlockX();
        int cy = center.getBlockY();
        int cz = center.getBlockZ();
        int rSq = radius * radius;
        int innerSq = (radius - 2) * (radius - 2);

        // Build hollow shell in layers so TPS stays steady
        new BukkitRunnable() {
            int yOffset = -radius;

            @Override
            public void run() {
                if (yOffset > radius) {
                    cancel();
                    return;
                }
                int y = Math.max(world.getMinHeight() + 1, Math.min(world.getMaxHeight() - 2, cy + yOffset));
                int ySq = yOffset * yOffset;

                for (int xOffset = -radius; xOffset <= radius; xOffset++) {
                    for (int zOffset = -radius; zOffset <= radius; zOffset++) {
                        int distSq = xOffset * xOffset + ySq + zOffset * zOffset;
                        if (distSq <= rSq && distSq >= innerSq) {
                            Block b = world.getBlockAt(cx + xOffset, y, cz + zOffset);
                            if (b.getType() != Material.BEDROCK && b.getType() != Material.BLACK_CONCRETE) {
                                b.setType(Material.BLACK_CONCRETE, false);
                                sphereBlocks.add(b.getLocation());
                            }
                        }
                    }
                }
                yOffset += 2;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    public void clearSphere(World world) {
        if (sphereBlocks.isEmpty() || world == null) return;
        Iterator<Location> it = sphereBlocks.iterator();
        while (it.hasNext()) {
            Location loc = it.next();
            Block b = loc.getBlock();
            if (b.getType() == Material.BLACK_CONCRETE) {
                b.setType(Material.AIR, false);
            }
            it.remove();
        }
        sphereCenter = null;
    }
}
