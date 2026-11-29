package com.jerinex.dragonboss;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class BossManager {

    private final DragonBossPlugin plugin;
    private final IslandSplitter islandSplitter;
    private final SphereArena sphereArena;

    private final Set<UUID> unleashedDragons = new HashSet<>();
    private final Set<UUID> trackedDragons = new HashSet<>();

    public BossManager(DragonBossPlugin plugin, IslandSplitter islandSplitter, SphereArena sphereArena) {
        this.plugin = plugin;
        this.islandSplitter = islandSplitter;
        this.sphereArena = sphereArena;
    }

    public void ensureTracked(EnderDragon dragon) {
        UUID id = dragon.getUniqueId();
        if (trackedDragons.add(id)) {
            applyConfiguredMaxHealth(dragon);
        }
    }

    public void applyConfiguredMaxHealth(EnderDragon dragon) {
        double configuredMax = plugin.getConfig().getDouble("boss.max-health", 1000.0);
        AttributeInstance attr = dragon.getAttribute(Attribute.MAX_HEALTH);
        if (attr != null) {
            attr.setBaseValue(configuredMax);
            dragon.setHealth(configuredMax);
        }
    }

    public double getMaxHealth(EnderDragon dragon) {
        AttributeInstance attr = dragon.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 1000.0;
    }

    public boolean isUnleashed(UUID dragonId) {
        return unleashedDragons.contains(dragonId);
    }

    /**
     * When the dragon drops to or below low HP for the first time:
     * 1. Heals back to full HP
     * 2. Unleashes ALL abilities
     * 3. Spawns the unbreakable BLACK_CONCRETE sphere
     * 4. Plays the roar audible up to 1,000 blocks away
     */
    public boolean tryLowHpHealRoar(EnderDragon dragon, double projectedHealth) {
        UUID id = dragon.getUniqueId();
        if (unleashedDragons.contains(id)) {
            return false;
        }

        double maxHealth = getMaxHealth(dragon);
        double ratio = plugin.getConfig().getDouble("boss.heal-threshold-ratio", DragonBossPlugin.HEAL_THRESHOLD_RATIO);

        if (projectedHealth <= maxHealth * ratio) {
            unleashedDragons.add(id);
            dragon.setHealth(maxHealth);

            Location origin = dragon.getLocation();
            playGlobalDragonRoar(origin);

            if (plugin.getConfig().getBoolean("arena.sphere-enabled", true)) {
                int radius = plugin.getConfig().getInt("arena.sphere-radius", 42);
                sphereArena.buildSolidConcreteSphere(origin, radius);
            }
            return true;
        }
        return false;
    }

    public void playGlobalDragonRoar(Location origin) {
        if (origin.getWorld() == null) {
            return;
        }

        origin.getWorld().spawnParticle(Particle.SONIC_BOOM, origin, 10, 2.5, 2.5, 2.5, 0.1);
        origin.getWorld().spawnParticle(Particle.DRAGON_BREATH, origin, 180, 5.0, 4.0, 5.0, 0.1);
        origin.getWorld().spawnParticle(Particle.FLASH, origin, 4, 1.5, 1.5, 1.5, 0.0);

        for (Player player : origin.getWorld().getPlayers()) {
            if (!player.isOnline() || player.isDead()) {
                continue;
            }
            if (player.getLocation().distanceSquared(origin) <= DragonBossPlugin.ROAR_RADIUS_SQ) {
                player.playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 65.0f, 0.68f);
                player.playSound(origin, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 35.0f, 0.60f);
                player.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 30.0f, 0.50f);
                player.playSound(origin, Sound.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 25.0f, 0.65f);
            }
        }
    }

    public void removeDragon(UUID dragonId) {
        trackedDragons.remove(dragonId);
        unleashedDragons.remove(dragonId);
    }

    public void clearAll() {
        trackedDragons.clear();
        unleashedDragons.clear();
    }
}
