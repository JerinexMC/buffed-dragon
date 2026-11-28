package com.jerinex.dragonboss;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Random;
import java.util.UUID;

public class BossManager {

    private final DragonBossPlugin plugin;
    private final IslandSplitter islandSplitter;
    private final AbilityEngine abilityEngine;
    private final Random random = new Random();

    private BossBar bossBar;
    private boolean isPhase2 = false;
    private boolean inRitual = false;
    private boolean spawnedFiftyEndermen = false;
    private long nextHalfHpAbilityTime = 0L;
    private long nextMusicLoopTime = 0L;
    private int abilityTickCounter = 0;
    private UUID activeDragonId;

    public BossManager(DragonBossPlugin plugin, IslandSplitter islandSplitter, AbilityEngine abilityEngine) {
        this.plugin = plugin;
        this.islandSplitter = islandSplitter;
        this.abilityEngine = abilityEngine;
        this.bossBar = Bukkit.createBossBar("§d§lENDER DRAGON", BarColor.PINK, BarStyle.SOLID);
    }

    public void startMainLoop() {
        new BukkitRunnable() {
            @Override
            public void run() {
                World endWorld = Bukkit.getWorlds().stream()
                        .filter(w -> w.getEnvironment() == World.Environment.THE_END)
                        .findFirst().orElse(null);
                if (endWorld == null) return;

                EnderDragon dragon = endWorld.getEntitiesByClass(EnderDragon.class).stream().findFirst().orElse(null);

                // Sync BossBar & Custom Music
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
                activeDragonId = dragon.getUniqueId();

                handleMusicLoop(endWorld);

                double maxHp = dragon.getAttribute(Attribute.MAX_HEALTH).getValue();
                double hp = dragon.getHealth();
                double ratio = Math.max(0.0, Math.min(1.0, hp / maxHp));
                bossBar.setProgress(ratio);

                if (!isPhase2) {
                    bossBar.setTitle("§d§lENDER DRAGON");
                    bossBar.setColor(BarColor.PINK);

                    // Phase 1 <= 50% HP: Every 3-5 mins Levitation (10s) + Poison III (60s)
                    if (ratio <= 0.50 && System.currentTimeMillis() >= nextHalfHpAbilityTime) {
                        triggerPhase1HalfHpCurse(endWorld, dragon);
                        int min = plugin.getConfig().getInt("phase1.half-hp-cooldown-min-seconds", 180);
                        int max = plugin.getConfig().getInt("phase1.half-hp-cooldown-max-seconds", 300);
                        long delayMs = (min + random.nextInt(Math.max(1, max - min + 1))) * 1000L;
                        nextHalfHpAbilityTime = System.currentTimeMillis() + delayMs;
                    }

                    // Phase 1 <= 10% HP: Spawn 50 Buffed Endermen ONCE
                    if (ratio <= 0.10 && !spawnedFiftyEndermen) {
                        spawnedFiftyEndermen = true;
                        spawnEndermanLegion(endWorld, dragon.getLocation());
                    }
                } else {
                    // Phase 2 Awakened Boss
                    if (!abilityEngine.isDomainActive()) {
                        bossBar.setTitle("§4§l§k||§r §c§lABYSSAL WORLD-ENDER DRAGON §4§l§k||");
                        bossBar.setColor(BarColor.RED);
                    }

                    abilityTickCounter += 10;
                    int interval = plugin.getConfig().getInt("phase2.ability-interval-ticks", 130);
                    if (abilityTickCounter >= interval) {
                        abilityTickCounter = 0;
                        abilityEngine.triggerRandomBossAbility(endWorld, dragon);
                    }

                    // Check proximity crowd at central fountain for Shinra Tensei
                    abilityEngine.checkFountainCrowding(endWorld, dragon);
                }
            }
        }.runTaskTimer(plugin, 20L, 10L);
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
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 200, 1, false, true)); // 10s
                p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 1200, 2, false, true));    // 60s Poison III
                p.sendTitle("§5§lGRAVITY INVERTED", "§7The Dragon's venom floods the air...", 10, 50, 15);
            }
        }
        // Ensure dragon never has levitation/poison
        dragon.removePotionEffect(PotionEffectType.LEVITATION);
        dragon.removePotionEffect(PotionEffectType.POISON);
    }

    private void spawnEndermanLegion(World world, Location center) {
        int count = plugin.getConfig().getInt("phase1.enderman-army-count", 50);
        world.playSound(center, Sound.ENTITY_WITHER_SPAWN, 5.0f, 0.5f);
        for (Player p : world.getPlayers()) {
            p.sendTitle("§4§lTHE LEGION AWAKENS", "§c50 Void Endermen have been summoned!", 10, 60, 20);
        }
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = 8 + random.nextDouble() * 35;
            Location spawnLoc = world.getHighestBlockAt(
                    (int) (Math.cos(angle) * dist),
                    (int) (Math.sin(angle) * dist)
            ).getLocation().add(0.5, 1.2, 0.5);

            Enderman em = (Enderman) world.spawnEntity(spawnLoc, EntityType.ENDERMAN);
            em.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 6000, 1));      // Strength II (300s)
            em.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 6000, 2));    // Resistance III (300s)
            em.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 6000, 1));  // Regen II (300s)
            em.setCustomName("§5Void Enforcer");
            em.setCustomNameVisible(false);
        }
    }

    public void triggerRitualAndRevive(EnderDragon dyingDragon) {
        if (inRitual || isPhase2) return;
        inRitual = true;

        World world = dyingDragon.getWorld();
        Location ritualCenter = new Location(world, 0.5, 86.0, 0.5);

        // Remove the dying Phase 1 dragon cleanly BEFORE vanilla Free the End advancement or portal triggers
        dyingDragon.remove();
        bossBar.setTitle("§4§l§k|||§r §5§lTHE RITUAL HAS BEGUN §4§l§k|||");
        bossBar.setColor(BarColor.PURPLE);
        bossBar.setProgress(0.0);

        // Stop Phase 1 music & play Death Roar
        String deathRoarSound = plugin.getConfig().getString("sounds.death-roar", "dragonboss:death_roar");
        String p1Music = plugin.getConfig().getString("sounds.phase1-music", "dragonboss:phase1_music");
        for (Player p : world.getPlayers()) {
            p.stopSound(p1Music);
            p.playSound(p.getLocation(), deathRoarSound, SoundCategory.MASTER, 2.0f, 1.0f);
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 3.0f, 0.5f);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 4.0f, 0.4f);
            p.sendTitle("§4§lIT IS NOT OVER...", "§5Something darker answers the dragon's death...", 10, 70, 20);
        }

        // Ritual Cutscene Sequence (7 seconds total)
        new BukkitRunnable() {
            int tick = 0;

            @Override
            public void run() {
                tick += 5;

                // Spiral soul/void vortex & lightning at center
                for (int i = 0; i < 12; i++) {
                    double angle = (tick * 0.25) + (i * Math.PI / 6.0);
                    double radius = 12.0 - (tick / 14.0);
                    Location pLoc = ritualCenter.clone().add(Math.cos(angle) * radius, (tick % 20) * 0.3, Math.sin(angle) * radius);
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, pLoc, 6, 0.2, 0.2, 0.2, 0.05);
                    world.spawnParticle(Particle.DRAGON_BREATH, pLoc, 8, 0.3, 0.3, 0.3, 0.08);
                    world.spawnParticle(Particle.PORTAL, pLoc, 15, 0.5, 0.5, 0.5, 0.2);
                }

                if (tick % 20 == 0) {
                    world.strikeLightningEffect(ritualCenter.clone().add(random.nextInt(16) - 8, 0, random.nextInt(16) - 8));
                    world.playSound(ritualCenter, Sound.ENTITY_WARDEN_ROAR, 5.0f, 0.5f);
                }

                // T=60 ticks (3s): Shatter & Split the Island into 6 deformed chunks!
                if (tick == 60) {
                    islandSplitter.splitIslandIntoSix(world);
                    for (Player p : world.getPlayers()) {
                        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 4.0f, 0.4f);
                        p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 3.0f, 0.5f);
                        p.sendTitle("§c§lTHE END SHATTERS!", "§7The island fractures into the abyss!", 5, 45, 10);
                    }
                }

                // T=130 ticks (6.5s): Massive Ritual Shockwave Knockback + Levitation 25s + Slow Falling 45s + Revive!
                if (tick >= 130) {
                    cancel();
                    completeAwakening(world, ritualCenter);
                }
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    private void completeAwakening(World world, Location center) {
        // Knock back everyone within 50 blocks by 30 blocks + apply Levitation (25s) & Slow Falling (45s)
        for (Player p : world.getPlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 6.0f, 0.45f);
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 5.0f, 0.4f);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 5.0f, 0.5f);

            if (p.getLocation().distanceSquared(center) <= 50 * 50) {
                Vector away = p.getLocation().toVector().subtract(center.toVector());
                away.setY(0);
                if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
                away.normalize();

                // Safely relocate 30 blocks outward onto solid ground or safe air with Slow Falling
                Location knockTarget = p.getLocation().clone().add(away.multiply(30)).add(0, 4, 0);
                p.teleport(knockTarget);

                p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 25 * 20, 0, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 45 * 20, 0, false, true));
            }
            p.sendTitle("§4§lABYSSAL DRAGON AWAKENED", "§cSurvive the Cataclysm!", 10, 60, 20);
        }

        // Spawn the Awakened Phase 2 Dragon
        EnderDragon awakened = (EnderDragon) world.spawnEntity(center.clone().add(0, 10, 0), EntityType.ENDER_DRAGON);
        double p2Hp = plugin.getConfig().getDouble("phase2.max-health", 1000.0);
        awakened.getAttribute(Attribute.MAX_HEALTH).setBaseValue(p2Hp);
        awakened.setHealth(p2Hp);
        awakened.setPhase(EnderDragon.Phase.CIRCLING);
        awakened.setCustomName("§4§lABYSSAL WORLD-ENDER DRAGON");
        awakened.setCustomNameVisible(true);

        isPhase2 = true;
        inRitual = false;
        nextMusicLoopTime = 0L; // Force Phase 2 music to start immediately
        handleMusicLoop(world);

        // Spawn the 4 Immortal 40-Hit Ultimate Endermen
        abilityEngine.spawnUltimateSovereigns(world);
    }

    public void resetState() {
        isPhase2 = false;
        inRitual = false;
        spawnedFiftyEndermen = false;
        nextHalfHpAbilityTime = 0L;
        nextMusicLoopTime = 0L;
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
