package com.jerinex.dragonboss;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DomainManager implements CommandExecutor, TabCompleter {

    private static final int MIN_ROOM = 1;
    private static final int MAX_ROOM = 30;
    private static final long STALL_THRESHOLD_MS = 10_000L;

    private final DragonBossPlugin plugin;
    private final Map<Integer, Location> domainRooms = new HashMap<>();
    private final Map<Integer, DomainMatch> activeMatches = new HashMap<>();
    private final Map<UUID, Integer> playerToRoom = new HashMap<>();
    private BukkitTask matchMonitorTask;

    public DomainManager(DragonBossPlugin plugin) {
        this.plugin = plugin;
        loadRoomsFromConfig();
        startMatchMonitor();
    }

    private void loadRoomsFromConfig() {
        domainRooms.clear();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("domains");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                int id = Integer.parseInt(key);
                if (id < MIN_ROOM || id > MAX_ROOM) {
                    continue;
                }
                Location loc = section.getLocation(key);
                if (loc != null && loc.getWorld() != null) {
                    domainRooms.put(id, loc);
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can run /domain set <1-30>.", NamedTextColor.RED));
            return true;
        }

        if (!player.hasPermission("dragonboss.admin")) {
            player.sendMessage(Component.text("No permission.", NamedTextColor.RED));
            return true;
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
            int roomId;
            try {
                roomId = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                player.sendMessage(Component.text("Room number must be between 1 and 30.", NamedTextColor.RED));
                return true;
            }

            if (roomId < MIN_ROOM || roomId > MAX_ROOM) {
                player.sendMessage(Component.text("Room number must be between 1 and 30.", NamedTextColor.RED));
                return true;
            }

            Location loc = player.getLocation().clone();
            domainRooms.put(roomId, loc);
            plugin.getConfig().set("domains." + roomId, loc);
            plugin.saveConfig();

            player.sendMessage(Component.text("Infinity Castle Domain #" + roomId + " set at your current location.", NamedTextColor.GREEN));
            player.playSound(loc, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.MASTER, 1.0f, 1.2f);
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("clear")) {
            clearAllMatches();
            player.sendMessage(Component.text("Cleared all active Infinity Castle matches and unlocked the End Portal.", NamedTextColor.YELLOW));
            return true;
        }

        player.sendMessage(Component.text("Usage: /domain set <1-30> | /domain clear", NamedTextColor.YELLOW));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("set", "clear");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
            List<String> nums = new ArrayList<>();
            for (int i = MIN_ROOM; i <= MAX_ROOM; i++) {
                nums.add(String.valueOf(i));
            }
            return nums;
        }
        return List.of();
    }

    /**
     * Called when the Ender Dragon finally dies.
     * Teleports all players in the End into Infinity Castle rooms (max 2 per room).
     */
    public void startInfinityCastleFromEnd(World endWorld) {
        if (endWorld == null) {
            return;
        }

        List<Player> endPlayers = new ArrayList<>();
        for (Player p : endWorld.getPlayers()) {
            if (p.isOnline() && !p.isDead()) {
                endPlayers.add(p);
            }
        }

        if (endPlayers.isEmpty()) {
            return;
        }

        if (domainRooms.isEmpty()) {
            for (Player p : endPlayers) {
                p.sendMessage(Component.text("No Infinity Castle rooms are set! Use /domain set <1-30>.", NamedTextColor.RED));
            }
            return;
        }

        clearAllMatches();
        Collections.shuffle(endPlayers);

        List<Integer> availableRooms = new ArrayList<>(domainRooms.keySet());
        Collections.sort(availableRooms);

        int playerIndex = 0;
        for (int roomId : availableRooms) {
            if (playerIndex >= endPlayers.size()) {
                break;
            }

            Location roomCenter = domainRooms.get(roomId);
            if (roomCenter == null || roomCenter.getWorld() == null) {
                continue;
            }

            Player p1 = endPlayers.get(playerIndex++);
            Player p2 = (playerIndex < endPlayers.size()) ? endPlayers.get(playerIndex++) : null;

            if (p2 == null) {
                // Odd player out: teleport into the room with a solo survival notice
                p1.teleport(roomCenter);
                p1.playSound(roomCenter, Sound.ENTITY_WITHER_SPAWN, SoundCategory.MASTER, 1.0f, 0.7f);
                p1.sendMessage(Component.text("You were pulled into Infinity Castle Room #" + roomId + " with no opponent.", NamedTextColor.GOLD));
                continue;
            }

            // Offset p1 and p2 slightly inside the room facing each other
            Vector forward = roomCenter.getDirection().setY(0);
            if (forward.lengthSquared() < 0.001) {
                forward = new Vector(0, 0, 1);
            } else {
                forward.normalize();
            }

            Location spot1 = roomCenter.clone().subtract(forward.clone().multiply(3.0));
            Location spot2 = roomCenter.clone().add(forward.clone().multiply(3.0));
            spot1.setDirection(spot2.toVector().subtract(spot1.toVector()));
            spot2.setDirection(spot1.toVector().subtract(spot2.toVector()));

            p1.teleport(spot1);
            p2.teleport(spot2);

            p1.playSound(spot1, Sound.ENTITY_WITHER_SPAWN, SoundCategory.MASTER, 1.0f, 0.65f);
            p2.playSound(spot2, Sound.ENTITY_WITHER_SPAWN, SoundCategory.MASTER, 1.0f, 0.65f);

            sendPrivateKillOrder(p1, p2, roomId);
            sendPrivateKillOrder(p2, p1, roomId);

            DomainMatch match = new DomainMatch(roomId, p1.getUniqueId(), p2.getUniqueId(), System.currentTimeMillis());
            activeMatches.put(roomId, match);
            playerToRoom.put(p1.getUniqueId(), roomId);
            playerToRoom.put(p2.getUniqueId(), roomId);
        }
    }

    private void sendPrivateKillOrder(Player recipient, Player target, int roomId) {
        recipient.sendMessage(Component.empty());
        recipient.sendMessage(
                Component.text("❖ INFINITY CASTLE — DOMAIN #" + roomId + " ❖", NamedTextColor.DARK_RED, TextDecoration.BOLD)
        );
        recipient.sendMessage(
                Component.text("KILL ORDER: ", NamedTextColor.RED, TextDecoration.BOLD)
                        .append(Component.text("You must kill ", NamedTextColor.GRAY))
                        .append(Component.text(target.getName(), NamedTextColor.GOLD, TextDecoration.BOLD))
                        .append(Component.text(" to escape this domain!", NamedTextColor.GRAY))
        );
        recipient.sendMessage(
                Component.text("Warning: Going 10+ seconds without hitting each other will drain both of your lives.", NamedTextColor.DARK_PURPLE)
        );
        recipient.sendMessage(Component.empty());
    }

    public boolean isInfinityCastleActive() {
        return !activeMatches.isEmpty();
    }

    public boolean isPlayerInDomain(UUID playerId) {
        return playerToRoom.containsKey(playerId);
    }

    public boolean areOpponentsInSameDomain(UUID a, UUID b) {
        Integer roomA = playerToRoom.get(a);
        Integer roomB = playerToRoom.get(b);
        return roomA != null && roomA.equals(roomB);
    }

    public void recordCombatHit(UUID attackerId, UUID victimId) {
        Integer roomId = playerToRoom.get(attackerId);
        if (roomId == null) {
            return;
        }
        DomainMatch match = activeMatches.get(roomId);
        if (match != null && match.involves(attackerId) && match.involves(victimId)) {
            match.lastCombatTimestamp = System.currentTimeMillis();
        }
    }

    public void handlePlayerEliminatedOrLeft(UUID playerId) {
        Integer roomId = playerToRoom.remove(playerId);
        if (roomId == null) {
            return;
        }

        DomainMatch match = activeMatches.remove(roomId);
        if (match == null) {
            return;
        }

        UUID winnerId = match.getOpponent(playerId);
        if (winnerId != null) {
            playerToRoom.remove(winnerId);
            Player winner = Bukkit.getPlayer(winnerId);
            if (winner != null && winner.isOnline()) {
                winner.sendMessage(
                        Component.text("❖ DOMAIN CLEARED! ", NamedTextColor.GREEN, TextDecoration.BOLD)
                                .append(Component.text("Your opponent has fallen.", NamedTextColor.GRAY))
                );
                winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.MASTER, 1.0f, 1.0f);
            }
        }

        if (activeMatches.isEmpty()) {
            Bukkit.broadcast(
                    Component.text("❖ All Infinity Castle domains have concluded. The End Portal is unlocked!", NamedTextColor.LIGHT_PURPLE)
            );
        }
    }

    private void startMatchMonitor() {
        matchMonitorTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (activeMatches.isEmpty()) {
                    return;
                }

                long now = System.currentTimeMillis();
                Iterator> it = activeMatches.entrySet().iterator();

                while (it.hasNext()) {
                    Map.Entry<Integer, DomainMatch> entry = it.next();
                    DomainMatch match = entry.getValue();

                    Player p1 = Bukkit.getPlayer(match.player1);
                    Player p2 = Bukkit.getPlayer(match.player2);

                    if (p1 == null || !p1.isOnline() || p1.isDead()) {
                        it.remove();
                        playerToRoom.remove(match.player1);
                        if (p2 != null) {
                            playerToRoom.remove(match.player2);
                            p2.sendMessage(Component.text("❖ Your opponent disconnected or died. Domain cleared!", NamedTextColor.GREEN));
                        }
                        continue;
                    }

                    if (p2 == null || !p2.isOnline() || p2.isDead()) {
                        it.remove();
                        playerToRoom.remove(match.player2);
                        playerToRoom.remove(match.player1);
                        p1.sendMessage(Component.text("❖ Your opponent disconnected or died. Domain cleared!", NamedTextColor.GREEN));
                        continue;
                    }

                    long idleMs = now - match.lastCombatTimestamp;
                    if (idleMs >= STALL_THRESHOLD_MS) {
                        // Escalating anti-stall damage when neither player has hit the other for 10+ seconds
                        long extraSeconds = (idleMs - STALL_THRESHOLD_MS) / 1000L;
                        double stallDamage = Math.min(6.0, 2.0 + (extraSeconds * 0.5));

                        p1.damage(stallDamage);
                        p2.damage(stallDamage);

                        p1.playSound(p1.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1.0f, 1.2f);
                        p2.playSound(p2.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1.0f, 1.2f);

                        p1.sendActionBar(Component.text("FIGHT NOW! Anti-stall damage active (" + (10 + extraSeconds) + "s without hit)", NamedTextColor.RED, TextDecoration.BOLD));
                        p2.sendActionBar(Component.text("FIGHT NOW! Anti-stall damage active (" + (10 + extraSeconds) + "s without hit)", NamedTextColor.RED, TextDecoration.BOLD));
                    }
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void clearAllMatches() {
        activeMatches.clear();
        playerToRoom.clear();
    }

    private static final class DomainMatch {
        final int roomId;
        final UUID player1;
        final UUID player2;
        long lastCombatTimestamp;

        DomainMatch(int roomId, UUID player1, UUID player2, long createdAt) {
            this.roomId = roomId;
            this.player1 = player1;
            this.player2 = player2;
            this.lastCombatTimestamp = createdAt;
        }

        boolean involves(UUID id) {
            return player1.equals(id) || player2.equals(id);
        }

        UUID getOpponent(UUID id) {
            if (player1.equals(id)) {
                return player2;
            }
            if (player2.equals(id)) {
                return player1;
            }
            return null;
        }
    }
}
