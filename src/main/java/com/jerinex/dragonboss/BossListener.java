package com.jerinex.dragonboss;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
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
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Iterator;

public final class BossListener implements Listener {

    private final DragonBossPlugin plugin;
    private final BossManager bossManager;
    private final AbilityEngine abilityEngine;
    private final SphereArena sphereArena;
    private final DomainManager domainManager;

    public BossListener(
            DragonBossPlugin plugin,
            BossManager bossManager,
            AbilityEngine abilityEngine,
            SphereArena sphereArena,
            DomainManager domainManager
    ) {
        this.plugin = plugin;
        this.bossManager = bossManager;
        this.abilityEngine = abilityEngine;
        this.sphereArena = sphereArena;
        this.domainManager = domainManager;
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
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        // 1. Player hitting Ender Dragon
        if (event.getEntity() instanceof EnderDragon dragon) {
            Player attacker = resolveAttacker(event.getDamager());
            if (attacker != null && attacker.getLocation().distanceSquared(dragon.getLocation()) <= DragonBossPlugin.ABILITY_RADIUS_SQ) {
                abilityEngine.onDragonStruckByPlayer(dragon, attacker, event.getFinalDamage());
            }
            return;
        }

        // 2. Player hitting Player inside Infinity Castle domain (resets 10s anti-stall timer)
        if (event.getEntity() instanceof Player victim) {
            Player attacker = resolveAttacker(event.getDamager());
            if (attacker != null && !attacker.getUniqueId().equals(victim.getUniqueId())) {
                domainManager.recordCombatHit(attacker.getUniqueId(), victim.getUniqueId());
            }
        }
    }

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

    /**
     * When the Ender Dragon dies:
     * 1. Clean up dragon tracking, abilities, and black concrete sphere
     * 2. Teleport everyone in the End to Infinity Castle rooms (1-30, max 2 per room)
     */
    @EventHandler
    public void onDragonDeath(EntityDeathEvent event) {
        if (event.getEntity() instanceof EnderDragon dragon) {
            World endWorld = dragon.getWorld();
            bossManager.removeDragon(dragon.getUniqueId());
            abilityEngine.clearDragon(dragon.getUniqueId());
            sphereArena.clearArena();

            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                domainManager.startInfinityCastleFromEnd(endWorld);
            }, 20L);
        }
    }

    /**
     * Block anyone from entering the End Portal while Infinity Castle duels are active.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerEnterPortal(PlayerPortalEvent event) {
        if (!domainManager.isInfinityCastleActive()) {
            return;
        }
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(
                    Component.text("The End Portal is sealed while the Infinity Castle domains are active!", NamedTextColor.RED)
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityEnterPortal(EntityPortalEvent event) {
        if (domainManager.isInfinityCastleActive() && event.getTo() != null && event.getTo().getWorld() != null
                && event.getTo().getWorld().getEnvironment() == World.Environment.THE_END) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        domainManager.handlePlayerEliminatedOrLeft(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        domainManager.handlePlayerEliminatedOrLeft(event.getPlayer().getUniqueId());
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
