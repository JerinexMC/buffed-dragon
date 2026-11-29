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
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class AbilityEngine {

    private static final int ABILITY_COUNT = 7;

    private final DragonBossPlugin plugin;
    private final BossManager bossManager;

    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> counterCooldowns = new HashMap<>();
    private final Map<UUID, Integer> lastAbilityByDragon = new HashMap<>();
    private final Map<UUID, Boolean> gravityModeToggle = new HashMap<>();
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

        long now = System.currentTimeMillis();
        long nextAllowed = cooldowns.getOrDefault(dragon.getUniqueId(), 0L);
        long cooldownMs = plugin.getConfig().getLong("abilities.cooldown-ms", 2400L);

        if (now < nextAllowed) {
            return;
        }

        cooldowns.put(dragon.getUniqueId(), now + cooldownMs);

        int abilityIndex = pickNextDistinctAbility(dragon.getUniqueId());
        switch (abilityIndex) {
            case 0 -> castDragonFireballRain(dragon, targets);
            case 1 -> summonWeakWardens(dragon, targets);
            case 2 -> corruptGroundWithSculk(dragon, targets);
            case 3 -> manipulateGravity(dragon, targets);
            case 4 -> fireVoidBeam(dragon, targets);
            case 5 -> unleashShinraPush(dragon, targets);
            default -> blinkAndSlam(dragon, targets);
        }
    }

    private int pickNextDistinctAbility(UUID dragonId) {
        int last = lastAbilityByDragon.getOrDefault(dragonId, -1);
        int chosen = ThreadLocalRandom.current().nextInt(ABILITY_COUNT);
        if (chosen == last) {
            chosen = (chosen + 1) % ABILITY_COUNT;
        }
        lastAbilityByDragon.put(dragonId, chosen);
        return chosen;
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

        if (attacker.isGliding() || attacker.getLocation().getY() - dragon.getLocation().getY() > 8.0) {
            counterCooldowns.put(dragon.getUniqueId(), now + 1200L);
            attacker.setGliding(false);
            attacker.setVelocity(new Vector(0, -1.85, 0));
            attacker.damage(7.0, dragon);
            attacker.getWorld().spawnParticle(Particle.SONIC_BOOM, attacker.getLocation().add(0, 1, 0), 2);
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 15.0f, 0.75f);
            return;
        }

        if (damageDealt >= 14.0) {
            counterCooldowns.put(dragon.getUniqueId(), now + 1200L);
            Vector away = attacker.getLocation().toVector().subtract(dragon.getLocation().toVector());
            if (away.lengthSquared() < 0.0001) {
                away = new Vector(1, 0.5, 0);
            } else {
                away.normalize();
            }
            away.setY(0.75);
            attacker.setVelocity(attacker.getVelocity().add(away.multiply(1.6)));
            attacker.getWorld().spawnParticle(Particle.EXPLOSION, attacker.getLocation().add(0, 1, 0), 2);
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 12.0f, 0.8f);
        }
    }

    /**
     * 1. Dragon Fireball Rain: Rains DragonFireball projectiles from high above onto players within 200 blocks.
     */
    private void castDragonFireballRain(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 25.0f, 0.65f);
        world.playSound(origin, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 18.0f, 0.7f);

        new BukkitRunnable() {
            int waves = 0;

            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead() || waves >= 4) {
                    cancel();
                    return;
                }
                waves++;

                Location currentOrigin = dragon.getLocation();
                for (Player target : targets) {
                    if (!target.isOnline() || target.isDead() || !isWithin200Blocks(currentOrigin, target.getLocation())) {
                        continue;
                    }

                    double offsetX = ThreadLocalRandom.current().nextDouble(-6.0, 6.0);
                    double offsetZ = ThreadLocalRandom.current().nextDouble(-6.0, 6.0);
                    Location spawnLoc = target.getLocation().clone().add(offsetX, 24.0, offsetZ);

                    if (!isWithin200Blocks(currentOrigin, spawnLoc)) {
                        spawnLoc = target.getLocation().clone().add(0, 14.0, 0);
                    }

                    DragonFireball fireball = world.spawn(spawnLoc, DragonFireball.class, fb -> {
                        fb.setShooter(dragon);
                        fb.setDirection(new Vector(0, -1.25, 0));
                        fb.setVelocity(new Vector(0, -1.25, 0));
                    });

                    world.spawnParticle(Particle.DRAGON_BREATH, fireball.getLocation(), 20, 0.4, 0.4, 0.4, 0.04);
                    target.playSound(target.getLocation(), Sound.ENTITY_ENDER_DRAGON_SHOOT, SoundCategory.HOSTILE, 14.0f, 0.8f);
                }
            }
        }.runTaskTimer(plugin, 0L, 6L);
    }

    /**
     * 2. Weak Wardens: Summons low-HP, nerfed Wardens near targets within 200 blocks of the dragon.
     */
    private void summonWeakWardens(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        double wardenHp = plugin.getConfig().getDouble("abilities.weak-warden-health", 45.0);
        double wardenDamage = plugin.getConfig().getDouble("abilities.weak-warden-damage", 5.0);

        world.playSound(origin, Sound.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 25.0f, 0.7f);
        world.spawnParticle(Particle.SCULK_SOUL, origin, 60, 3.0, 2.0, 3.0, 0.05);

        int maxWardens = Math.min(3, targets.size());
        List<Player> shuffled = new ArrayList<>(targets);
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
            spawnLoc.setY(world.getHighestBlockYAt(spawnLoc));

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
            target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_EMERGE, SoundCategory.HOSTILE, 14.0f, 0.85f);
        }
    }

    /**
     * 3. Sculk Ground: Turns nearby surface blocks around targets (within 200 blocks of dragon) into Sculk temporarily.
     */
    private void corruptGroundWithSculk(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.BLOCK_SCULK_SPREAD, SoundCategory.HOSTILE, 25.0f, 0.7f);
        world.playSound(origin, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 18.0f, 0.8f);

        int radius = 5;
        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }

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

    /**
     * 4. Gravity Manipulation: Alternates between Zero-G float and Heavy Slam within 200 blocks of dragon.
     */
    private void manipulateGravity(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        boolean zeroG = !gravityModeToggle.getOrDefault(dragon.getUniqueId(), false);
        gravityModeToggle.put(dragon.getUniqueId(), zeroG);

        world.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 25.0f, zeroG ? 1.15f : 0.55f);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }

            if (zeroG) {
                target.setGliding(false);
                target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 55, 1, false, false, true));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 80, 0, false, false, true));
                world.spawnParticle(Particle.END_ROD, target.getLocation().add(0, 1, 0), 25, 0.6, 0.8, 0.6, 0.03);
                target.playSound(target.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.HOSTILE, 14.0f, 1.2f);
            } else {
                target.removePotionEffect(PotionEffectType.LEVITATION);
                target.setGliding(false);
                target.setVelocity(new Vector(0, -2.1, 0));
                target.damage(6.5, dragon);
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 2, false, false, true));
                world.spawnParticle(Particle.EXPLOSION, target.getLocation(), 2, 0.4, 0.2, 0.4, 0.02);
                target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 15.0f, 0.65f);
            }
        }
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
        world.spawnParticle(Particle.DRAGON_BREATH, origin.clone().add(0, -1, 0), 80, 1.5, 1.5, 1.5, 0.08);

        Location targetLoc = focus.getLocation().add(0, 1.0, 0);
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!dragon.isValid() || dragon.isDead() || ticks >= 10) {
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
                for (double d = 0; d <= len; d += 0.8) {
                    Location pt = start.clone().add(dir.clone().multiply(d));
                    if (!isWithin200Blocks(dragon.getLocation(), pt)) {
                        break;
                    }
                    world.spawnParticle(Particle.END_ROD, pt, 2, 0.1, 0.1, 0.1, 0.01);
                    world.spawnParticle(Particle.DRAGON_BREATH, pt, 3, 0.18, 0.18, 0.18, 0.02);
                }

                if (ticks % 3 == 0 && isWithin200Blocks(dragon.getLocation(), focus.getLocation()) && !focus.isDead()) {
                    focus.damage(5.5, dragon);
                    focus.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, false, true));
                    focus.playSound(focus.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 10.0f, 0.85f);
                }
            }
        }.runTaskTimer(plugin, 4L, 2L);
    }

    private void unleashShinraPush(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.spawnParticle(Particle.SONIC_BOOM, origin, 8, 2.0, 2.0, 2.0, 0.05);
        world.spawnParticle(Particle.FLASH, origin, 3, 1.0, 1.0, 1.0, 0.0);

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
            push.setY(Math.max(0.65, push.getY() + 0.5));
            target.setVelocity(target.getVelocity().add(push.multiply(2.1)));
            target.damage(7.0, dragon);
            target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 20.0f, 0.65f);
            target.playSound(target.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 15.0f, 0.6f);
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

        world.spawnParticle(Particle.PORTAL, origin, 70, 2.0, 2.0, 2.0, 0.25);
        world.playSound(origin, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.HOSTILE, 18.0f, 0.6f);

        dragon.teleport(blinkDest);

        world.spawnParticle(Particle.SONIC_BOOM, blinkDest, 3, 1.0, 1.0, 1.0, 0.05);
        world.spawnParticle(Particle.EXPLOSION, blinkDest, 4, 1.5, 1.0, 1.5, 0.05);
        world.playSound(blinkDest, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 18.0f, 0.75f);

        for (Player target : targets) {
            if (!isWithin200Blocks(blinkDest, target.getLocation())) {
                continue;
            }
            if (target.getLocation().distanceSquared(blinkDest) <= 12.0 * 12.0) {
                target.damage(8.0, dragon);
                Vector knock = target.getLocation().toVector().subtract(blinkDest.toVector()).normalize().multiply(1.5);
                knock.setY(0.65);
                target.setVelocity(target.getVelocity().add(knock));
            }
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
        lastAbilityByDragon.remove(dragonId);
        gravityModeToggle.remove(dragonId);
    }

    public void clearAll() {
        cooldowns.clear();
        counterCooldowns.clear();
        lastAbilityByDragon.clear();
        gravityModeToggle.clear();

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
