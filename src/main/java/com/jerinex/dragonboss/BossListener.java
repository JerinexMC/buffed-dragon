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
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public class BossListener implements Listener {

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

    private EnderDragon resolveDragon(Entity entity) {
        if (entity instanceof EnderDragon dragon) return dragon;
        if (entity instanceof EnderDragonPart part) return part.getParent();
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSphereBlockBreak(BlockBreakEvent event) {
        if (bossManager.isPhase2() && sphereArena.isSphereBlock(event.getBlock())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§8§l[VOID SPHERE] §7This Black Concrete shell is unbreakable until the Dragon falls!");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSphereExplode(EntityExplodeEvent event) {
        if (!bossManager.isPhase2()) return;
        event.blockList().removeIf(sphereArena::isSphereBlock);
    }

    // Half damage for Weak Wardens (melee + sonic boom)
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

        if (attacker.getInventory().getItemInMainHand().getType() == Material.MACE) {
            event.setCancelled(true);
            Location dLoc = dragon.getLocation();
            attacker.getWorld().playSound(dLoc, Sound.ENTITY_WARDEN_SONIC_BOOM, 5.0f, 0.5f);
            attacker.getWorld().spawnParticle(Particle.SONIC_BOOM, attacker.getLocation().add(0, 1, 0), 3);
            attacker.sendTitle("§4§lANTI-MACE COUNTER", "§cMace smashes are punished by the Abyssal Dragon!", 5, 35, 10);
            abilityEngine.applyFiveTapDamage(attacker);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDragonDamage(EntityDamageEvent event) {
        EnderDragon dragon = resolveDragon(event.getEntity());
        if (dragon == null) return;
        if (dragon.getWorld().getEnvironment() != World.Environment.THE_END) return;

        if (event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION && bossManager.isPhase2()) {
            event.setCancelled(true);
            Location dLoc = dragon.getLocation();
            dragon.getWorld().playSound(dLoc, Sound.ENTITY_WARDEN_SONIC_BOOM, 5.0f, 0.6f);
            dragon.getWorld().spawnParticle(Particle.SONIC_BOOM, dLoc, 5, 2, 2, 2, 0.1);

            for (Player p : dragon.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(dLoc) <= 18 * 18) {
                    p.damage(event.getFinalDamage() * 0.5);
                    p.sendMessage("§4§l[COUNTER-IMPACT] §cThe Dragon absorbed your bed explosion and reflected the shockwave!");
                }
            }
            return;
        }

        if (!bossManager.isPhase2() && !bossManager.isInRitual()) {
            if (dragon.getHealth() - event.getFinalDamage() <= 2.0) {
                event.setCancelled(true);
                dragon.setHealth(10.0);
                bossManager.triggerRitualAndRevive(dragon);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBedClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = event.getClickedBlock();
        if (b == null || !(b.getBlockData() instanceof Bed)) return;
        if (b.getWorld().getEnvironment() != World.Environment.THE_END) return;
        if (!bossManager.isPhase2()) return;

        event.setCancelled(true);
        b.setType(Material.AIR);
        Player p = event.getPlayer();
        b.getWorld().playSound(b.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 4.0f, 0.5f);
        b.getWorld().spawnParticle(Particle.SONIC_BOOM, b.getLocation().add(0.5, 0.5, 0.5), 3);
        p.damage(10.0);
        p.sendMessage("§4§l[BED NULLIFIED] §cBeds shatter into sonic energy in the Awakened Dragon's presence!");
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (bossManager.isPhase2() && !bossManager.isInRitual()) return;
        Advancement adv = event.getAdvancement();
        if (adv.getKey().getKey().equals("end/kill_dragon")) {
            Player p = event.getPlayer();
            for (String criteria : event.getAdvancement().getCriteria()) {
                p.getAdvancementProgress(adv).revokeCriteria(criteria);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDragonHitPlayer(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!bossManager.isPhase2()) return;

        EnderDragon dragon = resolveDragon(event.getDamager());
        if (dragon != null) {
            event.setDamage(0.0);
            abilityEngine.applyFiveTapDamage(victim);
            if (abilityEngine.isCrystalOverdriveActive()) {
                victim.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 100, 1));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSovereignDamaged(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Enderman em)) return;
        if (!abilityEngine.isUltimateSovereign(em.getUniqueId())) return;

        event.setDamage(0.0);
        if (event.getDamager() instanceof Player attacker) {
            abilityEngine.handleSovereignHit(em, attacker);
        } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player attacker) {
            abilityEngine.handleSovereignHit(em, attacker);
        }
    }

    @EventHandler
    public void onCrystalBreak(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof EnderCrystal crystal)) return;
        if (crystal.getWorld().getEnvironment() != World.Environment.THE_END) return;
        if (bossManager.isPhase2()) {
            abilityEngine.triggerCrystalOverdrive(crystal.getWorld(), crystal.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTrueDragonDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon)) return;
        if (dragon.getWorld().getEnvironment() != World.Environment.THE_END) return;

        if (!bossManager.isPhase2() && !bossManager.isInRitual()) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            bossManager.triggerRitualAndRevive(dragon);
            return;
        }

        if (bossManager.isPhase2()) {
            bossManager.handleFinalDragonDefeated(dragon.getWorld());
        }
    }
}
