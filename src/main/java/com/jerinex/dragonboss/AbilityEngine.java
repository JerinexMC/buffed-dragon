package com.jerinex.dragonboss;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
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
        long cooldownMs = plugin.getConfig().getLong("abilities.cooldown-ms", 4500L);

        if (now < nextAllowed) {
            return;
        }

        cooldowns.put(dragon.getUniqueId(), now + cooldownMs);

        int roll = ThreadLocalRandom.current().nextInt(4);
        switch (roll) {
            case 0 -> unleashShockwavePush(dragon, targets);
            case 1 -> fireDragonBeam(dragon, targets);
            case 2 -> castGravitySlam(dragon, targets);
            default -> unleashDragonBreathNova(dragon, targets);
        }
    }

    public void onDragonStruckByPlayer(EnderDragon dragon, Player attacker, double damageDealt) {
        if (attacker.getLocation().distanceSquared(dragon.getLocation()) > DragonBossPlugin.ABILITY_RADIUS_SQ) {
            return;
        }

        if (attacker.isGliding()) {
            attacker.setGliding(false);
            attacker.setVelocity(new Vector(0, -1.35, 0));
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 6.0f, 0.8f);
        }

        if (damageDealt >= 18.0) {
            Vector push = attacker.getLocation().toVector().subtract(dragon.getLocation().toVector()).normalize();
            push.setY(0.55);
            attacker.setVelocity(attacker.getVelocity().add(push.multiply(1.25)));
        }
    }

    private void unleashShockwavePush(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.spawnParticle(Particle.SONIC_BOOM, origin, 4, 1.5, 1.5, 1.5, 0.05);

        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            Vector dir = target.getLocation().toVector().subtract(origin.toVector());
            if (dir.lengthSquared() < 0.0001) {
                dir = new Vector(1, 0.5, 0);
            } else {
                dir.normalize();
            }
            dir.setY(Math.max(0.5, dir.getY() + 0.4));
            target.setVelocity(target.getVelocity().add(dir.multiply(1.65)));
            target.damage(6.0, dragon);
            target.playSound(target.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 12.0f, 0.7f);
        }
    }

    private void fireDragonBeam(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        Player focus = targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
        if (!isWithin200Blocks(origin, focus.getLocation())) {
            return;
        }

        Location start = origin.clone().add(0, -1.5, 0);
        Location end = focus.getLocation().add(0, 1.0, 0);
        Vector delta = end.toVector().subtract(start.toVector());
        double distance = delta.length();
        Vector step = delta.normalize().multiply(0.75);

        int steps = (int) Math.min(distance / 0.75, 266.0); // Hard-capped around 200 blocks
        Location cursor = start.clone();
        for (int i = 0; i <= steps; i++) {
            if (!isWithin200Blocks(origin, cursor)) {
                break;
            }
            world.spawnParticle(Particle.END_ROD, cursor, 2, 0.12, 0.12, 0.12, 0.01);
            world.spawnParticle(Particle.DRAGON_BREATH, cursor, 3, 0.18, 0.18, 0.18, 0.02);
            cursor.add(step);
        }

        focus.damage(9.0, dragon);
        focus.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, false, true));
        focus.playSound(focus.getLocation(), Sound.ENTITY_ENDER_DRAGON_HURT, SoundCategory.HOSTILE, 12.0f, 0.65f);
    }

    private void castGravitySlam(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            target.setGliding(false);
            target.setVelocity(new Vector(0, -1.6, 0));
            target.damage(7.0, dragon);
            target.getWorld().spawnParticle(Particle.EXPLOSION, target.getLocation(), 2, 0.4, 0.2, 0.4, 0.02);
            target.playSound(target.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 10.0f, 0.75f);
        }
    }

    private void unleashDragonBreathNova(EnderDragon dragon, List<Player> targets) {
        Location origin = dragon.getLocation();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        world.spawnParticle(Particle.DRAGON_BREATH, origin, 90, 3.0, 2.0, 3.0, 0.08);
        for (Player target : targets) {
            if (!isWithin200Blocks(origin, target.getLocation())) {
                continue;
            }
            target.damage(5.0, dragon);
            target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 0, false, false, true));
            target.playSound(target.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 10.0f, 0.85f);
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
    }

    public void clearAll() {
        cooldowns.clear();
    }
}
