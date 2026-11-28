package com.jerinex.dragonboss;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

public class DragonBossPlugin extends JavaPlugin {

    private BossManager bossManager;
    private IslandSplitter islandSplitter;
    private AbilityEngine abilityEngine;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.islandSplitter = new IslandSplitter(this);
        this.abilityEngine = new AbilityEngine(this);
        this.bossManager = new BossManager(this, islandSplitter, abilityEngine);

        Bukkit.getPluginManager().registerEvents(new BossListener(this, bossManager, abilityEngine), this);
        bossManager.startMainLoop();
        getLogger().info("DragonBoss 1.21.11 enabled! Ready to annihilate players.");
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
            sender.sendMessage("§cUsage: /dragonboss <reset|phase2|testsplit>");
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
                    }
                }
            }
            case "testsplit" -> {
                if (sender instanceof Player p && p.getWorld().getEnvironment() == World.Environment.THE_END) {
                    islandSplitter.splitIslandIntoSix(p.getWorld());
                    sender.sendMessage("§eIsland fractured into 6 deformed chunks!");
                }
            }
        }
        return true;
    }

    public BossManager getBossManager() { return bossManager; }
    public AbilityEngine getAbilityEngine() { return abilityEngine; }
}
