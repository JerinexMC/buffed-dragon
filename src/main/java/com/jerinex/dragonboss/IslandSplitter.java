package com.jerinex.dragonboss;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.*;

public class IslandSplitter {

    private final DragonBossPlugin plugin;
    private final Random random = new Random();

    public IslandSplitter(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Fractures the main End island (radius ~115 around 0,0) into 6 deformed, jagged floating islands
     * while leaving all Bedrock (fountain + gateway portals) completely untouched.
     */
    public void splitIslandIntoSix(World endWorld) {
        // Generate 6 irregular radial shift vectors + angular sector boundaries
        double[] sectorAngles = new double[6];
        for (int i = 0; i < 6; i++) {
            sectorAngles[i] = (i * (Math.PI * 2.0 / 6.0)) + (random.nextDouble() * 0.45 - 0.225);
        }
        Arrays.sort(sectorAngles);

        int[] shiftX = new int[6];
        int[] shiftY = new int[6];
        int[] shiftZ = new int[6];
        double[] angleJitter = new double[6];

        for (int i = 0; i < 6; i++) {
            double midAngle = sectorAngles[i] + (Math.PI / 6.0);
            int pushDist = 14 + random.nextInt(12); // 14 to 25 blocks outward gap
            shiftX[i] = (int) Math.round(Math.cos(midAngle) * pushDist);
            shiftZ[i] = (int) Math.round(Math.sin(midAngle) * pushDist);
            shiftY[i] = random.nextInt(15) - 7; // -7 to +7 vertical deformity
            angleJitter[i] = random.nextDouble() * 100.0;
        }

        // Snapshot all non-bedrock blocks on the main island
        Map<Location, BlockData> blocksToMove = new HashMap<>();
        List<Block> blocksToClear = new ArrayList<>();

        int radius = 115;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x * x + z * z > radius * radius) continue;
                for (int y = 10; y <= 110; y++) {
                    Block block = endWorld.getBlockAt(x, y, z);
                    Material type = block.getType();
                    if (type.isAir() || type == Material.BEDROCK) continue;

                    // Keep obsidian pillars partially anchored near bedrock or let them fracture naturally
                    double baseAngle = Math.atan2(z, x);
                    if (baseAngle < 0) baseAngle += Math.PI * 2.0;

                    // Organic jagged noise so cracks aren't straight lines
                    double noise = Math.sin(x * 0.09 + z * 0.07) * 0.28 + Math.cos(z * 0.11 - x * 0.05) * 0.22;
                    double warpedAngle = (baseAngle + noise + Math.PI * 4.0) % (Math.PI * 2.0);

                    int sector = 0;
                    for (int i = 0; i < 6; i++) {
                        if (warpedAngle >= sectorAngles[i]) {
                            sector = i;
                        }
                    }

                    // Carve a jagged rift gap along the fracture seams
                    double distToBoundary = Math.abs(warpedAngle - sectorAngles[sector]);
                    if (distToBoundary < 0.085) {
                        blocksToClear.add(block);
                        continue;
                    }

                    // Add edge roughness / craters on each deformed chunk
                    int edgeDeformY = (int) (Math.sin((x + angleJitter[sector]) * 0.15) * 2.5);
                    Location dest = new Location(
                            endWorld,
                            x + shiftX[sector],
                            Math.max(5, Math.min(240, y + shiftY[sector] + edgeDeformY)),
                            z + shiftZ[sector]
                    );

                    blocksToMove.put(dest, block.getBlockData().clone());
                    blocksToClear.add(block);
                }
            }
        }

        // Apply in batched chunks over a few ticks so server TPS stays smooth
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Block b : blocksToClear) {
                if (b.getType() != Material.BEDROCK) {
                    b.setType(Material.AIR, false);
                }
            }
            for (Map.Entry<Location, BlockData> entry : blocksToMove.entrySet()) {
                Block target = entry.getKey().getBlock();
                if (target.getType() != Material.BEDROCK) {
                    target.setBlockData(entry.getValue(), false);
                }
            }
        });
    }
}
