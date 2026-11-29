package com.jerinex.dragonboss;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

public class AbilityEngine {

    private static final double ABILITY_RANGE = 200.0;
    private static final double ABILITY_RANGE_SQ = ABILITY_RANGE * ABILITY_RANGE;

    private final DragonBossPlugin plugin;
    private final Random random = new Random();

    private final Map<UUID, Integer> sovereignHitsRemaining = new HashMap<>();
    private final Set<UUID> weakWardens = new HashSet<>();
    private final Set<UUID> corruptedCrystals = new HashSet<>();
    private boolean domainActive = false;
    private boolean crystalOverdriveActive = false;
    private boolean rainActive = false;
    private boolean eatingBlocks = false;
    private boolean sculkActive = false;
    private long lastShinraTime = 0L;

    public AbilityEngine(DragonBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void reset() {
        sovereignHitsRemaining.clear();
        weakWardens.clear();
        corruptedCrystals.clear();
        domainActive = false;
        crystalOverdriveActive = false;
        rainActive = false;
        eatingBlocks = false;
        sculkActive = false;
    }

    public boolean isDomainActive() { return domainActive; }
    public boolean isCrystalOverdriveActive() { return crystalOverdriveActive; }
    public boolean isUltimateSovereign(UUID id) { return sovereignHitsRemaining.containsKey(id); }
    public boolean isWeakWarden(UUID id) { return weakWardens.contains(id); }

    private void sendNearbyChat(World world, Location dragonLoc, String message) {
        for (Player p : getNearbyPlayers(world, dragonLoc)) {
            p.sendMessage(message);
        }
    }

    public void spawnUltimateSovereigns(World world, Location dragonLoc) {
        int hitsReq = plugin.getConfig().getInt("phase2.sovereign-hits-required", 40);
        List<Player> players = getNearbyPlayers(world, dragonLoc);

        for (int i = 0; i < 4; i++) {
            double angle = i * (Math.PI / 2.0) + 0.5;
            double x = Math.cos(angle) * 14.0;
            double z = Math.sin(angle) * 14.0;
            Location spawnLoc = new Location(world, x, 78.0, z);

            Enderman em = (Enderman) world.spawnEntity(spawnLoc, EntityType.ENDERMAN);
            if (!em.isValid()) continue;

            AttributeInstance scaleAttr = em.getAttribute(Attribute.SCALE);
            if (scaleAttr != null) {
                scaleAttr.setBaseValue(2.0);
            }
            AttributeInstance maxHpAttr = em.getAttribute(Attribute.MAX_HEALTH);
            if (maxHpAttr != null) {
                maxHpAttr.setBaseValue(1024.0);
            }
            em.setHealth(1024.0);
            em.setPersistent(true);
            em.setRemoveWhenFarAway(false);
            em.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 999999, 1, true, false));
            em.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 999999, 0, true, false));
            em.setCustomName("§5§lVOID SOVEREIGN §8[§c" + hitsReq + " Hits§8]");
            em.setCustomNameVisible(true);

            if (!players.isEmpty()) {
                em.setTarget(players.get(i % players.size()));
            }
            sovereignHitsRemaining.put(em.getUniqueId(), hitsReq);
        }
    }

    public void handleSovereignHit(Enderman em, Player attacker) {
        UUID id = em.getUniqueId();
        if (!sovereignHitsRemaining.containsKey(id)) return;

        int left = sovereignHitsRemaining.get(id) - 1;
        em.setHealth(1024.0);
        em.setTarget(attacker);
        em.getWorld().playSound(em.getLocation(), Sound.BLOCK_ANVIL_LAND, 1.4f, 1.5f);
        em.getWorld().spawnParticle(Particle.CRIT, em.getLocation().add(0, 2.5, 0), 18, 0.5, 0.8, 0.5, 0.12);

        if (left <= 0) {
            sovereignHitsRemaining.remove(id);
            em.getWorld().playSound(em.getLocation(), Sound.ENTITY_WITHER_DEATH, 2.5f, 0.8f);
            em.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, em.getLocation().add(0, 1.5, 0), 3);
            attacker.sendMessage("§5§l[!] §dYou shattered a 2x VOID SOVEREIGN!");
            em.remove();
        } else {
            sovereignHitsRemaining.put(id, left);
            em.setCustomName("§5§lVOID SOVEREIGN §8[§c" + left + " Hits§8]");
        }
    }

    public void triggerSculkInvasionAndWardens(World world, Location dragonLoc) {
        sculkActive = true;
        sendNearbyChat(world, dragonLoc, "§3§l[SCULK INVASION] §bSculk spreads across the island as 3 Weak Wardens emerge!");
        for (Player p : getNearbyPlayers(world, dragonLoc)) {
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_EMERGE, 5.0f, 0.7f);
            p.playSound(p.getLocation(), Sound.BLOCK_SCULK_CATALYST_BLOOM, 5.0f, 0.6f);
        }

        new BukkitRunnable() {
            int radiusStep = 0;

            @Override
            public void run() {
                if (radiusStep > 110) {
                    cancel();
                    return;
                }
                int minR = radiusStep;
                int maxR = radiusStep + 18;
                int minRSq = minR * minR;
                int maxRSq = maxR * maxR;

                for (int x = -maxR; x <= maxR; x++) {
                    for (int z = -maxR; z <= maxR; z++) {
                        int dSq = x * x + z * z;
                        if (dSq < minRSq || dSq > maxRSq) continue;
                        for (int y = 30; y <= 105; y++) {
                            Block b = world.getBlockAt(x, y, z);
                            if (b.getType() == Material.END_STONE) {
                                b.setType(random.nextInt(10) == 0 ? Material.SCULK_CATALYST : Material.SCULK, false);
                            }
                        }
                    }
                }
                world.playSound(new Location(world, 0, 65, 0), Sound.BLOCK_SCULK_SPREAD, 4.0f, 0.8f);
                radiusStep += 18;
            }
        }.runTaskTimer(plugin, 0L, 4L);

        List<Player> targets = getNearbyPlayers(world, dragonLoc);
        for (int i = 0; i < 3; i++) {
            double angle = (i * (Math.PI * 2.0 / 3.0)) + 0.3;
            int wx = (int) Math.round(Math.cos(angle) * 20.0);
            int wz = (int) Math.round(Math.sin(angle) * 20.0);
            Block surface = world.getHighestBlockAt(wx, wz);
            Location emergeLoc = surface.getLocation().add(0.5, 1.0, 0.5);
            if (emergeLoc.getY() < 45) emergeLoc.setY(66.0);

            final Location finalEmergeLoc = emergeLoc;
            new BukkitRunnable() {
                int t = 0;

                @Override
                public void run() {
                    t += 5;
                    world.spawnParticle(Particle.BLOCK, finalEmergeLoc, 25, 0.8, 0.4, 0.8, 0.1, Material.SCULK.createBlockData());
                    world.spawnParticle(Particle.SCULK_SOUL, finalEmergeLoc.clone().add(0, 0.5, 0), 8, 0.5, 0.5, 0.5, 0.05);
                    world.playSound(finalEmergeLoc, Sound.BLOCK_SCULK_BREAK, 3.0f, 0.6f);

                    if (t >= 35) {
                        cancel();
                        Warden warden = (Warden) world.spawnEntity(finalEmergeLoc, EntityType.WARDEN);
                        warden.setCustomName(null);
                        warden.setCustomNameVisible(false);
                        warden.setPersistent(true);
                        warden.setRemoveWhenFarAway(false);

                        AttributeInstance dmgAttr = warden.getAttribute(Attribute.ATTACK_DAMAGE);
                        if (dmgAttr != null) dmgAttr.setBaseValue(dmgAttr.getBaseValue() * 0.5);
                        AttributeInstance speedAttr = warden.getAttribute(Attribute.MOVEMENT_SPEED);
                        if (speedAttr != null) speedAttr.setBaseValue(speedAttr.getBaseValue() * 0.5);
                        AttributeInstance kbAttr = warden.getAttribute(Attribute.ATTACK_KNOCKBACK);
                        if (kbAttr != null) kbAttr.setBaseValue(kbAttr.getBaseValue() * 0.5);

                        world.playSound(finalEmergeLoc, Sound.ENTITY_WARDEN_EMERGE, 5.0f, 0.85f);
                        world.spawnParticle(Particle.SONIC_BOOM, finalEmergeLoc.clone().add(0, 1.5, 0), 2);

                        if (!targets.isEmpty()) {
                            Player target = targets.get(random.nextInt(targets.size()));
                            warden.setAnger(target, 150);
                            warden.setTarget(target);
                        }
                        weakWardens.add(warden.getUniqueId());
                    }
                }
            }.runTaskTimer(plugin, i * 15L, 5L);
        }
    }

    public void applySculkGroundHazard(World world, Location dragonLoc) {
        if (!sculkActive) return;
        for (Player p : getNearbyPlayers(world, dragonLoc)) {
            Block standingOn = p.getLocation().getBlock().getRelative(BlockFace.DOWN);
            Block insideFeet = p.getLocation().getBlock();
            if (isSculkHazardBlock(standingOn.getType()) || isSculkHazardBlock(insideFeet.getType())) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 0, false, true));
                double newHp = Math.max(0.0, p.getHealth() - 3.0);
                p.playHurtAnimation(0);
                p.setHealth(newHp);
                p.getWorld().spawnParticle(Particle.SCULK_SOUL, p.getLocation().add(0, 0.3, 0), 6, 0.3, 0.2, 0.3, 0.03);
            }
        }
    }

    private boolean isSculkHazardBlock(Material mat) {
        return mat == Material.SCULK || mat == Material.SCULK_CATALYST || mat == Material.SCULK_VEIN;
    }

    public void triggerRandomBossAbility(World world, EnderDragon dragon) {
        Location dragonLoc = dragon.getLocation();
        List<Player> targets = getNearbyPlayers(world, dragonLoc);
        if (targets.isEmpty()) return;

        aggroAllEndermen(world, dragonLoc, targets);

        int roll = random.nextInt(8);
        switch (roll) {
            case 0, 1 -> startOneMinuteFireballRain(world, dragon);
            case 2 -> castDragonBreathCarpet(world, dragon, targets);
            case 3 -> castAbyssalDomain(world, dragonLoc, targets);
            case 4 -> castSingularityPull(world, dragonLoc, targets);
            case 5 -> castFlashStep(world, dragon, targets);
            case 6 -> castWingBladeSlashes(world, dragon);
            case 7 -> castMeteorSlam(world, dragon, targets);
        }
    }

    public void aggroAllEndermen(World world, Location dragonLoc, List<Player> targets) {
        if (targets.isEmpty()) return;
        for (Enderman em : world.getEntitiesByClass(Enderman.class)) {
            if (em.getLocation().distanceSquared(dragonLoc) > ABILITY_RANGE_SQ) continue;
            Player nearest = targets.stream()
                    .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(em.getLocation())))
                    .orElse(targets.get(0));
            em.setTarget(nearest);
        }
    }

    public void castScatteredBlockEat(World world, EnderDragon dragon) {
        if (eatingBlocks || dragon.isDead() || !dragon.isValid()) return;
        Location origin = dragon.getLocation().clone();
        if (getNearbyPlayers(world, origin).isEmpty()) return;

        eatingBlocks = true;
        world.playSound(origin, Sound.BLOCK_BEACON_DEACTIVATE, 6.0f, 0.35f);
        sendNearbyChat(world, origin, "§5§l[CHIBAKU DEVOUR] §dThe Dragon tears up 200 scattered blocks!");

        List<Block> candidates = new ArrayList<>();
        int attempts = 0;
        while (candidates.size() < 200 && attempts < 1800) {
            attempts++;
            double theta = random.nextDouble() * Math.PI * 2.0;
            double phi = Math.acos(2.0 * random.nextDouble() - 1.0);
            double r = 6.0 + Math.pow(random.nextDouble(), 0.65) * 48.0;

            int bx = (int) Math.round(origin.getX() + r * Math.sin(phi) * Math.cos(theta));
            int by = (int) Math.round(52.0 + (random.nextDouble() * 36.0));
            int bz = (int) Math.round(origin.getZ() + r * Math.sin(phi) * Math.sin(theta));

            Block b = world.getBlockAt(bx, by, bz);
            Material type = b.getType();
            if (type.isAir() || type == Material.BEDROCK || type == Material.OBSIDIAN || type == Material.BLACK_CONCRETE) {
                continue;
            }
            if (!candidates.contains(b)) {
                candidates.add(b);
            }
        }

        new BukkitRunnable() {
            int index = 0;

            @Override
            public void run() {
                if (dragon.isDead() || !dragon.isValid() || index >= candidates.size()) {
                    eatingBlocks = false;
                    world.playSound(dragon.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 6.0f, 0.45f);
                    world.spawnParticle(Particle.EXPLOSION_EMITTER, dragon.getLocation(), 3);
                    cancel();
                    return;
                }

                Location dragonLoc = dragon.getLocation();
                int batch = Math.min(20, candidates.size() - index);
                for (int i = 0; i < batch; i++) {
                    Block b = candidates.get(index++);
                    Material type = b.getType();
                    if (type.isAir() || type == Material.BEDROCK || type == Material.BLACK_CONCRETE) continue;

                    Location bCenter = b.getLocation().add(0.5, 0.5, 0.5);
                    b.setType(Material.AIR, false);

                    FallingBlock fb = world.spawnFallingBlock(bCenter, type.createBlockData());
                    fb.setDropItem(false);
                    fb.setHurtEntities(true);
                    Vector pull = dragonLoc.toVector().subtract(bCenter.toVector()).normalize().multiply(1.65);
                    pull.setY(Math.max(0.55, pull.getY()));
                    fb.setVelocity(pull);

                    world.spawnParticle(Particle.BLOCK, bCenter, 10, 0.3, 0.3, 0.3, 0.1, type.createBlockData());
                }
                world.playSound(dragonLoc, Sound.ENTITY_GENERIC_EAT, 3.0f, 0.5f);
                world.playSound(dragonLoc, Sound.BLOCK_STONE_BREAK, 2.5f, 0.6f);
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    public void startOneMinuteFireballRain(World world, EnderDragon dragon) {
        if (rainActive) return;
        rainActive = true;

        sendNearbyChat(world, dragon.getLocation(), "§6§l[FIREBALL RAIN] §cDragon Fireballs & Fireballs rain for 60 seconds!");
        for (Player p : getNearbyPlayers(world, dragon.getLocation())) {
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 4.0f, 0.5f);
        }

        new BukkitRunnable() {
            int ticksElapsed = 0;

            @Override
            public void run() {
                ticksElapsed += 5;
                if (ticksElapsed >= 1200 || dragon.isDead() || !dragon.isValid()) {
                    rainActive = false;
                    cancel();
                    return;
                }

                List<Player> players = getNearbyPlayers(world, dragon.getLocation());
                if (players.isEmpty()) return;

                int count = 4 + random.nextInt(3);
                for (int i = 0; i < count; i++) {
                    Player anchor = players.get(random.nextInt(players.size()));
                    double offsetX = random.nextInt(34) - 17;
                    double offsetZ = random.nextInt(34) - 17;
                    double spawnY = Math.min(132.0, Math.max(82.0, anchor.getLocation().getY() + 26.0 + random.nextInt(8)));

                    Location spawnLoc = new Location(
                            world,
                            anchor.getLocation().getX() + offsetX,
                            spawnY,
                            anchor.getLocation().getZ() + offsetZ
                    );

                    Location aimSpot = anchor.getLocation().clone().add(
                            random.nextInt(10) - 5,
                            0.5,
                            random.nextInt(10) - 5
                    );

                    Vector dir = aimSpot.toVector().subtract(spawnLoc.toVector()).normalize();
                    Vector vel = dir.clone().multiply(1.45);

                    if (i % 2 == 0) {
                        DragonFireball dBall = world.spawn(spawnLoc, DragonFireball.class, fb -> {
                            fb.setShooter(dragon);
                            fb.setDirection(dir);
                            fb.setVelocity(vel);
                        });
                        world.spawnParticle(Particle.DRAGON_BREATH, dBall.getLocation(), 6, 0.2, 0.2, 0.2, 0.02, 1.0f);
                    } else {
                        Fireball fBall = world.spawn(spawnLoc, Fireball.class, fb -> {
                            fb.setShooter(dragon);
                            fb.setDirection(dir);
                            fb.setVelocity(vel);
                            fb.setYield(3.0f);
                            fb.setIsIncendiary(true);
                        });
                        world.spawnParticle(Particle.FLAME, fBall.getLocation(), 8, 0.25, 0.25, 0.25, 0.03);
                    }
                }

                if (ticksElapsed % 20 == 0) {
                    world.playSound(dragon.getLocation(), Sound.ENTITY_ENDER_DRAGON_SHOOT, 4.0f, 0.65f);
                    world.playSound(dragon.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 3.5f, 0.55f);
                }
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    private void castDragonBreathCarpet(World world, EnderDragon dragon, List<Player> targets) {
        world.playSound(dragon.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 5.0f, 0.7f);
        sendNearbyChat(world, dragon.getLocation(), "§5§l[DRAGON BREATH] §dToxic breath pools across the arena!");
        for (int i = 0; i < 18; i++) {
            Player anchor = targets.get(random.nextInt(targets.size()));
            Location spot = anchor.getLocation().clone().add(random.nextInt(26) - 13, 0, random.nextInt(26) - 13);
            spot = world.getHighestBlockAt(spot).getLocation().add(0.5, 1.0, 0.5);

            AreaEffectCloud cloud = (AreaEffectCloud) world.spawnEntity(spot, EntityType.AREA_EFFECT_CLOUD);
            cloud.setParticle(Particle.DRAGON_BREATH, 1.0f);
            cloud.setRadius(4.5f);
            cloud.setDuration(180);
            cloud.setSource(dragon);
            cloud.addCustomEffect(new PotionEffect(PotionEffectType.INSTANT_DAMAGE, 1, 1), true);
            cloud.addCustomEffect(new PotionEffect(PotionEffectType.WITHER, 100, 1), true);
        }
    }

    private void castAbyssalDomain(World world, Location dragonLoc, List<Player> targets) {
        if (domainActive) return;
        domainActive = true;

        plugin.getBossManager().getBossBar().setTitle("§5§lDOMAIN EXPANSION: ABYSSAL HORIZON");
        plugin.getBossManager().getBossBar().setColor(BarColor.PURPLE);
        sendNearbyChat(world, dragonLoc, "§5§l[DOMAIN EXPANSION] §8Abyssal Horizon envelops nearby players!");

        for (Player p : targets) {
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 4.0f, 0.35f);
            p.playSound(p.getLocation(), Sound.AMBIENT_CAVE, 4.0f, 0.5f);
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 300, 0));
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 80, 0));
        }

        aggroAllEndermen(world, dragonLoc, targets);
        for (Enderman em : world.getEntitiesByClass(Enderman.class)) {
            if (em.getLocation().distanceSquared(dragonLoc) <= ABILITY_RANGE_SQ) {
                em.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 300, 2));
            }
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> domainActive = false, 300L);
    }

    // Real push velocity (no teleport) for nearby entities/players within 100 blocks (extra strong within 20 blocks)
    public void checkAlmightyPush(World world, EnderDragon dragon) {
        if (System.currentTimeMillis() - lastShinraTime < 12000L) return;
        Location center = dragon.getLocation();
        long closeCount = getNearbyPlayers(world, center).stream()
                .filter(p -> p.getLocation().distanceSquared(center) <= 20 * 20)
                .count();

        if (closeCount >= 1 && random.nextInt(3) == 0) {
            lastShinraTime = System.currentTimeMillis();
            world.playSound(center, Sound.ENTITY_WARDEN_SONIC_BOOM, 6.0f, 0.45f);
            world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 5.0f, 0.5f);
            world.spawnParticle(Particle.SONIC_BOOM, center, 16, 6, 3, 6, 0.1);
            world.spawnParticle(Particle.CLOUD, center, 150, 10, 3, 10, 0.5);
            sendNearbyChat(world, center, "§f§l[ALMIGHTY PUSH] §7The Dragon blasts everything outward!");

            for (Entity ent : world.getEntities()) {
                if (ent.getUniqueId().equals(dragon.getUniqueId())
                        || isUltimateSovereign(ent.getUniqueId())
                        || isWeakWarden(ent.getUniqueId())) {
                    continue;
                }
                double distSq = ent.getLocation().distanceSquared(center);
                if (distSq <= 100 * 100) {
                    Vector push = ent.getLocation().toVector().subtract(center.toVector());
                    if (push.lengthSquared() < 0.01) push = new Vector(1, 0.2, 0);
                    push.normalize();

                    double strength = distSq <= 20 * 20 ? 5.5 : 3.2;
                    Vector launch = new Vector(push.getX() * strength, 0.75, push.getZ() * strength);
                    ent.setVelocity(launch);

                    if (ent instanceof Player p && p.getGameMode() != GameMode.SPECTATOR) {
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 100, 0));
                    }
                }
            }
        }
    }

    private void castSingularityPull(World world, Location dragonLoc, List<Player> targets) {
        Location core = dragonLoc.clone().add(0, 18.0, 0);
        world.playSound(core, Sound.BLOCK_BEACON_DEACTIVATE, 6.0f, 0.4f);
        sendNearbyChat(world, dragonLoc, "§5§l[CHIBAKU TENSEI] §dGravity pulls nearby players upward!");

        for (Player p : targets) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 60, 7, false, true));
        }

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
                    for (Player p : getNearbyPlayers(world, dragonLoc)) {
                        p.removePotionEffect(PotionEffectType.LEVITATION);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 35, 0));
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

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

        victim.setCooldown(Material.SHIELD, 100);
        applyFiveTapDamage(victim);
        sendNearbyChat(world, strikeLoc, "§4§l[FLASH STEP] §cThe Dragon struck " + victim.getName() + " and disabled their shield!");
    }

    private void castWingBladeSlashes(World world, EnderDragon dragon) {
        Location origin = dragon.getLocation().clone();
        world.playSound(origin, Sound.ENTITY_ENDER_DRAGON_FLAP, 5.0f, 0.5f);
        sendNearbyChat(world, origin, "§f§l[WING SLASHES] §7Wind blades sweep outward!");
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

                    for (Player p : getNearbyPlayers(world, origin)) {
                        if (p.getLocation().distanceSquared(ground) <= 3.2 * 3.2) {
                            applyFiveTapDamage(p);
                        }
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    private void castMeteorSlam(World world, EnderDragon dragon, List<Player> targets) {
        sendNearbyChat(world, dragon.getLocation(), "§6§l[METEOR SLAM] §cMeteors crash down around nearby players!");
        for (Player p : targets) {
            p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 5.0f, 0.5f);

            for (int m = 0; m < 4; m++) {
                Location impactTarget = p.getLocation().clone().add(
                        random.nextInt(14) - 7,
                        0,
                        random.nextInt(14) - 7
                );
                impactTarget = world.getHighestBlockAt(impactTarget).getLocation().add(0.5, 0.5, 0.5);

                Location skyOrigin = impactTarget.clone().add(
                        random.nextInt(16) - 8,
                        32.0 + (m * 5.0),
                        random.nextInt(16) - 8
                );

                world.spawnParticle(Particle.FLAME, impactTarget.clone().add(0, 0.5, 0), 35, 2.2, 0.2, 2.2, 0.05);
                world.spawnParticle(Particle.SMOKE, impactTarget.clone().add(0, 0.5, 0), 25, 2.2, 0.2, 2.2, 0.04);

                Vector dir = impactTarget.toVector().subtract(skyOrigin.toVector()).normalize();
                Vector vel = dir.clone().multiply(1.7);

                Fireball meteor = world.spawn(skyOrigin, Fireball.class, fb -> {
                    fb.setShooter(dragon);
                    fb.setDirection(dir);
                    fb.setVelocity(vel);
                    fb.setYield(4.0f);
                    fb.setIsIncendiary(true);
                });

                final Location finalImpact = impactTarget;
                new BukkitRunnable() {
                    int life = 0;

                    @Override
                    public void run() {
                        life += 2;
                        if (meteor.isDead() || !meteor.isValid() || life >= 60) {
                            world.spawnParticle(Particle.EXPLOSION_EMITTER, finalImpact, 2);
                            world.spawnParticle(Particle.FLAME, finalImpact, 45, 3.0, 1.5, 3.0, 0.12);
                            world.spawnParticle(Particle.SONIC_BOOM, finalImpact.clone().add(0, 1, 0), 2);
                            world.strikeLightningEffect(finalImpact);
                            world.playSound(finalImpact, Sound.ENTITY_GENERIC_EXPLODE, 4.0f, 0.55f);
                            world.playSound(finalImpact, Sound.ENTITY_WARDEN_SONIC_BOOM, 3.5f, 0.5f);

                            for (Player victim : getNearbyPlayers(world, finalImpact)) {
                                if (victim.getLocation().distanceSquared(finalImpact) <= 4.5 * 4.5) {
                                    applyFiveTapDamage(victim);
                                }
                            }
                            cancel();
                            return;
                        }
                        world.spawnParticle(Particle.FLAME, meteor.getLocation(), 14, 0.4, 0.4, 0.4, 0.04);
                        world.spawnParticle(Particle.LARGE_SMOKE, meteor.getLocation(), 10, 0.4, 0.4, 0.4, 0.03);
                    }
                }.runTaskTimer(plugin, 0L, 2L);
            }
        }
    }

    public void triggerCrystalOverdrive(World world, Location crystalLoc) {
        crystalOverdriveActive = true;
        world.playSound(crystalLoc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 5.0f, 0.5f);
        world.strikeLightningEffect(crystalLoc);
        sendNearbyChat(world, crystalLoc, "§6§l[CRYSTAL OVERDRIVE] §cThe Dragon absorbs the shattered crystal energy!");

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
                    for (Player p : getNearbyPlayers(world, corrupted.getLocation())) {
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

    public void applyFiveTapDamage(Player player) {
        int hitsToKill = plugin.getConfig().getInt("phase2.hits-to-kill-player", 5);
        AttributeInstance maxHpAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHp = maxHpAttr != null ? maxHpAttr.getValue() : 20.0;
        double exactDamage = (maxHp / hitsToKill) + 0.25;
        double newHp = player.getHealth() - exactDamage;

        player.playHurtAnimation(0);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.5f, 0.7f);
        player.setHealth(Math.max(0.0, newHp));
    }

    private List<Player> getNearbyPlayers(World world, Location center) {
        List<Player> list = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR
                    && p.getLocation().distanceSquared(center) <= ABILITY_RANGE_SQ) {
                list.add(p);
            }
        }
        return list;
    }
}
