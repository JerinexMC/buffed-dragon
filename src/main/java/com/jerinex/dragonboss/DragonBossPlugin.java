package com.jerinex.dragonboss;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.EnderDragon;
import org.bukkit.plugin.java.JavaPlugin;

public final class DragonBossPlugin extends JavaPlugin {

    public static final double ROAR_RADIUS = 1000.0;
    public static final double ROAR_RADIUS_SQ = ROAR_RADIUS * ROAR_RADIUS;

    public static final double ABILITY_RADIUS = 200.0;
    public static final double ABILITY_RADIUS_SQ = ABILITY_RADIUS * ABILITY_RADIUS;

    public static final double HEAL_THRESHOLD_RATIO = 0.10; // 10% HP

    private BossManager bossManager;
    private AbilityEngine abilityEngine;
    private IslandSplitter islandSplitter;
    private SphereArena sphereArena;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.islandSplitter = new IslandSplitter(this);
        this.sphereArena = new SphereArena(this);
        this.bossManager = new BossManager(this, islandSplitter, sphereArena);
        this.abilityEngine = new AbilityEngine(this, bossManager);

        Bukkit.getPluginManager().registerEvents(new BossListener(this, bossManager, abilityEngine), this);

        // Main boss & ability tick every 10 ticks (0.5s)
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (World world : Bukkit.getWorlds()) {
                for (EnderDragon dragon : world.getEntitiesByClass(EnderDragon.class)) {
                    if (dragon.isValid() && !dragon.isDead()) {
                        bossManager.ensureTracked(dragon);
                        abilityEngine.tickDragon(dragon);
                    }
                }
            }
        }, 20L, 10L);
    }

    @Override
    public void onDisable() {
        if (abilityEngine != null) {
            abilityEngine.clearAll();
        }
        if (sphereArena != null) {
            sphereArena.clearArena();
        }
        if (islandSplitter != null) {
            islandSplitter.clearSplits();
        }
        if (bossManager != null) {
            bossManager.clearAll();
        }
    }

    public BossManager getBossManager() {
        return bossManager;
    }

    public AbilityEngine getAbilityEngine() {
        return abilityEngine;
    }

    public IslandSplitter getIslandSplitter() {
        return islandSplitter;
    }

    public SphereArena getSphereArena() {
        return sphereArena;
    }
}
