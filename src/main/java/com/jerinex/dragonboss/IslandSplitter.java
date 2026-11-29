package com.jerinex.dragonboss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class IslandSplitter {

    private final DragonBossPlugin plugin;
    private final Map<Location, Material> originalBlocks = new HashMap<>();

    public IslandSplitter(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void splitAlongDirection(Location dragonOrigin, double yawDegrees, int length, List<Player> nearbyPlayers) {
        World world = dragonOrigin.getWorld();
        if (world == null || !plugin.getConfig().getBoolean("arena.island-split-enabled", false)) {
            return;
        }

        if (nearbyPlayers == null || nearbyPlayers.isEmpty()) {
            return;
        }

        double rad = Math.toRadians(yawDegrees);
        double dx = -Math.sin(rad);
        double dz = Math.cos(rad);

        int maxSteps = Math.min(length, 200);
        for (int i = 1; i <= maxSteps; i++) {
            Location stepLoc = dragonOrigin.clone().add(dx * i, 0, dz * i);
            if (stepLoc.distanceSquared(dragonOrigin) > DragonBossPlugin.ABILITY_RADIUS_SQ) {
                break;
            }

            Block surface = world.getHighestBlockAt(stepLoc.getBlockX(), stepLoc.getBlockZ());
            if (surface.getType() == Material.END_STONE) {
                originalBlocks.putIfAbsent(surface.getLocation(), surface.getType());
                surface.setType(Material.AIR, false);
                world.spawnParticle(Particle.SMOKE, surface.getLocation().add(0.5, 1.0, 0.5), 4, 0.2, 0.2, 0.2, 0.01);
            }
        }
    }

    public void clearSplits() {
        for (Map.Entry<Location, Material> entry : originalBlocks.entrySet()) {
            Location loc = entry.getKey();
            if (loc.getWorld() != null && loc.getBlock().getType() == Material.AIR) {
                loc.getBlock().setType(entry.getValue(), false);
            }
        }
        originalBlocks.clear();
    }
}
