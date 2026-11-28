package com.jerinex.dragonboss;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

public class AbilityEngine {

    private final DragonBossPlugin plugin;
    private final Random random = new Random();

    private final Map<UUID, Integer> sovereignHitsRemaining = new HashMap<>();
    private final Set<UUID> corruptedCrystals = new HashSet<>();
    private boolean domainActive = false;
    private boolean crystalOverdriveActive = false;
    private long lastShinraTime = 0L;

    public AbilityEngine(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void reset() {
        sovereignHitsRemaining.clear();
        corruptedCrystals.clear();
        domainActive = false;
        crystalOverdriveActive = false;
    }

    public boolean isDomainActive() { return domainActive; }
    public boolean isCrystalOverdriveActive() { return crystalOverdriveActive; }
    public boolean isUltimateSovereign(UUID id) { return sovereignHitsRemaining.containsKey(id); }

    /**
     * Spawns 4 Ultimate Endermen with infinite HP that only die after 40 hits.
     */
    public void spawnUltimateSovereigns(World world) {
        int hitsReq = plugin.getConfig().getInt("phase2.sovereign-hits-required", 40);
        for (int i = 0; i < 4; i++) {
            double angle = i * (Math.PI / 2.0) + 0.4;
            Location loc = new Location(world, Math.cos(angle) * 28, 75, Math.sin(angle) * 28);
            Location safeLoc = world.getHighestBlockAt(loc).getLocation().add(0.5, 1.5, 0.5);
            if (safeLoc.getY() < 40) safeLoc.setY(70);

            Enderman em = (Enderman) world.spawnEntity(safeLoc, EntityType.ENDERMAN);
            if (em.getAttribute(Attribute.SCALE) != null) {
                em.getAttribute(Attribute.SCALE).setBaseValue(1.55);
            }
            em.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024.0);
            em.setHealth(1024.0);
            em.setRemoveWhenFarAway(false);
            em.setCustomName("§5§lVOID SOVEREIGN §8[§c" + hitsReq + " Hits§8]");
            em.setCustomNameVisible(true);
            sovereignHitsRemaining.put(em.getUniqueId(), hitsReq);
        }
    }

    public void handleSovereignHit(Enderman em, Player attacker) {
        UUID id = em.getUniqueId();
        if (!sovereignHitsRemaining.containsKey(id)) return;

        int left = sovereignHitsRemaining.get(id) - 1;
        em.setHealth(1024.0); // Infinite HP until 40 hits reached
        em.getWorld().playSound(em.getLocation(), Sound.BLOCK_ANVIL_LAND, 1.2f, 1.6f);
        em.getWorld().spawnParticle(Particle.CRIT, em.getLocation().add(0, 1.5, 0), 15, 0.4, 0.6, 0.4, 0.1);

        if (left <= 0) {
            sovereignHitsRemaining.remove(id);
            em.getWorld().playSound(em.getLocation(), Sound.ENTITY_WITHER_DEATH, 2.5f, 0.8f);
            em.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, em.getLocation().add(0, 1, 0), 2);
            attacker.sendMessage("§5§l[!] §dYou shattered a VOID SOVEREIGN!");
            em.remove();
        } else {
            sovereignHitsRemaining.put(id, left);
            em.setCustomName("§5§lVOID SOVEREIGN §8[§c" + left + " Hits§8]");
        }
    }

    public void triggerRandomBossAbility(World world, EnderDragon dragon) {
        List<Player> targets = getSurvivalPlayers(world);
        if (targets.isEmpty()) return;

        int roll = random.nextInt(7);
        switch (roll) {
            case 0 -> castDragonBallBarrage(world, dragon, targets);
            case 1 -> castDragonBreathCarpet(world, dragon, targets);
            case 2 -> castAbyssalDomain(world, dragon, targets);
            case 3 -> castSingularityPull(world, dragon, targets);
            case 4 -> castFlashStep(world, dragon, targets);
            case 5 -> castWingBladeSlashes(world, dragon);
            case 6 -> castPersonalDomains(world, targets);
        }
    }

    // 1. Shooting a shit ton of Dragon Fireballs at players
    private void castDragonBallBarrage(World world, EnderDragon dragon, List<Player> targets) {
        world.playSound(dragon.getLocation(), Sound.ENTITY_ENDER_DRAGON_SHOOT, 5.0f, 0.6f);
        new BukkitRunnable() {
            int waves = 0;

            @Override
            public void run() {
                if (waves++ >= 5 || dragon.isDead()) {
                    cancel();
                    return;
                }
                for (Player p : targets) {
                    if (!p.getWorld().equals(world)) continue;
                    for (int i = 0; i < 3; i++) {
                        Location spawn = dragon.getLocation().add(random.nextInt(8) - 4, -2, random.nextInt(8) - 4);
                        Vector dir = p.getLocation().add(random.nextInt(6) - 3, 1, random.nextInt(6) - 3)
                                .toVector().subtract(spawn.toVector()).normalize().multiply(1.45);
                        DragonFireball fb = (DragonFireball) world.spawnEntity(spawn, EntityType.DRAGON_FIREBALL);
                        fb.setShooter(dragon);
                        fb.setDirection(dir);
                        fb.setVelocity(dir);
                    }
                }
                world.playSound(dragon.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 4.0f, 0.5f);
            }
        }.runTaskTimer(plugin, 0L, 8L);
    }

    // 2. A lot of Dragon's Breath all over the place
    private void castDragonBreathCarpet(World world, EnderDragon dragon, List<Player> targets) {
        world.playSound(dragon.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 5.0f, 0.7f);
        for (int i = 0; i < 16; i++) {
            Player anchor = targets.get(random.nextInt(targets.size()));
            Location spot = anchor.getLocation().clone().add(random.nextInt(26) - 13, 0, random.nextInt(26) - 13);
            spot = world.getHighestBlockAt(spot).getLocation().add(0.5, 1.0, 0.5);

            AreaEffectCloud cloud = (AreaEffectCloud) world.spawnEntity(spot, EntityType.AREA_EFFECT_CLOUD);
            cloud.setParticle(Particle.DRAGON_BREATH);
            cloud.setRadius(4.2f);
            cloud.setDuration(160); // 8 seconds
            cloud.setSource(dragon);
            cloud.addCustomEffect(new PotionEffect(PotionEffectType.INSTANT_DAMAGE, 1, 1), true);
            cloud.addCustomEffect(new PotionEffect(PotionEffectType.WITHER, 80, 1), true);
        }
    }

    // 3. Domain Expansion: Abyssal Horizon
    private void castAbyssalDomain(World world, EnderDragon dragon, List<Player> targets) {
        if (domainActive) return;
        domainActive = true;

        plugin.getBossManager().getBossBar().setTitle("§5§lDOMAIN EXPANSION: ABYSSAL HORIZON");
        plugin.getBossManager().getBossBar().setColor(BarColor.PURPLE);

        for (Player p : targets) {
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 4.0f, 0.35f);
            p.playSound(p.getLocation(), Sound.AMBIENT_CAVE, 4.0f, 0.5f);
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 300, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 80, 0));
            p.sendTitle("§5§lDOMAIN EXPANSION", "§8Abyssal Horizon", 5, 45, 10);
        }

        // Make all Endermen hyper-aggressive onto players
        for (Enderman em : world.getEntitiesByClass(Enderman.class)) {
            Player nearest = targets.get(random.nextInt(targets.size()));
            em.setTarget(nearest);
            em.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 300, 2));
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> domainActive = false, 300L);
    }

    // 4. Temporary Personal Domains (Traps each player in a temporary obsidian/void cage)
    private void castPersonalDomains(World world, List<Player> targets) {
        for (Player p : targets) {
            p.playSound(p.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 3.0f, 0.4f);
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 140, 0));
            p.sendMessage("§5§l[DOMAIN] §dYou have been sealed inside a temporary Void Cage!");

            Location center = p.getLocation().getBlock().getLocation();
            List<Location> placedBlocks = new ArrayList<>();
            int r = 4;
            for (int x = -r; x <= r; x++) {
                for (int y = -1; y <= r + 1; y++) {
                    for (int z = -r; z <= r; z++) {
                        boolean shell = Math.abs(x) == r || Math.abs(z) == r || y == -1 || y == r + 1;
                        if (!shell) continue;
                        Location bLoc = center.clone().add(x, y, z);
                        if (bLoc.getBlock().getType().isAir()) {
                            bLoc.getBlock().setType(Material.CRYING_OBSIDIAN, false);
                            placedBlocks.add(bLoc);
                        }
                    }
                }
            }

            // Spawn 1 shadow enderman inside with them & dissolve cage after 7 seconds
            Enderman shade = (Enderman) world.spawnEntity(center.clone().add(2, 0.5, 2), EntityType.ENDERMAN);
            shade.setCustomName("§8Domain Phantom");
            shade.setTarget(p);

            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (Location loc : placedBlocks) {
                    if (loc.getBlock().getType() == Material.CRYING_OBSIDIAN) {
                        loc.getBlock().setType(Material.AIR, false);
                    }
                }
                if (!shade.isDead()) shade.remove();
            }, 140L);
        }
    }

    // 5. Shinra Tensei (Almighty Push when crowding fountain)
    public void checkFountainCrowding(World world, EnderDragon dragon) {
        if (System.currentTimeMillis() - lastShinraTime < 15000L) return;
        Location fountain = new Location(world, 0.5, 65.0, 0.5);
        long nearby = getSurvivalPlayers(world).stream()
                .filter(p -> p.getLocation().distanceSquared(fountain) <= 14 * 14)
                .count();

        if (nearby >= 2 || (nearby == 1 && random.nextInt(6) == 0)) {
            lastShinraTime = System.currentTimeMillis();
            world.playSound(fountain, Sound.ENTITY_WARDEN_SONIC_BOOM, 6.0f, 0.45f);
            world.playSound(fountain, Sound.ENTITY_GENERIC_EXPLODE, 5.0f, 0.5f);
            world.spawnParticle(Particle.SONIC_BOOM, fountain.clone().add(0, 2, 0), 12, 4, 2, 4, 0.1);
            world.spawnParticle(Particle.CLOUD, fountain.clone().add(0, 1, 0), 120, 6, 1, 6, 0.4);

            for (Player p : getSurvivalPlayers(world)) {
                if (p.getLocation().distanceSquared(fountain) <= 22 * 22) {
                    Vector push = p.getLocation().toVector().subtract(fountain.toVector());
                    push.setY(0);
                    if (push.lengthSquared() < 0.01) push = new Vector(1, 0, 0);
                    push.normalize();
                    Location dest = p.getLocation().clone().add(push.multiply(28)).add(0, 3, 0);
                    p.teleport(dest);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 60, 0));
                    p.sendTitle("§f§lSHINRA TENSEI", "§7Almighty Push!", 2, 25, 8);
                }
            }
        }
    }

    // 6. Singularity Pull (Chibaku Tensei — pure Levitation + Slow Falling, ZERO player velocity edits)
    private void castSingularityPull(World world, EnderDragon dragon, List<Player> targets) {
        Location core = new Location(world, 0.5, 98.0, 0.5);
        world.playSound(core, Sound.BLOCK_BEACON_DEACTIVATE, 6.0f, 0.4f);

        for (Player p : targets) {
            p.sendTitle("§5§lCHIBAKU TENSEI", "§dGravity is collapsing!", 5, 40, 10);
            // Levitation amplifier 7 pulls players rapidly upward for 3 seconds (60 ticks)
            p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 60, 7, false, true));
        }

        // Visual black hole core particles
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t += 5;
                world.spawnParticle(Particle.SQUID_INK, core, 80, 3.5, 3.5, 3.5, 0.05);
                world.spawnParticle(Particle.REVERSE_PORTAL, core, 100, 5.0, 5.0, 5.0, 0.2);
                if (t >= 60) {
                    cancel();
                    world.playSound(core, Sound.ENTITY_WARDEN_SONIC_BOOM, 6.0f, 0.4f);
                    // Drop them cleanly without velocity glitches; brief Slow Falling prevents instant Void clip
                    for (Player p : targets) {
                        p.removePotionEffect(PotionEffectType.LEVITATION);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 35, 0));
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    // 7. Flash Step (Sonído / Shunpo)
    private void castFlashStep(World world, EnderDragon dragon, List<Player> targets) {
        Player victim = targets.get(random.nextInt(targets.size()));
        world.spawnParticle(Particle.PORTAL, dragon.getLocation(), 120, 3, 3, 3, 0.5);
        world.playSound(dragon.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 5.0f, 0.4f);

        Vector behind = victim.getLocation().getDirection().setY(0).normalize().multiply(-5);
        Location strikeLoc = victim.getLocation().clone().add(behind).add(0, 2.5, 0);
        dragon.teleport(strikeLoc);

        world.playSound(strikeLoc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 5.0f, 0.5f);
        world.playSound(strikeLoc, Sound.ITEM_SHIELD_BREAK, 4.0f, 0.7f);
        world.spawnParticle(Particle.SWEEP_ATTACK, victim.getLocation().add(0, 1.2, 0), 8, 1.5, 1.0, 1.5, 0.1);

        // Disable shield for 5s (100 ticks) & deal 5-tap damage
        victim.setCooldown(Material.SHIELD, 100);
        applyFiveTapDamage(victim, dragon);
        victim.sendMessage("§4§l[FLASH STEP] §cYour shield was shattered for 5 seconds!");
    }

    // 8. Wing-Blade Wind Slashes (4 directional crescent arcs)
    private void castWingBladeSlashes(World world, EnderDragon dragon) {
        Location origin = dragon.getLocation().clone();
        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_FLAP, 5.0f, 0.5f);
        Vector[] dirs = {
                new Vector(1, 0, 0),
                new Vector(-1, 0, 0),
                new Vector(0, 0, 1),
                new Vector(0, 0, -1)
        };

        new BukkitRunnable() {
            int step = 0;

            @Override
            public void run() {
                step += 2;
                if (step > 36) {
                    cancel();
                    return;
                }
                for (Vector d : dirs) {
                    Location wave = origin.clone().add(d.clone().multiply(step));
                    Location ground = world.getHighestBlockAt(wave).getLocation().add(0, 1.2, 0);
                    world.spawnParticle(Particle.SWEEP_ATTACK, ground, 6, 2.5, 0.3, 2.5, 0);
                    world.spawnParticle(Particle.CLOUD, ground, 10, 2.5, 0.2, 2.5, 0.05);

                    for (Player p : getSurvivalPlayers(world)) {
                        if (p.getLocation().distanceSquared(ground) <= 3.2 * 3.2) {
                            applyFiveTapDamage(p, dragon);
                        }
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    // 9. Crystal Overdrive (Triggered when a crystal is destroyed in Phase 2)
    public void triggerCrystalOverdrive(World world, Location crystalLoc) {
        crystalOverdriveActive = true;
        world.playSound(crystalLoc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 5.0f, 0.5f);
        world.strikeLightningEffect(crystalLoc);

        for (Player p : getSurvivalPlayers(world)) {
            p.sendTitle("§6§lCRYSTAL OVERDRIVE", "§cThe Dragon absorbs the shattered energy!", 5, 40, 10);
        }

        // Respawn a temporary Corrupted Crystal after 8 seconds that fires Guardian lasers
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            EnderCrystal corrupted = (EnderCrystal) world.spawnEntity(crystalLoc, EntityType.END_CRYSTAL);
            corrupted.setCustomName("§c§lCORRUPTED CRYSTAL");
            corrupted.setCustomNameVisible(true);
            corruptedCrystals.add(corrupted.getUniqueId());

            new BukkitRunnable() {
                int ticks = 0;

                @Override
                public void run() {
                    ticks += 10;
                    if (corrupted.isDead() || ticks >= 240) {
                        corruptedCrystals.remove(corrupted.getUniqueId());
                        if (!corrupted.isDead()) corrupted.remove();
                        cancel();
                        return;
                    }
                    for (Player p : getSurvivalPlayers(world)) {
                        if (p.getLocation().distanceSquared(corrupted.getLocation()) <= 24 * 24) {
                            corrupted.setBeamTarget(p.getLocation().getBlock().getLocation());
                            p.damage(3.0);
                            world.playSound(p.getLocation(), Sound.ENTITY_GUARDIAN_ATTACK, 1.5f, 0.6f);
                            break;
                        }
                    }
                }
            }.runTaskTimer(plugin, 0L, 10L);
        }, 160L);
    }

    /**
     * Strictly 5-taps any player regardless of armor or enchantments.
     */
    public void applyFiveTapDamage(Player player, Entity source) {
        int hitsToKill = plugin.getConfig().getInt("phase2.hits-to-kill-player", 5);
        double maxHp = player.getAttribute(Attribute.MAX_HEALTH).getValue();
        double exactDamage = (maxHp / hitsToKill) + 0.25;

        double newHp = player.getHealth() - exactDamage;
        player.playHurtAnimation(0);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.5f, 0.7f);

        if (newHp <= 0.0) {
            player.setHealth(0.0);
        } else {
            player.setHealth(newHp);
        }
    }

    private List<Player> getSurvivalPlayers(World world) {
        List<Player> list = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
                list.add(p);
            }
        }
        return list;
    }
}
