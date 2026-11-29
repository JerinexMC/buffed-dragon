package com.jerinex.dragonboss;

import org.bukkit.block.Block;
import org.bukkit.entity.DragonFireball;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Iterator;

public final class BossListener implements Listener {

    private final DragonBossPlugin plugin;
    private final BossManager bossManager;
    private final AbilityEngine abilityEngine;
    private final SphereArena sphereArena;

    public BossListener(DragonBossPlugin plugin, BossManager bossManager, AbilityEngine abilityEngine, SphereArena sphereArena) {
        this.plugin = plugin;
        this.bossManager = bossManager;
        this.abilityEngine = abilityEngine;
        this.sphereArena = sphereArena;
    }

    @EventHandler
    public void onDragonSpawn(EntitySpawnEvent event) {
        if (event.getEntity() instanceof EnderDragon dragon) {
            bossManager.ensureTracked(dragon);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDragonDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon)) {
            return;
        }

        bossManager.ensureTracked(dragon);

        double projectedHealth = dragon.getHealth() - event.getFinalDamage();
        if (bossManager.tryLowHpHealRoar(dragon, projectedHealth)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerHitDragon(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon)) {
            return;
        }

        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null) {
            return;
        }

        if (attacker.getLocation().distanceSquared(dragon.getLocation()) > DragonBossPlugin.ABILITY_RADIUS_SQ) {
            return;
        }

        abilityEngine.onDragonStruckByPlayer(dragon, attacker, event.getFinalDamage());
    }

    /**
     * When a player is touched/hit by a DragonFireball from the boss:
     * Deals 1.0 damage (0.5 heart) + applies Wither for 15 seconds (300 ticks).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDragonFireballHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof DragonFireball fireball)) {
            return;
        }
        if (!(fireball.getShooter() instanceof EnderDragon dragon)) {
            return;
        }

        if (event.getHitEntity() instanceof Player target) {
            if (target.getLocation().distanceSquared(dragon.getLocation()) <= DragonBossPlugin.ABILITY_RADIUS_SQ) {
                target.damage(1.0, dragon);
                target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 300, 1, false, true, true));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSphereBlockBreak(BlockBreakEvent event) {
        if (sphereArena.isProtectedArenaBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        Iterator<Block> it = event.blockList().iterator();
        while (it.hasNext()) {
            if (sphereArena.isProtectedArenaBlock(it.next())) {
                it.remove();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        Iterator<Block> it = event.blockList().iterator();
        while (it.hasNext()) {
            if (sphereArena.isProtectedArenaBlock(it.next())) {
                it.remove();
            }
        }
    }

    @EventHandler
    public void onDragonDeath(EntityDeathEvent event) {
        if (event.getEntity() instanceof EnderDragon dragon) {
            bossManager.removeDragon(dragon.getUniqueId());
            abilityEngine.clearDragon(dragon.getUniqueId());
            sphereArena.clearArena();
        }
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile) {
            ProjectileSource source = projectile.getShooter();
            if (source instanceof Player player) {
                return player;
            }
        }
        return null;
    }
}
