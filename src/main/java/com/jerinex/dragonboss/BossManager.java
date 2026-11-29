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

    // Tracks dragons that have already performed their single low-HP full heal roar
    private final Set<UUID> healedOnLowHp = new HashSet<>();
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
            sphereArena.ensureInitialized(dragon.getLocation());
        }
    }

    public void applyConfiguredMaxHealth(EnderDragon dragon) {
        double configuredMax = plugin.getConfig().getDouble("boss.max-health", 400.0);
        AttributeInstance attr = dragon.getAttribute(Attribute.MAX_HEALTH);
        if (attr != null && attr.getBaseValue() != configuredMax) {
            attr.setBaseValue(configuredMax);
            dragon.setHealth(configuredMax);
        }
    }

    public double getMaxHealth(EnderDragon dragon) {
        AttributeInstance attr = dragon.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 200.0;
    }

    /**
     * Checks if the dragon is at or below the low-HP threshold (default 10%) and hasn't healed yet.
     * If triggered, heals to full HP and plays the roar sound up to 1,000 blocks away.
     * Returns true if the heal roar fired.
     */
    public boolean tryLowHpHealRoar(EnderDragon dragon, double projectedHealth) {
        UUID id = dragon.getUniqueId();
        if (healedOnLowHp.contains(id)) {
            return false;
        }

        double maxHealth = getMaxHealth(dragon);
        double ratio = plugin.getConfig().getDouble("boss.heal-threshold-ratio", DragonBossPlugin.HEAL_THRESHOLD_RATIO);

        if (projectedHealth <= maxHealth * ratio) {
            healedOnLowHp.add(id);
            dragon.setHealth(maxHealth);
            playGlobalDragonRoar(dragon.getLocation());
            return true;
        }
        return false;
    }

    public void playGlobalDragonRoar(Location origin) {
        if (origin.getWorld() == null) {
            return;
        }

        origin.getWorld().spawnParticle(Particle.SONIC_BOOM, origin, 6, 2.0, 2.0, 2.0, 0.1);
        origin.getWorld().spawnParticle(Particle.DRAGON_BREATH, origin, 120, 4.0, 3.0, 4.0, 0.08);

        for (Player player : origin.getWorld().getPlayers()) {
            if (!player.isOnline() || player.isDead()) {
                continue;
            }
            if (player.getLocation().distanceSquared(origin) <= DragonBossPlugin.ROAR_RADIUS_SQ) {
                player.playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 60.0f, 0.72f);
                player.playSound(origin, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 30.0f, 0.65f);
                player.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 25.0f, 0.55f);
            }
        }
    }

    public void removeDragon(UUID dragonId) {
        trackedDragons.remove(dragonId);
        healedOnLowHp.remove(dragonId);
    }

    public void clearAll() {
        trackedDragons.clear();
        healedOnLowHp.clear();
    }
}
