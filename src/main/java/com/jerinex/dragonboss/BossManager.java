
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
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

public class BossManager {

    private static final double VANILLA_MAX_HEALTH = 1024.0;

    private final DragonBossPlugin plugin;
    private final SphereArena sphereArena;
    private final AbilityEngine abilityEngine;
    private final Random random = new Random();

    private final BossBar bossBar;

    private boolean isPhase2 = false;
    private boolean inRitual = false;
    private boolean spawnedFiftyEndermen = false;
    private boolean sculkInvasionTriggered = false;
    private boolean phase2Finishing = false;
    private boolean started = false;

    private long phase2StartTime = 0L;
    private long nextHalfHpAbilityTime = 0L;
    private long nextMusicLoopTime = 0L;
    private long nextBlockEatTime = 0L;

    private int abilityTickCounter = 0;
    private int sculkDamageTickCounter = 0;

    private double phase2MaxHealth = 2000.0;
    private double phase2Health = 2000.0;

    private double orbitAngle = 0.0;

    private Location flightCenter;
    private Location flightTarget;
    private Location lastFlightCheckLocation;

    private int flightTicks = 0;
    private int consecutiveStuckChecks = 0;

    private UUID finalDragonId;

    private BukkitTask mainTask;
    private BukkitTask flightTask;

    public BossManager(
            DragonBossPlugin plugin,
            SphereArena sphereArena,
            AbilityEngine abilityEngine
    ) {
        this.plugin = plugin;
        this.sphereArena = sphereArena;
        this.abilityEngine = abilityEngine;

        this.bossBar = Bukkit.createBossBar(
                "§d§lENDER DRAGON",
                BarColor.PINK,
                BarStyle.SOLID
        );
    }

    public void startMainLoop() {
        if (started) return;
        started = true;

        // Main abilities, boss bar, music and phase logic.
        mainTask = new BukkitRunnable() {
            @Override
            public void run() {
                World endWorld = getEndWorld();

                if (endWorld == null) {
                    bossBar.removeAll();
                    return;
                }

                updateBossBarPlayers(endWorld);

                if (inRitual) return;

                EnderDragon dragon = findTrackedDragon(endWorld);

                if (dragon == null) {
                    bossBar.removeAll();
                    return;
                }

                if (isPhase2) {
                    finalDragonId = dragon.getUniqueId();
                }

                handleMusicLoop(endWorld);

                if (isPhase2) {
                    updatePhase2BossBar(dragon);
                    runPhase2Abilities(endWorld, dragon);
                } else {
                    updatePhase1BossBar(endWorld, dragon);
                }
            }
        }.runTaskTimer(plugin, 20L, 10L);

        // Flight controller runs separately so ability timing does not
        // determine whether the dragon is allowed to move.
        flightTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (!isPhase2 || inRitual || phase2Finishing) return;

                World world = getEndWorld();
                if (world == null) return;

                EnderDragon dragon = findTrackedDragon(world);
                if (dragon == null) return;

                drivePhase2Flight(world, dragon);
            }
        }.runTaskTimer(plugin, 5L, 2L);
    }

    private World getEndWorld() {
        return Bukkit.getWorlds().stream()
                .filter(w -> w.getEnvironment() == World.Environment.THE_END)
                .findFirst()
                .orElse(null);
    }

    private void updateBossBarPlayers(World endWorld) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getWorld().equals(endWorld)) {
                if (!bossBar.getPlayers().contains(player)) {
                    bossBar.addPlayer(player);
                }
            } else {
                bossBar.removePlayer(player);
            }
        }
    }

    private void updatePhase1BossBar(World world, EnderDragon dragon) {
        AttributeInstance attribute = dragon.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = attribute != null ? attribute.getValue() : 200.0;

        double ratio = Math.max(
                0.0,
                Math.min(1.0, dragon.getHealth() / maxHealth)
        );

        bossBar.setTitle("§d§lENDER DRAGON");
        bossBar.setColor(BarColor.PINK);
        bossBar.setProgress(ratio);

        if (ratio <= 0.50 &&
                System.currentTimeMillis() >= nextHalfHpAbilityTime) {

            triggerPhase1HalfHpCurse(world, dragon);

            int min = plugin.getConfig().getInt(
                    "phase1.half-hp-cooldown-min-seconds", 180
            );

            int max = plugin.getConfig().getInt(
                    "phase1.half-hp-cooldown-max-seconds", 300
            );

            if (max < min) max = min;

            long delay = (min + random.nextInt(max - min + 1)) * 1000L;
            nextHalfHpAbilityTime = System.currentTimeMillis() + delay;
        }

        if (ratio <= 0.10 && !spawnedFiftyEndermen) {
            spawnedFiftyEndermen = true;
            spawnEndermanLegion(world, dragon.getLocation());
        }
    }

    private void updatePhase2BossBar(EnderDragon dragon) {
        double ratio = phase2MaxHealth <= 0
                ? 0.0
                : phase2Health / phase2MaxHealth;

        ratio = Math.max(0.0, Math.min(1.0, ratio));

        bossBar.setProgress(ratio);

        if (!abilityEngine.isDomainActive()) {
            bossBar.setTitle(
                    "§4§l§k||§r §c§lABYSSAL WORLD-ENDER DRAGON §4§l§k||"
            );
            bossBar.setColor(BarColor.RED);
        }

        // Keep the actual Bukkit health bar synchronized with the
        // custom health pool, without exceeding Paper's health limit.
        AttributeInstance attribute = dragon.getAttribute(Attribute.MAX_HEALTH);

        if (attribute != null) {
            double actualMax = attribute.getValue();
            double displayedHealth = Math.max(1.0, actualMax * ratio);

            if (Math.abs(dragon.getHealth() - displayedHealth) > 0.5) {
                dragon.setHealth(Math.min(actualMax, displayedHealth));
            }
        }
    }

    private void runPhase2Abilities(World world, EnderDragon dragon) {
        dragon.addPotionEffect(new PotionEffect(
                PotionEffectType.STRENGTH,
                100,
                3,
                true,
                false
        ));

        if (!sculkInvasionTriggered &&
                System.currentTimeMillis() - phase2StartTime >= 60000L) {

            sculkInvasionTriggered = true;
            abilityEngine.triggerSculkInvasionAndWardens(
                    world,
                    dragon.getLocation()
            );
        }

        sculkDamageTickCounter += 10;

        if (sculkDamageTickCounter >= 20) {
            sculkDamageTickCounter = 0;
            abilityEngine.applySculkGroundHazard(
                    world,
                    dragon.getLocation()
            );
        }

        if (System.currentTimeMillis() >= nextBlockEatTime) {
            nextBlockEatTime = System.currentTimeMillis()
                    + ((60 + random.nextInt(61)) * 1000L);

            abilityEngine.castScatteredBlockEat(world, dragon);
        }

        abilityTickCounter += 10;

        int interval = Math.max(
                10,
                plugin.getConfig().getInt(
                        "phase2.ability-interval-ticks", 80
                )
        );

        if (abilityTickCounter >= interval) {
            abilityTickCounter = 0;
            abilityEngine.triggerRandomBossAbility(world, dragon);
        }

        abilityEngine.checkAlmightyPush(world, dragon);
    }

    private EnderDragon findTrackedDragon(World world) {
        List<EnderDragon> dragons = world.getEntitiesByClass(EnderDragon.class)
                .stream()
                .filter(dragon -> dragon.isValid() && !dragon.isDead())
                .toList();

        if (dragons.isEmpty()) return null;

        if (isPhase2 && finalDragonId != null) {
            for (EnderDragon dragon : dragons) {
                if (dragon.getUniqueId().equals(finalDragonId)) {
                    return dragon;
                }
            }

            // Do not silently adopt a random dragon. If the tracked
            // Phase 2 dragon disappears, wait for the death/reset logic.
            return null;
        }

        return dragons.get(0);
    }

    /*
     * HYBRID FLIGHT CONTROLLER
     *
     * Vanilla AI remains enabled and supplies dragon behavior/animations.
     * This controller supplies movement when the dragon's vanilla flight
     * controller is not moving a manually spawned dragon.
     */
    private void drivePhase2Flight(World world, EnderDragon dragon) {
        if (!dragon.isValid() || dragon.isDead()) return;

        EnderDragon.Phase phase = dragon.getPhase();

        if (phase == EnderDragon.Phase.DYING ||
                phase == EnderDragon.Phase.ROAR_BEFORE_ATTACK ||
                phase == EnderDragon.Phase.LAND_ON_PORTAL ||
                phase == EnderDragon.Phase.LEAVE_PORTAL) {
            return;
        }

        dragon.setAI(true);
        dragon.setAware(true);

        // Do not force STRAFING every tick. It can interrupt vanilla
        // dragon movement and attack transitions.
        if (phase == EnderDragon.Phase.HOVER) {
            dragon.setPhase(EnderDragon.Phase.CIRCLING);
        }

        Location current = dragon.getLocation();

        if (flightCenter == null ||
                !flightCenter.getWorld().equals(world)) {
            flightCenter = new Location(world, 0.5, 88.0, 0.5);
        }

        if (lastFlightCheckLocation == null) {
            lastFlightCheckLocation = current.clone();
            return;
        }

        flightTicks++;

        // Measure actual movement every 10 controller calls.
        if (flightTicks % 10 == 0) {
            double moved = current.distanceSquared(lastFlightCheckLocation);

            if (moved < 0.25) {
                consecutiveStuckChecks++;
            } else {
                consecutiveStuckChecks = 0;
            }

            lastFlightCheckLocation = current.clone();
        }

        // Pick a new orbit point periodically.
        if (flightTarget == null || flightTicks % 60 == 0) {
            chooseFlightTarget(world, current);
        }

        if (flightTarget == null) return;

        Vector direction = flightTarget.toVector()
                .subtract(current.toVector());

        if (direction.lengthSquared() < 4.0) {
            chooseFlightTarget(world, current);
            return;
        }

        direction.normalize();

        // Maintain forward and upward motion.
        Vector velocity = direction.multiply(1.15);
        velocity.setY(Math.max(0.22, Math.min(0.75, velocity.getY() + 0.20)));

        dragon.setVelocity(velocity);

        // Fallback: if the dragon has not moved for about 20 seconds,
        // physically move it a small step toward its flight target.
        if (consecutiveStuckChecks >= 12) {
            Vector step = flightTarget.toVector()
                    .subtract(current.toVector());

            if (step.lengthSquared() > 0.01) {
                step.normalize().multiply(0.85);

                Location next = current.clone().add(step);

                float yaw = (float) Math.toDegrees(
                        Math.atan2(-step.getX(), step.getZ())
                );

                next.setYaw(yaw);
                next.setPitch(0.0f);

                dragon.teleport(next);
            }

            consecutiveStuckChecks = 0;
            lastFlightCheckLocation = dragon.getLocation().clone();
        }
    }

    private void chooseFlightTarget(World world, Location current) {
        orbitAngle += 0.75;

        double radius = 28.0 + random.nextDouble() * 14.0;

        double targetX = flightCenter.getX() + Math.cos(orbitAngle) * radius;
        double targetZ = flightCenter.getZ() + Math.sin(orbitAngle) * radius;

        double targetY = 88.0 + Math.sin(orbitAngle * 1.7) * 12.0;

        Player targetPlayer = world.getPlayers().stream()
                .filter(player -> player.getGameMode() != GameMode.SPECTATOR)
                .min(Comparator.comparingDouble(
                        player -> player.getLocation().distanceSquared(current)
                ))
                .orElse(null);

        if (targetPlayer != null) {
            targetX = targetX * 0.65
                    + targetPlayer.getLocation().getX() * 0.35;

            targetZ = targetZ * 0.65
                    + targetPlayer.getLocation().getZ() * 0.35;
        }

        flightTarget = new Location(
                world,
                targetX,
                Math.max(72.0, Math.min(118.0, targetY)),
                targetZ
        );
    }

    private void handleMusicLoop(World endWorld) {
        if (System.currentTimeMillis() < nextMusicLoopTime) return;

        String soundKey = isPhase2
                ? plugin.getConfig().getString(
                        "sounds.phase2-music", "dragonboss:phase2_music"
                )
                : plugin.getConfig().getString(
                        "sounds.phase1-music", "dragonboss:phase1_music"
                );

        int length = isPhase2
                ? plugin.getConfig().getInt(
                        "sounds.phase2-length-seconds", 210
                )
                : plugin.getConfig().getInt(
                        "sounds.phase1-length-seconds", 195
                );

        for (Player player : endWorld.getPlayers()) {
            player.stopSound(Sound.MUSIC_DRAGON);
            player.playSound(
                    player.getLocation(),
                    soundKey,
                    SoundCategory.MUSIC,
                    1.0f,
                    1.0f
            );
        }

        nextMusicLoopTime = System.currentTimeMillis() + length * 1000L;
    }

    private void triggerPhase1HalfHpCurse(World world, EnderDragon dragon) {
        world.playSound(
                dragon.getLocation(),
                Sound.ENTITY_ENDER_DRAGON_GROWL,
                5.0f,
                0.6f
        );

        world.playSound(
                dragon.getLocation(),
                Sound.ENTITY_ELDER_GUARDIAN_CURSE,
                3.0f,
                0.7f
        );

        for (Player player : world.getPlayers()) {
            if (player.getGameMode() == GameMode.SPECTATOR) continue;

            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.LEVITATION, 200, 1, false, true
            ));

            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.POISON, 1200, 2, false, true
            ));

            player.sendMessage(
                    "§5§l[DRAGON CURSE] §7Gravity inverts and venom floods the air!"
            );
        }

        dragon.removePotionEffect(PotionEffectType.LEVITATION);
        dragon.removePotionEffect(PotionEffectType.POISON);
    }

    private void spawnEndermanLegion(World world, Location center) {
        int count = plugin.getConfig().getInt(
                "phase1.enderman-army-count", 50
        );

        world.playSound(
                center,
                Sound.ENTITY_WITHER_SPAWN,
                5.0f,
                0.5f
        );

        for (Player player : world.getPlayers()) {
            player.sendMessage(
                    "§4§l[THE LEGION AWAKENS] §cVoid Endermen have been summoned!"
            );
        }

        List<Player> players = world.getPlayers().stream()
                .filter(player -> player.getGameMode() != GameMode.SPECTATOR)
                .toList();

        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double distance = 8.0 + random.nextDouble() * 35.0;

            int x = (int) (center.getX() + Math.cos(angle) * distance);
            int z = (int) (center.getZ() + Math.sin(angle) * distance);

            Location spawnLocation = world.getHighestBlockAt(x, z)
                    .getLocation()
                    .add(0.5, 1.2, 0.5);

            Enderman enderman = (Enderman) world.spawnEntity(
                    spawnLocation,
                    EntityType.ENDERMAN
            );

            enderman.addPotionEffect(new PotionEffect(
                    PotionEffectType.STRENGTH, 6000, 1
            ));

            enderman.addPotionEffect(new PotionEffect(
                    PotionEffectType.RESISTANCE, 6000, 2
            ));

            enderman.addPotionEffect(new PotionEffect(
                    PotionEffectType.REGENERATION, 6000, 1
            ));

            enderman.setCustomName("§5Void Enforcer");
            enderman.setCustomNameVisible(false);

            if (!players.isEmpty()) {
                Player nearest = players.stream()
                        .min(Comparator.comparingDouble(
                                player -> player.getLocation()
                                        .distanceSquared(spawnLocation)
                        ))
                        .orElse(players.get(0));

                enderman.setTarget(nearest);
            }
        }
    }

    public void triggerRitualAndRevive(EnderDragon dyingDragon) {
        if (inRitual || isPhase2) return;

        inRitual = true;

        World world = dyingDragon.getWorld();
        Location ritualCenter = new Location(world, 0.5, 75.0, 0.5);

        for (EnderDragon existing :
                world.getEntitiesByClass(EnderDragon.class)) {
            existing.remove();
        }

        bossBar.setTitle("§4§l§k|||§r §5§lTHE RITUAL HAS BEGUN §4§l§k|||");
        bossBar.setColor(BarColor.PURPLE);
        bossBar.setProgress(0.0);

        String deathRoar = plugin.getConfig().getString(
                "sounds.death-roar", "dragonboss:death_roar"
        );

        String phase1Music = plugin.getConfig().getString(
                "sounds.phase1-music", "dragonboss:phase1_music"
        );

        for (Player player : world.getPlayers()) {
            player.stopSound(phase1Music);

            player.playSound(
                    player.getLocation(),
                    deathRoar,
                    SoundCategory.MASTER,
                    2.0f,
                    1.0f
            );

            player.playSound(
                    player.getLocation(),
                    Sound.ENTITY_WARDEN_SONIC_BOOM,
                    3.0f,
                    0.5f
            );

            player.playSound(
                    player.getLocation(),
                    Sound.ENTITY_ENDER_DRAGON_GROWL,
                    4.0f,
                    0.4f
            );

            player.sendMessage(
                    "§4§l[RITUAL] §5It is not over... something darker answers the dragon's death."
            );
        }

        new BukkitRunnable() {
            int tick = 0;

            @Override
            public void run() {
                tick += 5;

                for (int i = 0; i < 12; i++) {
                    double angle = tick * 0.25 + i * Math.PI / 6.0;
                    double radius = 12.0 - tick / 14.0;

                    Location particleLocation = ritualCenter.clone().add(
                            Math.cos(angle) * radius,
                            10.0 + (tick % 20) * 0.3,
                            Math.sin(angle) * radius
                    );

                    world.spawnParticle(
                            Particle.SOUL_FIRE_FLAME,
                            particleLocation,
                            6,
                            0.2, 0.2, 0.2,
                            0.05
                    );

                    world.spawnParticle(
                            Particle.DRAGON_BREATH,
                            particleLocation,
                            8,
                            0.3, 0.3, 0.3,
                            0.08
                    );

                    world.spawnParticle(
                            Particle.PORTAL,
                            particleLocation,
                            15,
                            0.5, 0.5, 0.5,
                            0.2
                    );
                }

                if (tick % 20 == 0) {
                    world.strikeLightningEffect(
                            ritualCenter.clone().add(
                                    random.nextInt(16) - 8,
                                    0,
                                    random.nextInt(16) - 8
                            )
                    );

                    world.playSound(
                            ritualCenter,
                            Sound.ENTITY_WARDEN_ROAR,
                            5.0f,
                            0.5f
                    );
                }

                if (tick == 40) {
                    sphereArena.spawnBlackConcreteSphere(
                            world,
                            ritualCenter
                    );

                    for (Player player : world.getPlayers()) {
                        player.playSound(
                                player.getLocation(),
                                Sound.ENTITY_GENERIC_EXPLODE,
                                4.0f,
                                0.4f
                        );

                        player.playSound(
                                player.getLocation(),
                                Sound.BLOCK_END_PORTAL_SPAWN,
                                3.0f,
                                0.5f
                        );

                        player.sendMessage(
                                "§8§l[VOID SPHERE] §7An unbreakable Black Concrete sphere seals the arena!"
                        );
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
        for (Player player : world.getPlayers()) {
            player.playSound(
                    player.getLocation(),
                    Sound.ENTITY_ENDER_DRAGON_GROWL,
                    6.0f,
                    0.45f
            );

            player.playSound(
                    player.getLocation(),
                    Sound.ENTITY_WARDEN_SONIC_BOOM,
                    5.0f,
                    0.4f
            );

            player.playSound(
                    player.getLocation(),
                    Sound.ENTITY_WITHER_SPAWN,
                    5.0f,
                    0.5f
            );

            if (player.getLocation().distanceSquared(center) <= 2500.0) {
                Vector away = player.getLocation().toVector()
                        .subtract(center.toVector())
                        .setY(0);

                if (away.lengthSquared() < 0.01) {
                    away = new Vector(1, 0, 0);
                }

                away.normalize();

                Location knockTarget = player.getLocation().clone()
                        .add(away.multiply(30))
                        .add(0, 4, 0);

                player.teleport(knockTarget);

                player.addPotionEffect(new PotionEffect(
                        PotionEffectType.LEVITATION,
                        25 * 20,
                        0,
                        false,
                        true
                ));

                player.addPotionEffect(new PotionEffect(
                        PotionEffectType.SLOW_FALLING,
                        45 * 20,
                        0,
                        false,
                        true
                ));
            }

            player.sendMessage(
                    "§4§l[PHASE 2] §cThe Abyssal World-Ender Dragon has awakened!"
            );
        }

        EnderDragon awakened = (EnderDragon) world.spawnEntity(
                center.clone().add(0, 12, 0),
                EntityType.ENDER_DRAGON
        );

        // Use a separate health pool because Bukkit's normal entity
        // health is capped at 1024.
        phase2MaxHealth = Math.max(
                1.0,
                plugin.getConfig().getDouble("phase2.max-health", 2000.0)
        );

        phase2Health = phase2MaxHealth;

        AttributeInstance maxHealthAttribute =
                awakened.getAttribute(Attribute.MAX_HEALTH);

        if (maxHealthAttribute != null) {
            maxHealthAttribute.setBaseValue(VANILLA_MAX_HEALTH);
        }

        awakened.setHealth(VANILLA_MAX_HEALTH);
        awakened.setAI(true);
        awakened.setAware(true);
        awakened.setPersistent(true);
        awakened.setRemoveWhenFarAway(false);
        awakened.setPhase(EnderDragon.Phase.CIRCLING);
        awakened.setVelocity(new Vector(0.0, 0.45, 1.0));

        awakened.addPotionEffect(new PotionEffect(
                PotionEffectType.STRENGTH,
                999999,
                3,
                true,
                false
        ));

        awakened.setCustomName(
                "§4§lABYSSAL WORLD-ENDER DRAGON"
        );

        awakened.setCustomNameVisible(true);

        // Set phase state BEFORE starting any Phase 2 systems.
        isPhase2 = true;
        inRitual = false;
        phase2Finishing = false;
        sculkInvasionTriggered = false;

        phase2StartTime = System.currentTimeMillis();
        finalDragonId = awakened.getUniqueId();

        flightCenter = center.clone();
        flightTarget = null;
        lastFlightCheckLocation = awakened.getLocation().clone();

        flightTicks = 0;
        consecutiveStuckChecks = 0;
        orbitAngle = 0.0;

        abilityTickCounter = 0;
        sculkDamageTickCounter = 0;

        nextMusicLoopTime = 0L;
        nextBlockEatTime = System.currentTimeMillis() + 65000L;

        handleMusicLoop(world);

        // Keep all existing Phase 2 supporting entities and abilities.
        abilityEngine.spawnUltimateSovereigns(
                world,
                awakened.getLocation()
        );

        abilityEngine.startOneMinuteFireballRain(
                world,
                awakened
        );

        // Give the dragon a moment to initialize before its first target.
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!awakened.isValid() || awakened.isDead()) return;

                awakened.setAI(true);
                awakened.setAware(true);
                awakened.setPhase(EnderDragon.Phase.CIRCLING);

                chooseFlightTarget(world, awakened.getLocation());
                awakened.setVelocity(new Vector(0.0, 0.65, 1.0));
            }
        }.runTaskLater(plugin, 10L);
    }

    /*
     * Called by BossListener for all Phase 2 damage.
     * Returns true when the damage was handled by the custom health pool.
     */
    public boolean damagePhase2Dragon(EnderDragon dragon, double damage) {
        if (!isPhase2 || phase2Finishing) return false;
        if (dragon == null || !dragon.isValid() || dragon.isDead()) return false;

        if (finalDragonId != null &&
                !dragon.getUniqueId().equals(finalDragonId)) {
            return false;
        }

        if (damage <= 0.0) return true;

        phase2Health = Math.max(0.0, phase2Health - damage);

        if (phase2Health <= 0.0) {
            killPhase2DragonNormally(dragon);
            return true;
        }

        AttributeInstance attribute = dragon.getAttribute(Attribute.MAX_HEALTH);

        if (attribute != null) {
            double actualMax = attribute.getValue();
            double ratio = phase2Health / phase2MaxHealth;

            dragon.setHealth(Math.max(1.0, actualMax * ratio));
        }

        return true;
    }

    private void killPhase2DragonNormally(EnderDragon dragon) {
        if (phase2Finishing) return;

        phase2Finishing = true;

        // Let the normal EntityDeathEvent run. BossListener handles
        // the final victory and sphere cleanup.
        dragon.setHealth(1.0);

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!dragon.isValid() || dragon.isDead()) return;

            dragon.damage(1000000.0);
        });
    }

    public void handleFinalDragonDefeated(World world) {
        bossBar.removeAll();

        sphereArena.clearSphere(world);

        for (Player player : world.getPlayers()) {
            player.sendMessage(
                    "§6§l[VICTORY] §aThe Abyssal Dragon falls and the Void Sphere shatters!"
            );
        }

        resetState();
    }

    public void resetState() {
        isPhase2 = false;
        inRitual = false;
        spawnedFiftyEndermen = false;
        sculkInvasionTriggered = false;
        phase2Finishing = false;

        phase2StartTime = 0L;
        nextHalfHpAbilityTime = 0L;
        nextMusicLoopTime = 0L;
        nextBlockEatTime = 0L;

        abilityTickCounter = 0;
        sculkDamageTickCounter = 0;

        phase2Health = 2000.0;
        phase2MaxHealth = 2000.0;

        orbitAngle = 0.0;
        flightTicks = 0;
        consecutiveStuckChecks = 0;

        flightCenter = null;
        flightTarget = null;
        lastFlightCheckLocation = null;

        finalDragonId = null;

        abilityEngine.reset();
    }

    public void cleanup() {
        if (mainTask != null) {
            mainTask.cancel();
            mainTask = null;
        }

        if (flightTask != null) {
            flightTask.cancel();
            flightTask = null;
        }

        started = false;

        if (bossBar != null) {
            bossBar.removeAll();
        }

        abilityEngine.reset();
    }

    public boolean isPhase2() {
        return isPhase2;
    }

    public boolean isInRitual() {
        return inRitual;
    }

    public boolean isPhase2Finishing() {
        return phase2Finishing;
    }

    public double getPhase2Health() {
        return phase2Health;
    }

    public double getPhase2MaxHealth() {
        return phase2MaxHealth;
    }

    public BossBar getBossBar() {
        return bossBar;
    }
}
