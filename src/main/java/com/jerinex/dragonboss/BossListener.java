
package com.jerinex.dragonboss;

import org.bukkit.*;
import org.bukkit.advancement.Advancement;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public class BossListener implements Listener {

    private final DragonBossPlugin plugin;
    private final BossManager bossManager;
    private final AbilityEngine abilityEngine;
    private final SphereArena sphereArena;

    public BossListener(
            DragonBossPlugin plugin,
            BossManager bossManager,
            AbilityEngine abilityEngine,
            SphereArena sphereArena
    ) {
        this.plugin = plugin;
        this.bossManager = bossManager;
        this.abilityEngine = abilityEngine;
        this.sphereArena = sphereArena;
    }

    private EnderDragon resolveDragon(Entity entity) {
        if (entity instanceof EnderDragon dragon) {
            return dragon;
        }

        if (entity instanceof EnderDragonPart part) {
            return part.getParent();
        }

        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSphereBlockBreak(BlockBreakEvent event) {
        if (!bossManager.isPhase2()) return;

        if (sphereArena.isSphereBlock(event.getBlock())) {
            event.setCancelled(true);

            event.getPlayer().sendMessage(
                    "§8§l[VOID SPHERE] §7This Black Concrete shell is unbreakable until the Dragon falls!"
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSphereExplode(EntityExplodeEvent event) {
        if (!bossManager.isPhase2()) return;

        event.blockList().removeIf(sphereArena::isSphereBlock);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onWeakWardenDamagePlayer(EntityDamageByEntityEvent event) {
        if (abilityEngine.isWeakWarden(event.getDamager().getUniqueId())) {
            event.setDamage(event.getDamage() * 0.5);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAntiMaceAttack(EntityDamageByEntityEvent event) {
        if (!bossManager.isPhase2()) return;

        EnderDragon dragon = resolveDragon(event.getEntity());

        if (dragon == null) return;
        if (!(event.getDamager() instanceof Player attacker)) return;

        if (attacker.getInventory().getItemInMainHand().getType() != Material.MACE) {
            return;
        }

        event.setCancelled(true);

        Location dragonLocation = dragon.getLocation();

        attacker.getWorld().playSound(
                dragonLocation,
                Sound.ENTITY_WARDEN_SONIC_BOOM,
                5.0f,
                0.5f
        );

        attacker.getWorld().spawnParticle(
                Particle.SONIC_BOOM,
                attacker.getLocation().clone().add(0, 1, 0),
                3
        );

        attacker.sendMessage(
                "§4§l[ANTI-MACE] §cMace attacks on the Awakened Dragon trigger a sonic counter!"
        );

        abilityEngine.applyFiveTapDamage(attacker);
    }

    /*
     * Phase 2 uses BossManager's custom health pool.
     * Normal Bukkit damage is cancelled and manually applied there.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDragonDamage(EntityDamageEvent event) {
        EnderDragon dragon = resolveDragon(event.getEntity());

        if (dragon == null) return;

        if (dragon.getWorld().getEnvironment() != World.Environment.THE_END) {
            return;
        }

        // The custom health pool has already reached zero.
        // Allow the finishing damage through so EntityDeathEvent fires.
        if (bossManager.isPhase2Finishing()) {
            return;
        }

        if (bossManager.isPhase2()) {

            // Preserve the bed-explosion counterattack.
            if (event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
                double reflectedDamage = event.getFinalDamage();

                event.setCancelled(true);

                Location dragonLocation = dragon.getLocation();

                dragon.getWorld().playSound(
                        dragonLocation,
                        Sound.ENTITY_WARDEN_SONIC_BOOM,
                        5.0f,
                        0.6f
                );

                dragon.getWorld().spawnParticle(
                        Particle.SONIC_BOOM,
                        dragonLocation,
                        5,
                        2,
                        2,
                        2,
                        0.1
                );

                for (Player player : dragon.getWorld().getPlayers()) {
                    if (player.getLocation().distanceSquared(dragonLocation) <= 18 * 18) {
                        player.damage(reflectedDamage * 0.5);

                        player.sendMessage(
                                "§4§l[COUNTER-IMPACT] §cThe Dragon absorbed your bed explosion and reflected the shockwave!"
                        );
                    }
                }

                return;
            }

            double damage = event.getFinalDamage();

            event.setCancelled(true);

            bossManager.damagePhase2Dragon(dragon, damage);
            return;
        }

        // Phase 1: intercept lethal damage and begin the revival ritual.
        if (!bossManager.isInRitual()) {
            if (dragon.getHealth() - event.getFinalDamage() <= 2.0
                    || event.getFinalDamage() >= dragon.getHealth()) {

                event.setCancelled(true);

                dragon.setHealth(1.0);

                bossManager.triggerRitualAndRevive(dragon);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBedClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Block block = event.getClickedBlock();

        if (block == null) return;
        if (!(block.getBlockData() instanceof Bed)) return;

        if (block.getWorld().getEnvironment() != World.Environment.THE_END) {
            return;
        }

        if (!bossManager.isPhase2()) return;

        event.setCancelled(true);

        Location bedLocation = block.getLocation().clone();

        block.setType(Material.AIR);

        Player player = event.getPlayer();

        block.getWorld().playSound(
                bedLocation,
                Sound.ENTITY_WARDEN_SONIC_BOOM,
                4.0f,
                0.5f
        );

        block.getWorld().spawnParticle(
                Particle.SONIC_BOOM,
                bedLocation.add(0.5, 0.5, 0.5),
                3
        );

        player.damage(10.0);

        player.sendMessage(
                "§4§l[BED NULLIFIED] §cBeds shatter into sonic energy in the Awakened Dragon's presence!"
        );
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (bossManager.isPhase2() && !bossManager.isInRitual()) {
            return;
        }

        Advancement advancement = event.getAdvancement();

        if (!advancement.getKey().getKey().equals("end/kill_dragon")) {
            return;
        }

        Player player = event.getPlayer();

        for (String criterion : advancement.getCriteria()) {
            player.getAdvancementProgress(advancement)
                    .revokeCriteria(criterion);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDragonHitPlayer(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!bossManager.isPhase2()) return;

        EnderDragon dragon = resolveDragon(event.getDamager());

        if (dragon == null) return;

        // Replace normal dragon contact damage with the existing five-tap system.
        event.setDamage(0.0);

        abilityEngine.applyFiveTapDamage(victim);

        if (abilityEngine.isCrystalOverdriveActive()) {
            victim.addPotionEffect(
                    new PotionEffect(
                            PotionEffectType.WITHER,
                            100,
                            1
                    )
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSovereignDamaged(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Enderman enderman)) return;

        if (!abilityEngine.isUltimateSovereign(enderman.getUniqueId())) {
            return;
        }

        event.setCancelled(true);

        if (event.getDamager() instanceof Player attacker) {
            abilityEngine.handleSovereignHit(enderman, attacker);

        } else if (event.getDamager() instanceof Projectile projectile
                && projectile.getShooter() instanceof Player attacker) {

            abilityEngine.handleSovereignHit(enderman, attacker);
        }
    }

    @EventHandler
    public void onCrystalBreak(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof EnderCrystal crystal)) return;

        if (crystal.getWorld().getEnvironment() != World.Environment.THE_END) {
            return;
        }

        if (bossManager.isPhase2()) {
            abilityEngine.triggerCrystalOverdrive(
                    crystal.getWorld(),
                    crystal.getLocation()
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTrueDragonDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon)) return;

        if (dragon.getWorld().getEnvironment() != World.Environment.THE_END) {
            return;
        }

        if (!bossManager.isPhase2() && !bossManager.isInRitual()) {
            event.getDrops().clear();
            event.setDroppedExp(0);

            bossManager.triggerRitualAndRevive(dragon);
            return;
        }

        if (bossManager.isPhase2()) {
            event.getDrops().clear();
            event.setDroppedExp(0);

            bossManager.handleFinalDragonDefeated(dragon.getWorld());
        }
    }
}
