package com.jerinex.dragonboss;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class AbilityEngine {

    private final DragonBossPlugin plugin;
    private final BossManager bossManager;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> counterCooldowns = new HashMap<>();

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
        long cooldownMs = plugin.getConfig().getLong("abilities.cooldown-ms", 2500L);

        if (now < nextAllowed) {
            return;
        }

        cooldowns.put(dragon.getUniqueId(), now + cooldownMs);

        int roll = ThreadLocalRandom.current().nextInt(6);
        switch (roll) {
            case 0 -> fireVoidBeam(dragon, targets);
            case 1 -> unleashShinraPush(dragon, targets);
            case 2 -> castGravitySlam(dragon, targets);
            case 3 -> unleashBreathBarrage(dragon, targets);
            case 4 -> pullTowardDragon(dragon, targets);
            default -> blinkAndSlam(dragon, targets);
        }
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

        // Anti-Elytra / Anti-Mace aerial slam counter
        if (attacker.isGliding() || attacker.getLocation().getY() - dragon.getLocation().getY() > 8.0) {
            counterCooldowns.put(dragon.getUniqueId(), now + 1200L);
            attacker.setGliding(false);
            attacker.setVelocity(new Vector(0, -1.85, 0));
            attacker.damage(7.0, dragon);
            attacker.getWorld().spawnParticle(Particle.SONIC_BOOM, attacker.getLocation().add(0, 1, 0), 2);
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 15.0f, 0.75f);
            return;
        }

        // Heavy melee counter knockback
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

    private void castGravitySlam(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 20.0f, 0.55f);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            target.setGliding(false);
            target.setVelocity(new Vector(0, -1.95, 0));
            target.damage(7.5, dragon);
            target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 35, 0, false, false, true));
            world.spawnParticle(Particle.EXPLOSION, target.getLocation(), 3, 0.5, 0.3, 0.5, 0.02);
            target.playSound(target.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 15.0f, 0.7f);
        }
    }

    private void unleashBreathBarrage(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        Particle.DustOptions purpleDust = new Particle.DustOptions(Color.fromRGB(165, 35, 255), 1.8f);
        world.spawnParticle(Particle.DRAGON_BREATH, origin, 140, 3.5, 2.5, 3.5, 0.1);
        world.spawnParticle(Particle.DUST, origin, 90, 3.5, 2.5, 3.5, 0.05, purpleDust);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            target.damage(6.0, dragon);
            target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1, false, false, true));
            target.playSound(target.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 18.0f, 0.75f);
        }
    }

    private void pullTowardDragon(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.playSound(origin, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, SoundCategory.HOSTILE, 20.0f, 0.85f);
        world.spawnParticle(Particle.PORTAL, origin, 120, 3.0, 3.0, 3.0, 0.3);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            Vector pull = origin.toVector().subtract(target.getLocation().toVector());
            if (pull.lengthSquared() < 0.0001) {
                continue;
            }
            pull.normalize().multiply(1.45);
            pull.setY(Math.max(0.45, pull.getY()));
            target.setVelocity(target.getVelocity().add(pull));
            target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.HOSTILE, 14.0f, 0.65f);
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
    }

    public void clearAll() {
        cooldowns.clear();
        counterCooldowns.clear();
    }
}
