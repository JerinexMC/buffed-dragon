package com.jerinex.dragonboss;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class DragonBossPlugin extends JavaPlugin {

    private BossManager bossManager;
    private SphereArena sphereArena;
    private AbilityEngine abilityEngine;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.sphereArena = new SphereArena(this);
        this.abilityEngine = new AbilityEngine(this);
        this.bossManager = new BossManager(this, sphereArena, abilityEngine);

        Bukkit.getPluginManager().registerEvents(new BossListener(this, bossManager, abilityEngine, sphereArena), this);
        bossManager.startMainLoop();
        getLogger().info("DragonBoss 1.21.11 enabled!");
    }

    @Override
    public void onDisable() {
        if (bossManager != null) {
            bossManager.cleanup();
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("dragonboss.admin")) return true;
        if (args.length == 0) {
            sender.sendMessage("§cUsage: /dragonboss <reset|phase2|rain|sculk>");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "reset" -> {
                bossManager.resetState();
                sender.sendMessage("§aDragonBoss state reset to Phase 1.");
            }
            case "phase2" -> {
                if (sender instanceof Player p && p.getWorld().getEnvironment() == World.Environment.THE_END) {
                    EnderDragon dragon = p.getWorld().getEntitiesByClass(EnderDragon.class).stream().findFirst().orElse(null);
                    if (dragon != null) {
                        bossManager.triggerRitualAndRevive(dragon);
                        sender.sendMessage("§5Triggered Phase 2 Ritual!");
                    } else {
                        sender.sendMessage("§cNo Ender Dragon found in The End.");
                    }
                }
            }
            case "rain" -> {
                if (sender instanceof Player p && p.getWorld().getEnvironment() == World.Environment.THE_END) {
                    EnderDragon dragon = p.getWorld().getEntitiesByClass(EnderDragon.class).stream().findFirst().orElse(null);
                    if (dragon != null) {
                        abilityEngine.startOneMinuteFireballRain(p.getWorld(), dragon);
                        sender.sendMessage("§6Started 1-minute Dragon Ball & Fireball rain!");
                    }
                }
            }
            case "sculk" -> {
                if (sender instanceof Player p && p.getWorld().getEnvironment() == World.Environment.THE_END) {
                    EnderDragon dragon = p.getWorld().getEntitiesByClass(EnderDragon.class).stream().findFirst().orElse(null);
                    Location center = dragon != null ? dragon.getLocation() : p.getLocation();
                    abilityEngine.triggerSculkInvasionAndWardens(p.getWorld(), center);
                    sender.sendMessage("§3Triggered Sculk Invasion & 3 Weak Wardens!");
                }
            }
        }
        return true;
    }

    public BossManager getBossManager() { return bossManager; }
    public AbilityEngine getAbilityEngine() { return abilityEngine; }
    public SphereArena getSphereArena() { return sphereArena; }
}
