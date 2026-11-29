package com.jerinex.dragonboss;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public class BossManager {

    private final DragonBossPlugin plugin;
    private final SphereArena sphereArena;
    private final AbilityEngine abilityEngine;
    private final Random random = new Random();

    private final BossBar bossBar;
    private boolean isPhase2 = false;
    private boolean inRitual = false;
    private boolean spawnedFiftyEndermen = false;
    private boolean sculkInvasionTriggered = false;
    private long phase2StartTime = 0L;
    private long nextHalfHpAbilityTime = 0L;
    private long nextMusicLoopTime = 0L;
    private long nextBlockEatTime = 0L;
    private int abilityTickCounter = 0;
    private int sculkDamageTickCounter = 0;
    private double orbitAngle = 0.0;
    private Location lastFlightCheckLocation;
    private int consecutiveStuckChecks = 0;
    private long lastFlightAssistTick = 0L;
    private UUID finalDragonId;

    public BossManager(DragonBossPlugin plugin, SphereArena sphereArena, AbilityEngine abilityEngine) {
        this.plugin = plugin;
        this.sphereArena = sphereArena;
        this.abilityEngine = abilityEngine;
        this.bossBar = Bukkit.createBossBar("§d§lENDER DRAGON", BarColor.PINK, BarStyle.SOLID);
    }

    public void startMainLoop() {
        new BukkitRunnable() {
            @Override
            public void run() {
                World endWorld = Bukkit.getWorlds().stream()
                        .filter(w -> w.getEnvironment() == World.Environment.THE_END)
                        .findFirst()
                        .orElse(null);
                if (endWorld == null) return;

                EnderDragon dragon = findTrackedDragon(endWorld);

                if (dragon == null && !inRitual) {
                    bossBar.removeAll();
                    return;
                }

                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getWorld().equals(endWorld)) {
                        if (!bossBar.getPlayers().contains(p)) {
                            bossBar.addPlayer(p);
                        }
                    } else {
                        bossBar.removePlayer(p);
                    }
                }

                if (inRitual || dragon == null) return;
                if (isPhase2) {
                    finalDragonId = dragon.getUniqueId();
                }

                handleMusicLoop(endWorld);

                AttributeInstance maxHpAttr = dragon.getAttribute(Attribute.MAX_HEALTH);
                double maxHp = maxHpAttr != null ? maxHpAttr.getValue() : 200.0;
                double ratio = Math.max(0.0, Math.min(1.0, dragon.getHealth() / maxHp));
                bossBar.setProgress(ratio);

                if (!isPhase2) {
                    bossBar.setTitle("§d§lENDER DRAGON");
                    bossBar.setColor(BarColor.PINK);

                    if (ratio <= 0.50 && System.currentTimeMillis() >= nextHalfHpAbilityTime) {
                        triggerPhase1HalfHpCurse(endWorld, dragon);
                        int min = plugin.getConfig().getInt("phase1.half-hp-cooldown-min-seconds", 180);
                        int max = plugin.getConfig().getInt("phase1.half-hp-cooldown-max-seconds", 300);
                        long delayMs = (min + random.nextInt(Math.max(1, max - min + 1))) * 1000L;
                        nextHalfHpAbilityTime = System.currentTimeMillis() + delayMs;
                    }

                    if (ratio <= 0.10 && !spawnedFiftyEndermen) {
                        spawnedFiftyEndermen = true;
                        spawnEndermanLegion(endWorld, dragon.getLocation());
                    }
                } else {
                    dragon.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 999999, 3, true, false));
                    drivePhase2Flight(endWorld, dragon);

                    if (!abilityEngine.isDomainActive()) {
                        bossBar.setTitle("§4§l§k||§r §c§lABYSSAL WORLD-ENDER DRAGON §4§l§k||");
                        bossBar.setColor(BarColor.RED);
                    }

                    if (!sculkInvasionTriggered && System.currentTimeMillis() - phase2StartTime >= 60000L) {
                        sculkInvasionTriggered = true;
                        abilityEngine.triggerSculkInvasionAndWardens(endWorld, dragon.getLocation());
                    }

                    sculkDamageTickCounter += 10;
                    if (sculkDamageTickCounter >= 20) {
                        sculkDamageTickCounter = 0;
                        abilityEngine.applySculkGroundHazard(endWorld, dragon.getLocation());
                    }

                    if (System.currentTimeMillis() >= nextBlockEatTime) {
                        nextBlockEatTime = System.currentTimeMillis() + ((60 + random.nextInt(61)) * 1000L);
                        abilityEngine.castScatteredBlockEat(endWorld, dragon);
                    }

                    abilityTickCounter += 10;
                    int interval = plugin.getConfig().getInt("phase2.ability-interval-ticks", 80);
                    if (abilityTickCounter >= interval) {
                        abilityTickCounter = 0;
                        abilityEngine.triggerRandomBossAbility(endWorld, dragon);
                    }

                    abilityEngine.checkAlmightyPush(endWorld, dragon);
                }
            }
        }.runTaskTimer(plugin, 20L, 10L);
    }

    private EnderDragon findTrackedDragon(World world) {
        List<EnderDragon> dragons = world.getEntitiesByClass(EnderDragon.class).stream()
                .filter(d -> d.isValid() && !d.isDead())
                .toList();
        if (dragons.isEmpty()) return null;

        if (isPhase2 && finalDragonId != null) {
            for (EnderDragon d : dragons) {
                if (d.getUniqueId().equals(finalDragonId)) {
                    return d;
                }
            }
            EnderDragon replacement = dragons.get(0);
            finalDragonId = replacement.getUniqueId();
            return replacement;
        }
        return dragons.get(0);
    }

    /**
     * Hybrid flight controller. Vanilla dragon AI is the primary movement system.
     * We only intervene if the dragon has genuinely stopped moving for several
     * checks, so abilities that teleport or reposition it are not fought every tick.
     */
    private void drivePhase2Flight(World world, EnderDragon dragon) {
        if (!dragon.isValid() || dragon.isDead()) return;

        EnderDragon.Phase phase = dragon.getPhase();
        if (phase == EnderDragon.Phase.ROAR_BEFORE_ATTACK
                || phase == EnderDragon.Phase.DYING
                || phase == EnderDragon.Phase.LAND_ON_PORTAL
                || phase == EnderDragon.Phase.LEAVE_PORTAL) {
            lastFlightCheckLocation = dragon.getLocation().clone();
            consecutiveStuckChecks = 0;
            return;
        }

        Location current = dragon.getLocation();
        if (lastFlightCheckLocation == null
                || !lastFlightCheckLocation.getWorld().equals(current.getWorld())) {
            lastFlightCheckLocation = current.clone();
            consecutiveStuckChecks = 0;
            return;
        }

        double movedSquared = current.distanceSquared(lastFlightCheckLocation);
        lastFlightCheckLocation = current.clone();

        // Normal vanilla flight or an ability movement: leave it alone.
        if (movedSquared >= 0.64) { // at least 0.8 blocks per 10-tick check
            consecutiveStuckChecks = 0;
            return;
        }

        consecutiveStuckChecks++;
        if (consecutiveStuckChecks < 4) return; // 40 ticks without meaningful movement

        long now = dragon.getWorld().getFullTime();
        if (now - lastFlightAssistTick < 40L) return;
        lastFlightAssistTick = now;
        consecutiveStuckChecks = 0;

        // Restore vanilla AI and its normal circling controller before nudging it.
        dragon.setAI(true);
        dragon.setAware(true);
        dragon.setPhase(EnderDragon.Phase.CIRCLING);

        orbitAngle += 0.9;
        double radius = 30.0 + (random.nextDouble() * 8.0);
        double targetX = Math.cos(orbitAngle) * radius;
        double targetZ = Math.sin(orbitAngle) * radius;

        Player targetPlayer = world.getPlayers().stream()
                .filter(player -> player.getGameMode() != GameMode.SPECTATOR)
                .min(Comparator.comparingDouble(player ->
                        player.getLocation().distanceSquared(current)))
                .orElse(null);

        // Aim around the arena and bias toward players when there is someone to fight.
        if (targetPlayer != null) {
            targetX = (targetX * 0.65) + (targetPlayer.getLocation().getX() * 0.35);
            targetZ = (targetZ * 0.65) + (targetPlayer.getLocation().getZ() * 0.35);
        }

        Location flightTarget = new Location(world, targetX,
                Math.max(75.0, Math.min(115.0, current.getY() + 12.0)), targetZ);
        Vector boost = flightTarget.toVector().subtract(current.toVector());
        if (boost.lengthSquared() < 0.01) boost = new Vector(1.0, 0.35, 0.0);
        boost.normalize().multiply(1.15);
        boost.setY(Math.max(0.28, boost.getY()));
        dragon.setVelocity(boost);

        world.spawnParticle(Particle.PORTAL, current.clone().add(0, 1.5, 0),
                18, 0.8, 0.5, 0.8, 0.05);
    }

    private void handleMusicLoop(World endWorld) {
        if (System.currentTimeMillis() < nextMusicLoopTime) return;
        String soundKey = isPhase2
                ? plugin.getConfig().getString("sounds.phase2-music", "dragonboss:phase2_music")
                : plugin.getConfig().getString("sounds.phase1-music", "dragonboss:phase1_music");
        int lenSec = isPhase2
                ? plugin.getConfig().getInt("sounds.phase2-length-seconds", 210)
                : plugin.getConfig().getInt("sounds.phase1-length-seconds", 195);

        for (Player p : endWorld.getPlayers()) {
            p.stopSound(Sound.MUSIC_DRAGON);
            p.playSound(p.getLocation(), soundKey, SoundCategory.MUSIC, 1.0f, 1.0f);
        }
        nextMusicLoopTime = System.currentTimeMillis() + (lenSec * 1000L);
    }

    private void triggerPhase1HalfHpCurse(World world, EnderDragon dragon) {
        world.playSound(dragon.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 5.0f, 0.6f);
        world.playSound(dragon.getLocation(), Sound.ENTITY_ELDER_GUARDIAN_CURSE, 3.0f, 0.7f);
        for (Player p : world.getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 200, 1, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 1200, 2, false, true));
                p.sendMessage("§5§l[DRAGON CURSE] §7Gravity inverts and venom floods the air!");
            }
        }
        dragon.removePotionEffect(PotionEffectType.LEVITATION);
        dragon.removePotionEffect(PotionEffectType.POISON);
    }

    private void spawnEndermanLegion(World world, Location center) {
        int count = plugin.getConfig().getInt("phase1.enderman-army-count", 50);
        world.playSound(center, Sound.ENTITY_WITHER_SPAWN, 5.0f, 0.5f);
        for (Player p : world.getPlayers()) {
            p.sendMessage("§4§l[THE LEGION AWAKENS] §c50 Void Endermen have been summoned!");
        }

        List<Player> players = world.getPlayers().stream()
                .filter(p -> p.getGameMode() != GameMode.SPECTATOR)
                .toList();

        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = 8 + random.nextDouble() * 35;
            Location spawnLoc = world.getHighestBlockAt(
                    (int) (Math.cos(angle) * dist),
                    (int) (Math.sin(angle) * dist)
            ).getLocation().add(0.5, 1.2, 0.5);

            Enderman em = (Enderman) world.spawnEntity(spawnLoc, EntityType.ENDERMAN);
            em.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 6000, 1));
            em.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 6000, 2));
            em.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 6000, 1));
            em.setCustomName("§5Void Enforcer");
            em.setCustomNameVisible(false);

            if (!players.isEmpty()) {
                Player nearest = players.stream()
                        .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(spawnLoc)))
                        .orElse(players.get(0));
                em.setTarget(nearest);
            }
        }
    }

    public void triggerRitualAndRevive(EnderDragon dyingDragon) {
        if (inRitual || isPhase2) return;
        inRitual = true;

        World world = dyingDragon.getWorld();
        Location ritualCenter = new Location(world, 0.5, 75.0, 0.5);

        for (EnderDragon existing : world.getEntitiesByClass(EnderDragon.class)) {
            existing.remove();
        }

        bossBar.setTitle("§4§l§k|||§r §5§lTHE RITUAL HAS BEGUN §4§l§k|||");
        bossBar.setColor(BarColor.PURPLE);
        bossBar.setProgress(0.0);

        String deathRoarSound = plugin.getConfig().getString("sounds.death-roar", "dragonboss:death_roar");
        String p1Music = plugin.getConfig().getString("sounds.phase1-music", "dragonboss:phase1_music");
        for (Player p : world.getPlayers()) {
            p.stopSound(p1Music);
            p.playSound(p.getLocation(), deathRoarSound, SoundCategory.MASTER, 2.0f, 1.0f);
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 3.0f, 0.5f);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 4.0f, 0.4f);
            p.sendMessage("§4§l[RITUAL] §5It is not over... something darker answers the dragon's death.");
        }

        new BukkitRunnable() {
            int tick = 0;

            @Override
            public void run() {
                tick += 5;

                for (int i = 0; i < 12; i++) {
                    double angle = (tick * 0.25) + (i * Math.PI / 6.0);
                    double radius = 12.0 - (tick / 14.0);
                    Location pLoc = ritualCenter.clone().add(
                            Math.cos(angle) * radius,
                            10.0 + (tick % 20) * 0.3,
                            Math.sin(angle) * radius
                    );
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, pLoc, 6, 0.2, 0.2, 0.2, 0.05);
                    world.spawnParticle(Particle.DRAGON_BREATH, pLoc, 8, 0.3, 0.3, 0.3, 0.08, 1.0f);
                    world.spawnParticle(Particle.PORTAL, pLoc, 15, 0.5, 0.5, 0.5, 0.2);
                }

                if (tick % 20 == 0) {
                    world.strikeLightningEffect(ritualCenter.clone().add(
                            random.nextInt(16) - 8,
                            0,
                            random.nextInt(16) - 8
                    ));
                    world.playSound(ritualCenter, Sound.ENTITY_WARDEN_ROAR, 5.0f, 0.5f);
                }

                if (tick == 40) {
                    sphereArena.spawnBlackConcreteSphere(world, ritualCenter);
                    for (Player p : world.getPlayers()) {
                        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 4.0f, 0.4f);
                        p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 3.0f, 0.5f);
                        p.sendMessage("§8§l[VOID SPHERE] §7An unbreakable Black Concrete sphere seals the arena!");
                    }
                }

                if (tick >= 130) {
                    cancel();
                    completeAwakening(world, ritualCenter);
                }
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    private void completeAwakening(World world, Location center) {
        for (Player p : world.getPlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 6.0f, 0.45f);
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 5.0f, 0.4f);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 5.0f, 0.5f);

            if (p.getLocation().distanceSquared(center) <= 50 * 50) {
                Vector away = p.getLocation().toVector().subtract(center.toVector()).setY(0);
                if (away.lengthSquared() < 0.01) {
                    away = new Vector(1, 0, 0);
                }
                away.normalize();

                Location knockTarget = p.getLocation().clone().add(away.multiply(30)).add(0, 4, 0);
                p.teleport(knockTarget);

                p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 25 * 20, 0, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 45 * 20, 0, false, true));
            }
            p.sendMessage("§4§l[PHASE 2] §cThe Abyssal World-Ender Dragon has awakened!");
        }

        EnderDragon awakened = (EnderDragon) world.spawnEntity(center.clone().add(0, 12, 0), EntityType.ENDER_DRAGON);
        double p2Hp = plugin.getConfig().getDouble("phase2.max-health", 1000.0);
        AttributeInstance maxHpAttr = awakened.getAttribute(Attribute.MAX_HEALTH);
        if (maxHpAttr != null) {
            maxHpAttr.setBaseValue(p2Hp);
        }
        awakened.setHealth(p2Hp);
        awakened.setAI(true);
        awakened.setAware(true);
        awakened.setPersistent(true);
        awakened.setRemoveWhenFarAway(false);
        awakened.setPhase(EnderDragon.Phase.CIRCLING);
        awakened.setVelocity(new Vector(0.0, 0.55, 1.0));
        awakened.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 999999, 3, true, false));
        awakened.setCustomName("§4§lABYSSAL WORLD-ENDER DRAGON");
        awakened.setCustomNameVisible(true);

        isPhase2 = true;
        inRitual = false;
        sculkInvasionTriggered = false;
        phase2StartTime = System.currentTimeMillis();
        finalDragonId = awakened.getUniqueId();
        lastFlightCheckLocation = awakened.getLocation().clone();
        consecutiveStuckChecks = 0;
        lastFlightAssistTick = 0L;
        nextMusicLoopTime = 0L;
        nextBlockEatTime = System.currentTimeMillis() + 65000L;
        handleMusicLoop(world);

        abilityEngine.spawnUltimateSovereigns(world, awakened.getLocation());
        abilityEngine.startOneMinuteFireballRain(world, awakened);
    }

    public void handleFinalDragonDefeated(World world) {
        bossBar.removeAll();
        sphereArena.clearSphere(world);
        for (Player p : world.getPlayers()) {
            p.sendMessage("§6§l[VICTORY] §aThe Abyssal Dragon falls and the Void Sphere shatters!");
        }
        resetState();
    }

    public void resetState() {
        isPhase2 = false;
        inRitual = false;
        spawnedFiftyEndermen = false;
        sculkInvasionTriggered = false;
        phase2StartTime = 0L;
        nextHalfHpAbilityTime = 0L;
        nextMusicLoopTime = 0L;
        nextBlockEatTime = 0L;
        abilityTickCounter = 0;
        sculkDamageTickCounter = 0;
        orbitAngle = 0.0;
        lastFlightCheckLocation = null;
        consecutiveStuckChecks = 0;
        lastFlightAssistTick = 0L;
        finalDragonId = null;
        abilityEngine.reset();
    }

    public void cleanup() {
        if (bossBar != null) bossBar.removeAll();
        abilityEngine.reset();
    }

    public boolean isPhase2() { return isPhase2; }
    public boolean isInRitual() { return inRitual; }
    public BossBar getBossBar() { return bossBar; }
}
