package com.jerinex.dragonboss;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.DragonFireball;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class AbilityEngine {

    private final DragonBossPlugin plugin;
    private final BossManager bossManager;

    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> counterCooldowns = new HashMap<>();
    private final Map<UUID, Long> wardenCooldowns = new HashMap<>();
    private final Map<UUID, Long> levitationCooldowns = new HashMap<>();
    private final Map<UUID, Integer> lastAbilityByDragon = new HashMap<>();
    private final Map<UUID, Boolean> gravityModeToggle = new HashMap<>();
    private final Set<UUID> activeApocalypseRain = new HashSet<>();
    private final Set<UUID> spawnedWeakWardens = new HashSet<>();
    private final Map<Location, Material> sculkedBlocks = new HashMap<>();

    public AbilityEngine(DragonBossPlugin plugin, BossManager bossManager) {
        this.plugin = plugin;
        this.bossManager = bossManager;
    }

    public void tickDragon(EnderDragon dragon) {
        World world = dragon.getWorld();
        Location origin = dragon.getLocation();

        List<Player> targets = getPlayersWithin200Blocks(world, origin);
        if (targets.isEmpty()) {
            return;
        }

        boolean unleashed = bossManager.isUnleashed(dragon.getUniqueId());
        double hpRatio = dragon.getHealth() / Math.max(1.0, bossManager.getMaxHealth(dragon));

        // Final Desperation Ultimate: When dragon is <= 10% HP (after its heal was already used),
        // continuously rain Dragon Fireballs + deal 0.5 damage/sec until the dragon dies.
        double apocalypseRatio = plugin.getConfig().getDouble("boss.apocalypse-rain-threshold-ratio", DragonBossPlugin.APOCALYPSE_RAIN_RATIO);
        if (unleashed && hpRatio <= apocalypseRatio) {
            ensureApocalypseFireballRain(dragon);
        }

        long now = System.currentTimeMillis();
        long nextAllowed = cooldowns.getOrDefault(dragon.getUniqueId(), 0L);

        long cooldownMs;
        if (unleashed) {
            cooldownMs = plugin.getConfig().getLong("abilities.unleashed-cooldown-ms", 1750L);
        } else if (hpRatio <= 0.65) {
            cooldownMs = plugin.getConfig().getLong("abilities.mid-cooldown-ms", 2600L);
        } else {
            cooldownMs = plugin.getConfig().getLong("abilities.early-cooldown-ms", 3400L);
        }

        if (now < nextAllowed) {
            return;
        }

        cooldowns.put(dragon.getUniqueId(), now + cooldownMs);

        int maxUnlockedPool;
        if (unleashed) {
            maxUnlockedPool = 10;
        } else if (hpRatio <= 0.65) {
            maxUnlockedPool = 4;
        } else {
            maxUnlockedPool = 2;
        }

        int abilityId = pickNextDistinctAbility(dragon, maxUnlockedPool, now);
        switch (abilityId) {
            case 0 -> castDragonFireballRain(dragon, targets);
            case 1 -> manipulateGravity(dragon, targets, now);
            case 2 -> fireVoidBeam(dragon, targets);
            case 3 -> unleashShinraPush(dragon, targets);
            case 4 -> summonWeakWardens(dragon, targets, now);
            case 5 -> corruptGroundWithSculk(dragon, targets);
            case 6 -> blinkAndSlam(dragon, targets);
            case 7 -> castMeteorStarfall(dragon, targets);
            case 8 -> castCrimsonLightningCage(dragon, targets);
            default -> castAbyssalDomainPulse(dragon, targets);
        }
    }

    private int pickNextDistinctAbility(EnderDragon dragon, int poolSize, long now) {
        UUID dragonId = dragon.getUniqueId();
        if (poolSize <= 1) {
            return 0;
        }

        long wardenCd = plugin.getConfig().getLong("abilities.weak-warden-cooldown-ms", 14000L);
        long levitationCd = plugin.getConfig().getLong("abilities.levitation-cooldown-ms", 13000L);

        List<Integer> candidates = new ArrayList<>();
        int last = lastAbilityByDragon.getOrDefault(dragonId, -1);

        for (int i = 0; i < poolSize; i++) {
            if (i == last) {
                continue;
            }
            // Gate Weak Wardens (4) and Levitation (1 when zeroG is next) behind dedicated longer cooldowns
            if (i == 4 && now < wardenCooldowns.getOrDefault(dragonId, 0L)) {
                continue;
            }
            if (i == 1 && !gravityModeToggle.getOrDefault(dragonId, false)
                    && now < levitationCooldowns.getOrDefault(dragonId, 0L)) {
                continue;
            }
            candidates.add(i);
        }

        if (candidates.isEmpty()) {
            candidates.add(0);
        }

        int chosen = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        lastAbilityByDragon.put(dragonId, chosen);

        if (chosen == 4) {
            wardenCooldowns.put(dragonId, now + wardenCd);
        }
        if (chosen == 1 && !gravityModeToggle.getOrDefault(dragonId, false)) {
            levitationCooldowns.put(dragonId, now + levitationCd);
        }
        return chosen;
    }

    /**
     * Continuous Apocalypse Fireball Rain when dragon is <= 10% HP until death.
     * Rains DragonFireballs continuously and deals 0.5 damage per second to players within 200 blocks.
     */
    private void ensureApocalypseFireballRain(EnderDragon dragon) {
        UUID id = dragon.getUniqueId();
        if (!activeApocalypseRain.add(id)) {
            return;
        }

        Location origin = dragon.getLocation();
        if (origin.getWorld() != null) {
            origin.getWorld().playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 40.0f, 0.55f);
            origin.getWorld().playSound(origin, Sound.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 30.0f, 0.6f);
        }

        // 1. Continuous fireball rain every 6 ticks until dragon dies
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead()) {
                    activeApocalypseRain.remove(id);
                    cancel();
                    return;
                }

                World world = dragon.getWorld();
                Location currentOrigin = dragon.getLocation();
                List<Player> targets = getPlayersWithin200Blocks(world, currentOrigin);

                for (Player target : targets) {
                    double offsetX = ThreadLocalRandom.current().nextDouble(-6.0, 6.0);
                    double offsetZ = ThreadLocalRandom.current().nextDouble(-6.0, 6.0);
                    Location spawnLoc = target.getLocation().clone().add(offsetX, 18.0, offsetZ);

                    if (!isWithin200Blocks(currentOrigin, spawnLoc)) {
                        spawnLoc = target.getLocation().clone().add(0, 11.0, 0);
                    }

                    Vector fastDown = new Vector(
                            ThreadLocalRandom.current().nextDouble(-0.2, 0.2),
                            -2.75,
                            ThreadLocalRandom.current().nextDouble(-0.2, 0.2)
                    );

                    DragonFireball fb = world.spawn(spawnLoc, DragonFireball.class, fireball -> {
                        fireball.setShooter(dragon);
                        fireball.setDirection(fastDown);
                        fireball.setVelocity(fastDown);
                    });

                    trackFireballTouch(dragon, fb);
                    world.spawnParticle(Particle.DRAGON_BREATH, fb.getLocation(), 8, 0.25, 0.25, 0.25, 0.03);
                }
            }
        }.runTaskTimer(plugin, 0L, 6L);

        // 2. Continuous 0.5 damage per second (every 20 ticks) until dragon dies
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead()) {
                    activeApocalypseRain.remove(id);
                    cancel();
                    return;
                }

                World world = dragon.getWorld();
                Location currentOrigin = dragon.getLocation();
                for (Player target : getPlayersWithin200Blocks(world, currentOrigin)) {
                    target.damage(0.5, dragon);
                    world.spawnParticle(Particle.DRAGON_BREATH, target.getLocation().add(0, 1.0, 0), 8, 0.4, 0.5, 0.4, 0.02);
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void onDragonStruckByPlayer(EnderDragon dragon, Player attacker, double damageDealt) {
        if (!isWithin200Blocks(dragon.getLocation(), attacker.getLocation())) {
            return;
        }

        long now = System.currentTimeMillis();
        long nextCounter = counterCooldowns.getOrDefault(dragon.getUniqueId(), 0L);
        if (now < nextCounter) {
            return;
        }

        if (attacker.isGliding() || attacker.getLocation().getY() - dragon.getLocation().getY() > 7.5) {
            counterCooldowns.put(dragon.getUniqueId(), now + 1000L);
            attacker.setGliding(false);
            attacker.setVelocity(new Vector(0, -2.2, 0));
            attacker.damage(6.0, dragon);
            attacker.setCooldown(Material.SHIELD, 100);
            attacker.getWorld().spawnParticle(Particle.SONIC_BOOM, attacker.getLocation().add(0, 1, 0), 2);
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 16.0f, 0.75f);
            return;
        }

        if (damageDealt >= 14.0) {
            counterCooldowns.put(dragon.getUniqueId(), now + 1100L);
            Vector away = attacker.getLocation().toVector().subtract(dragon.getLocation().toVector());
            if (away.lengthSquared() < 0.0001) {
                away = new Vector(1, 0.5, 0);
            } else {
                away.normalize();
            }
            away.setY(0.8);
            attacker.setVelocity(attacker.getVelocity().add(away.multiply(1.75)));
            attacker.setCooldown(Material.SHIELD, 80);
            attacker.getWorld().spawnParticle(Particle.EXPLOSION, attacker.getLocation().add(0, 1, 0), 2);
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 14.0f, 0.8f);
        }
    }

    private void castDragonFireballRain(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 25.0f, 0.7f);
        world.playSound(origin, Sound.ENTITY_BLAZE_SHOOT, SoundCategory.HOSTILE, 20.0f, 0.65f);

        new BukkitRunnable() {
            int waves = 0;

            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead() || waves >= 5) {
                    cancel();
                    return;
                }
                waves++;

                Location currentOrigin = dragon.getLocation();
                for (Player target : targets) {
                    if (!target.isOnline() || target.isDead() || !isWithin200Blocks(currentOrigin, target.getLocation())) {
                        continue;
                    }

                    for (int i = 0; i < 2; i++) {
                        double offsetX = ThreadLocalRandom.current().nextDouble(-4.5, 4.5);
                        double offsetZ = ThreadLocalRandom.current().nextDouble(-4.5, 4.5);
                        Location spawnLoc = target.getLocation().clone().add(offsetX, 18.0, offsetZ);

                        if (!isWithin200Blocks(currentOrigin, spawnLoc)) {
                            spawnLoc = target.getLocation().clone().add(0, 11.0, 0);
                        }

                        Vector fastDown = new Vector(
                                ThreadLocalRandom.current().nextDouble(-0.15, 0.15),
                                -2.65,
                                ThreadLocalRandom.current().nextDouble(-0.15, 0.15)
                        );

                        DragonFireball fireball = world.spawn(spawnLoc, DragonFireball.class, fb -> {
                            fb.setShooter(dragon);
                            fb.setDirection(fastDown);
                            fb.setVelocity(fastDown);
                        });

                        trackFireballTouch(dragon, fireball);

                        world.spawnParticle(Particle.DRAGON_BREATH, fireball.getLocation(), 12, 0.25, 0.25, 0.25, 0.03);
                        world.spawnParticle(Particle.FLAME, fireball.getLocation(), 6, 0.15, 0.15, 0.15, 0.02);
                    }
                    target.playSound(target.getLocation(), Sound.ENTITY_ENDER_DRAGON_SHOOT, SoundCategory.HOSTILE, 15.0f, 0.9f);
                }
            }
        }.runTaskTimer(plugin, 0L, 4L);
    }

    private void trackFireballTouch(EnderDragon dragon, DragonFireball fireball) {
        new BukkitRunnable() {
            int life = 0;

            @Override
            public void run() {
                if (!fireball.isValid() || fireball.isDead() || !dragon.isValid() || dragon.isDead() || life++ > 45) {
                    cancel();
                    return;
                }

                Vector vel = fireball.getVelocity();
                if (vel.getY() > -2.2) {
                    fireball.setVelocity(new Vector(vel.getX(), -2.65, vel.getZ()));
                }

                Location fbLoc = fireball.getLocation();
                World w = fbLoc.getWorld();
                if (w == null) {
                    cancel();
                    return;
                }

                w.spawnParticle(Particle.DRAGON_BREATH, fbLoc, 4, 0.15, 0.15, 0.15, 0.01);

                for (Player p : w.getPlayers()) {
                    if (!p.isOnline() || p.isDead()) {
                        continue;
                    }
                    if (!isWithin200Blocks(dragon.getLocation(), p.getLocation())) {
                        continue;
                    }
                    if (p.getLocation().add(0, 1.0, 0).distanceSquared(fbLoc) <= 2.35 * 2.35) {
                        p.damage(1.0, dragon);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 300, 1, false, true, true));
                        w.spawnParticle(Particle.DRAGON_BREATH, fbLoc, 25, 0.6, 0.6, 0.6, 0.06);
                        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 10.0f, 1.1f);
                        fireball.remove();
                        cancel();
                        return;
                    }
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void manipulateGravity(EnderDragon dragon, List<Player> targets, long now) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        boolean zeroG = !gravityModeToggle.getOrDefault(dragon.getUniqueId(), false);
        gravityModeToggle.put(dragon.getUniqueId(), zeroG);

        world.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 25.0f, zeroG ? 1.2f : 0.55f);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }

            if (zeroG) {
                target.setGliding(false);
                target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 55, 1, false, true, true));
                target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 200, 0, false, true, true));
                startLevitationVenomBleed(dragon, target);

                world.spawnParticle(Particle.END_ROD, target.getLocation().add(0, 1, 0), 30, 0.7, 0.9, 0.7, 0.04);
                world.spawnParticle(Particle.ITEM_SLIME, target.getLocation().add(0, 1, 0), 20, 0.5, 0.6, 0.5, 0.05);
                target.playSound(target.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.HOSTILE, 15.0f, 1.25f);
            } else {
                target.removePotionEffect(PotionEffectType.LEVITATION);
                target.setGliding(false);
                target.setVelocity(new Vector(0, -2.25, 0));
                target.damage(6.0, dragon);
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 2, false, true, true));
                world.spawnParticle(Particle.EXPLOSION, target.getLocation(), 3, 0.5, 0.3, 0.5, 0.02);
                target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 16.0f, 0.65f);
            }
        }
    }

    private void startLevitationVenomBleed(EnderDragon dragon, Player target) {
        new BukkitRunnable() {
            int seconds = 0;

            @Override
            public void run() {
                if (!target.isOnline() || target.isDead() || !dragon.isValid() || dragon.isDead() || seconds >= 10) {
                    cancel();
                    return;
                }
                if (!isWithin200Blocks(dragon.getLocation(), target.getLocation())) {
                    cancel();
                    return;
                }
                seconds++;
                double nextHealth = Math.max(0.0, target.getHealth() - 1.0);
                target.setHealth(nextHealth);
                target.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, target.getLocation().add(0, 1.2, 0), 6, 0.35, 0.4, 0.35, 0.01);
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    private void fireVoidBeam(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        Player focus = targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
        if (!isWithin200Blocks(origin, focus.getLocation())) {
            return;
        }

        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 25.0f, 0.65f);
        world.spawnParticle(Particle.DRAGON_BREATH, origin.clone().add(0, -1, 0), 90, 1.5, 1.5, 1.5, 0.08);

        Location targetLoc = focus.getLocation().add(0, 1.0, 0);
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead() || ticks >= 12) {
                    cancel();
                    return;
                }
                ticks++;

                Location start = dragon.getLocation().add(0, -1.2, 0);
                Vector delta = targetLoc.toVector().subtract(start.toVector());
                double len = Math.min(delta.length(), 200.0);
                if (len <= 0.5) {
                    cancel();
                    return;
                }

                Vector dir = delta.normalize();
                for (double d = 0; d <= len; d += 0.75) {
                    Location pt = start.clone().add(dir.clone().multiply(d));
                    if (!isWithin200Blocks(dragon.getLocation(), pt)) {
                        break;
                    }
                    world.spawnParticle(Particle.END_ROD, pt, 2, 0.1, 0.1, 0.1, 0.01);
                    world.spawnParticle(Particle.DRAGON_BREATH, pt, 3, 0.18, 0.18, 0.18, 0.02);
                    if (((int) d) % 6 == 0) {
                        world.spawnParticle(Particle.SONIC_BOOM, pt, 1);
                    }
                }

                if (ticks % 3 == 0 && isWithin200Blocks(dragon.getLocation(), focus.getLocation()) && !focus.isDead()) {
                    focus.damage(6.0, dragon);
                    focus.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, true, true));
                    focus.playSound(focus.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 12.0f, 0.85f);
                }
            }
        }.runTaskTimer(plugin, 3L, 2L);
    }

    private void unleashShinraPush(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.spawnParticle(Particle.SONIC_BOOM, origin, 10, 2.5, 2.5, 2.5, 0.05);
        world.spawnParticle(Particle.FLASH, origin, 4, 1.2, 1.2, 1.2, 0.0);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            Vector push = target.getLocation().toVector().subtract(origin.toVector());
            if (push.lengthSquared() < 0.0001) {
                push = new Vector(1, 0.6, 0);
            } else {
                push.normalize();
            }
            push.setY(Math.max(0.7, push.getY() + 0.55));
            target.setVelocity(target.getVelocity().add(push.multiply(2.25)));
            target.damage(7.0, dragon);
            target.setCooldown(Material.SHIELD, 80);
            target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 22.0f, 0.65f);
            target.playSound(target.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 16.0f, 0.6f);
        }
    }

    private void summonWeakWardens(EnderDragon dragon, List<Player> targets, long now) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        double wardenHp = plugin.getConfig().getDouble("abilities.weak-warden-health", 55.0);
        double wardenDamage = plugin.getConfig().getDouble("abilities.weak-warden-damage", 7.0);

        world.playSound(origin, Sound.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 25.0f, 0.7f);
        world.spawnParticle(Particle.SCULK_SOUL, origin, 60, 3.0, 2.0, 3.0, 0.06);

        List<Player> shuffled = new ArrayList<>(targets);
        Collections.shuffle(shuffled);
        int maxWardens = Math.min(2, shuffled.size());

        for (int i = 0; i < maxWardens; i++) {
            Player target = shuffled.get(i);
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }

            Location spawnLoc = target.getLocation().clone().add(
                    ThreadLocalRandom.current().nextDouble(-4.0, 4.0),
                    0.0,
                    ThreadLocalRandom.current().nextDouble(-4.0, 4.0)
            );
            spawnLoc.setY(world.getHighestBlockYAt(spawnLoc) + 1.0);

            if (!isWithin200Blocks(origin, spawnLoc)) {
                continue;
            }

            Warden warden = world.spawn(spawnLoc, Warden.class, w -> {
                AttributeInstance maxHpAttr = w.getAttribute(Attribute.MAX_HEALTH);
                if (maxHpAttr != null) {
                    maxHpAttr.setBaseValue(wardenHp);
                }
                w.setHealth(Math.min(wardenHp, w.getHealth()));

                AttributeInstance atkAttr = w.getAttribute(Attribute.ATTACK_DAMAGE);
                if (atkAttr != null) {
                    atkAttr.setBaseValue(wardenDamage);
                }
                w.setAnger(target, 150);
            });

            spawnedWeakWardens.add(warden.getUniqueId());
            world.spawnParticle(Particle.SONIC_BOOM, spawnLoc.clone().add(0, 1.5, 0), 1);
            target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_EMERGE, SoundCategory.HOSTILE, 16.0f, 0.85f);
        }
    }

    private void corruptGroundWithSculk(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.BLOCK_SCULK_SPREAD, SoundCategory.HOSTILE, 25.0f, 0.7f);
        world.playSound(origin, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 20.0f, 0.8f);

        int radius = 5;
        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }

            target.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0, false, true, true));

            Location center = target.getLocation();
            int baseX = center.getBlockX();
            int baseY = center.getBlockY() - 1;
            int baseZ = center.getBlockZ();

            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if ((dx * dx) + (dz * dz) > radius * radius) {
                        continue;
                    }
                    Block block = world.getBlockAt(baseX + dx, baseY, baseZ + dz);
                    if (!isWithin200Blocks(origin, block.getLocation())) {
                        continue;
                    }

                    Material type = block.getType();
                    if (type == Material.END_STONE || type == Material.STONE || type == Material.DEEPSLATE || type == Material.DIRT || type == Material.GRASS_BLOCK) {
                        Location key = block.getLocation();
                        sculkedBlocks.putIfAbsent(key, type);
                        block.setType(Material.SCULK, false);
                        world.spawnParticle(Particle.SCULK_CHARGE_POP, key.clone().add(0.5, 1.1, 0.5), 2, 0.2, 0.1, 0.2, 0.01);
                    }
                }
            }
        }
    }

    private void blinkAndSlam(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        Player focus = targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
        if (!isWithin200Blocks(origin, focus.getLocation())) {
            return;
        }

        Location blinkDest = focus.getLocation().clone().add(
                ThreadLocalRandom.current().nextDouble(-4.0, 4.0),
                3.5,
                ThreadLocalRandom.current().nextDouble(-4.0, 4.0)
        );
        if (!isWithin200Blocks(origin, blinkDest)) {
            return;
        }

        world.spawnParticle(Particle.PORTAL, origin, 90, 2.0, 2.0, 2.0, 0.3);
        world.playSound(origin, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.HOSTILE, 20.0f, 0.6f);

        dragon.teleport(blinkDest);

        world.spawnParticle(Particle.SONIC_BOOM, blinkDest, 4, 1.2, 1.2, 1.2, 0.05);
        world.spawnParticle(Particle.EXPLOSION, blinkDest, 5, 1.5, 1.0, 1.5, 0.05);
        world.playSound(blinkDest, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 20.0f, 0.75f);

        for (Player target : targets) {
            if (!isWithin200Blocks(blinkDest, target.getLocation())) {
                continue;
            }
            if (target.getLocation().distanceSquared(blinkDest) <= 13.0 * 13.0) {
                target.damage(8.5, dragon);
                target.setCooldown(Material.SHIELD, 80);
                Vector knock = target.getLocation().toVector().subtract(blinkDest.toVector()).normalize().multiply(1.65);
                knock.setY(0.7);
                target.setVelocity(target.getVelocity().add(knock));
            }
        }
    }

    private void castMeteorStarfall(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 25.0f, 0.55f);
        Particle.DustOptions crimson = new Particle.DustOptions(Color.fromRGB(220, 20, 60), 2.0f);

        List<Location> strikeZones = new ArrayList<>();
        for (Player target : targets) {
            if (isWithin200Blocks(origin, target.getLocation())) {
                strikeZones.add(target.getLocation().clone());
            }
        }

        new BukkitRunnable() {
            int step = 0;

            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead()) {
                    cancel();
                    return;
                }
                step++;

                if (step <= 4) {
                    for (Location zone : strikeZones) {
                        if (!isWithin200Blocks(dragon.getLocation(), zone)) {
                            continue;
                        }
                        for (int a = 0; a < 24; a++) {
                            double rad = (2.0 * Math.PI * a) / 24.0;
                            Location ring = zone.clone().add(Math.cos(rad) * 3.5, 0.2, Math.sin(rad) * 3.5);
                            world.spawnParticle(Particle.DUST, ring, 1, 0, 0, 0, 0, crimson);
                        }
                    }
                    return;
                }

                for (Location zone : strikeZones) {
                    if (!isWithin200Blocks(dragon.getLocation(), zone)) {
                        continue;
                    }
                    Location skyDrop = zone.clone().add(0, 18.0, 0);
                    if (!isWithin200Blocks(dragon.getLocation(), skyDrop)) {
                        skyDrop = zone.clone().add(0, 10.0, 0);
                    }

                    FallingBlock meteor = world.spawnFallingBlock(skyDrop, Material.MAGMA_BLOCK.createBlockData());
                    meteor.setDropItem(false);
                    meteor.setVelocity(new Vector(0, -1.8, 0));

                    world.spawnParticle(Particle.FLAME, skyDrop, 45, 1.0, 1.0, 1.0, 0.08);
                    world.spawnParticle(Particle.LAVA, skyDrop, 20, 0.8, 0.8, 0.8, 0.05);

                    for (Player p : getPlayersWithin200Blocks(world, dragon.getLocation())) {
                        if (p.getLocation().distanceSquared(zone) <= 4.5 * 4.5) {
                            p.damage(9.0, dragon);
                            p.setFireTicks(100);
                            p.setVelocity(p.getVelocity().add(new Vector(0, 0.75, 0)));
                        }
                    }
                    world.spawnParticle(Particle.EXPLOSION_EMITTER, zone, 1);
                    world.playSound(zone, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 18.0f, 0.6f);
                }
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 4L);
    }

    private void castCrimsonLightningCage(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.HOSTILE, 25.0f, 0.75f);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            Location center = target.getLocation();
            for (int i = 0; i < 4; i++) {
                double angle = (Math.PI / 2.0) * i;
                Location boltLoc = center.clone().add(Math.cos(angle) * 3.0, 0, Math.sin(angle) * 3.0);
                if (isWithin200Blocks(origin, boltLoc)) {
                    world.strikeLightningEffect(boltLoc);
                    world.spawnParticle(Particle.ELECTRIC_SPARK, boltLoc.clone().add(0, 1, 0), 25, 0.4, 1.2, 0.4, 0.1);
                }
            }
            target.damage(7.5, dragon);
            target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 120, 0, false, true, true));
            target.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, SoundCategory.HOSTILE, 15.0f, 0.8f);
        }
    }

    private void castAbyssalDomainPulse(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.ENTITY_WITHER_AMBIENT, SoundCategory.HOSTILE, 25.0f, 0.6f);
        world.playSound(origin, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 22.0f, 0.6f);

        for (int ring = 1; ring <= 4; ring++) {
            double r = ring * 4.5;
            for (int a = 0; a < 36; a++) {
                double rad = (2.0 * Math.PI * a) / 36.0;
                Location pt = origin.clone().add(Math.cos(rad) * r, 0.5, Math.sin(rad) * r);
                if (isWithin200Blocks(origin, pt)) {
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, pt, 2, 0.1, 0.1, 0.1, 0.02);
                    world.spawnParticle(Particle.PORTAL, pt, 3, 0.2, 0.3, 0.2, 0.05);
                }
            }
        }

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            target.damage(8.0, dragon);
            target.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0, false, true, true));
            target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 100, 1, false, true, true));
            world.spawnParticle(Particle.SWEEP_ATTACK, target.getLocation().add(0, 1.2, 0), 4, 0.6, 0.4, 0.6, 0.0);
            target.playSound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 16.0f, 0.65f);
        }
    }

    public List<Player> getPlayersWithin200Blocks(World world, Location origin) {
        if (world == null) {
            return List.of();
        }
        return world.getPlayers().stream()
                .filter(p -> p.isOnline() && !p.isDead() && isWithin200Blocks(origin, p.getLocation()))
                .toList();
    }

    public boolean isWithin200Blocks(Location origin, Location target) {
        if (origin.getWorld() == null || target.getWorld() == null || !origin.getWorld().equals(target.getWorld())) {
            return false;
        }
        return origin.distanceSquared(target) <= DragonBossPlugin.ABILITY_RADIUS_SQ;
    }

    public void clearDragon(UUID dragonId) {
        cooldowns.remove(dragonId);
        counterCooldowns.remove(dragonId);
        wardenCooldowns.remove(dragonId);
        levitationCooldowns.remove(dragonId);
        lastAbilityByDragon.remove(dragonId);
        gravityModeToggle.remove(dragonId);
        activeApocalypseRain.remove(dragonId);
    }

    public void clearAll() {
        cooldowns.clear();
        counterCooldowns.clear();
        wardenCooldowns.clear();
        levitationCooldowns.clear();
        lastAbilityByDragon.clear();
        gravityModeToggle.clear();
        activeApocalypseRain.clear();

        for (Map.Entry<Location, Material> entry : sculkedBlocks.entrySet()) {
            Location loc = entry.getKey();
            if (loc.getWorld() != null && loc.getBlock().getType() == Material.SCULK) {
                loc.getBlock().setType(entry.getValue(), false);
            }
        }
        sculkedBlocks.clear();

        for (World world : plugin.getServer().getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (spawnedWeakWardens.contains(entity.getUniqueId())) {
                    entity.remove();
                }
            }
        }
        spawnedWeakWardens.clear();
    }
}
