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
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DomainManager implements CommandExecutor, TabCompleter {

    private static final int MIN_ROOM = 1;
    private static final int MAX_ROOM = 30;
    private static final long DOMAIN_DURATION_MS = 120_000L; // 2 minutes
    private static final long STALL_THRESHOLD_MS = 10_000L;

    private final DragonBossPlugin plugin;
    private final Map<Integer, Location> domainRooms = new HashMap<>();
    private final Map<Integer, DomainMatch> activeMatches = new HashMap<>();
    private final Map<UUID, Integer> playerToRoom = new HashMap<>();
    private final Map<UUID, Location> returnLocations = new HashMap<>();
    private BukkitTask matchMonitorTask;

    public DomainManager(DragonBossPlugin plugin) {
        this.plugin = plugin;
        loadRoomsFromConfig();
        startMatchMonitor();
    }

    public void loadRoomsFromConfig() {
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
            sender.sendMessage(Component.text("Only players can run domain commands.", NamedTextColor.RED));
            return true;
        }

        if (!player.hasPermission("dragonboss.admin") && !player.isOp()) {
            player.sendMessage(Component.text("You need OP or dragonboss.admin to use this command.", NamedTextColor.RED));
            return true;
        }

        if (args.length == 0) {
            player.sendMessage(Component.text("Usage: /" + label + " set <1-30> | tp <1-30> | list | clear", NamedTextColor.YELLOW));
            return true;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("list")) {
            if (domainRooms.isEmpty()) {
                player.sendMessage(Component.text("No domain rooms set yet. Use /" + label + " set <1-30>.", NamedTextColor.YELLOW));
                return true;
            }
            List<Integer> sorted = new ArrayList<>(domainRooms.keySet());
            Collections.sort(sorted);
            player.sendMessage(Component.text("Configured Domain Rooms (" + sorted.size() + "/30): " + sorted, NamedTextColor.AQUA));
            return true;
        }

        if (sub.equals("clear")) {
            clearAllMatches();
            player.sendMessage(Component.text("Cleared all active Infinity Castle matches and unlocked the End Portal.", NamedTextColor.YELLOW));
            return true;
        }

        if (sub.equals("set")) {
            if (args.length < 2) {
                player.sendMessage(Component.text("Usage: /" + label + " set <1-30>", NamedTextColor.RED));
                return true;
            }
            int roomId = parseRoomNumber(player, args[1]);
            if (roomId == -1) {
                return true;
            }

            Location loc = player.getLocation().clone();
            domainRooms.put(roomId, loc);
            plugin.getConfig().set("domains." + roomId, loc);
            plugin.saveConfig();

            player.sendMessage(Component.text("Domain #" + roomId + " saved at your location!", NamedTextColor.GREEN));
            player.playSound(loc, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.MASTER, 1.0f, 1.2f);
            return true;
        }

        if (sub.equals("tp")) {
            if (args.length < 2) {
                player.sendMessage(Component.text("Usage: /" + label + " tp <1-30>", NamedTextColor.RED));
                return true;
            }
            int roomId = parseRoomNumber(player, args[1]);
            if (roomId == -1) {
                return true;
            }

            Location loc = domainRooms.get(roomId);
            if (loc == null || loc.getWorld() == null) {
                player.sendMessage(Component.text("Domain #" + roomId + " has not been set yet.", NamedTextColor.RED));
                return true;
            }

            player.teleport(loc);
            player.sendMessage(Component.text("Teleported to Domain #" + roomId + ".", NamedTextColor.GREEN));
            return true;
        }

        player.sendMessage(Component.text("Usage: /" + label + " set <1-30> | tp <1-30> | list | clear", NamedTextColor.YELLOW));
        return true;
    }

    private int parseRoomNumber(Player player, String raw) {
        try {
            int roomId = Integer.parseInt(raw);
            if (roomId < MIN_ROOM || roomId > MAX_ROOM) {
                player.sendMessage(Component.text("Room number must be between 1 and 30.", NamedTextColor.RED));
                return -1;
            }
            return roomId;
        } catch (NumberFormatException e) {
            player.sendMessage(Component.text("Room number must be a number from 1 to 30.", NamedTextColor.RED));
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("set", "tp", "list", "clear");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("set") || args[0].equalsIgnoreCase("tp"))) {
            List<String> nums = new ArrayList<>();
            for (int i = MIN_ROOM; i <= MAX_ROOM; i++) {
                nums.add(String.valueOf(i));
            }
            return nums;
        }
        return List.of();
    }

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
                p.sendMessage(Component.text("No Infinity Castle rooms are set! Use /domain set <1-30> or /ic set <1-30>.", NamedTextColor.RED));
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
                returnLocations.put(p1.getUniqueId(), p1.getLocation().clone());
                p1.teleport(roomCenter);
                p1.playSound(roomCenter, Sound.ENTITY_WITHER_SPAWN, SoundCategory.MASTER, 1.0f, 0.7f);
                p1.sendMessage(Component.text("You have to kill the person infront of you.", NamedTextColor.RED, TextDecoration.BOLD));
                playerToRoom.put(p1.getUniqueId(), roomId);
                continue;
            }

            returnLocations.put(p1.getUniqueId(), p1.getLocation().clone());
            returnLocations.put(p2.getUniqueId(), p2.getLocation().clone());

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

            sendPrivateKillOrder(p1);
            sendPrivateKillOrder(p2);

            long now = System.currentTimeMillis();
            DomainMatch match = new DomainMatch(roomId, p1.getUniqueId(), p2.getUniqueId(), now, now + DOMAIN_DURATION_MS);
            activeMatches.put(roomId, match);
            playerToRoom.put(p1.getUniqueId(), roomId);
            playerToRoom.put(p2.getUniqueId(), roomId);
        }
    }

    private void sendPrivateKillOrder(Player recipient) {
        recipient.sendMessage(Component.text("You have to kill the person infront of you.", NamedTextColor.RED, TextDecoration.BOLD));
    }

    private void teleportBackToSavedPosition(UUID playerId) {
        Location saved = returnLocations.remove(playerId);
        if (saved == null || saved.getWorld() == null) {
            return;
        }
        Player player = Bukkit.getPlayer(playerId);
        if (player != null && player.isOnline() && !player.isDead()) {
            player.teleport(saved);
        }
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
        returnLocations.remove(playerId);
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
            teleportBackToSavedPosition(winnerId);
            Player winner = Bukkit.getPlayer(winnerId);
            if (winner != null && winner.isOnline()) {
                winner.sendMessage(Component.text("Domain cleared!", NamedTextColor.GREEN));
                winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.MASTER, 1.0f, 1.0f);
            }
        }

        if (activeMatches.isEmpty()) {
            Bukkit.broadcast(Component.text("Infinity Castle ended. The End Portal is unlocked!", NamedTextColor.LIGHT_PURPLE));
        }
    }

    private void startMatchMonitor() {
        if (matchMonitorTask != null) {
            matchMonitorTask.cancel();
        }
        matchMonitorTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (activeMatches.isEmpty()) {
                    return;
                }

                long now = System.currentTimeMillis();
                List<Integer> roomIds = List.copyOf(activeMatches.keySet());

                for (Integer roomId : roomIds) {
                    DomainMatch match = activeMatches.get(roomId);
                    if (match == null) {
                        continue;
                    }

                    Player p1 = Bukkit.getPlayer(match.player1);
                    Player p2 = Bukkit.getPlayer(match.player2);

                    if (p1 == null || !p1.isOnline() || p1.isDead()) {
                        activeMatches.remove(roomId);
                        playerToRoom.remove(match.player1);
                        returnLocations.remove(match.player1);
                        if (p2 != null) {
                            playerToRoom.remove(match.player2);
                            teleportBackToSavedPosition(match.player2);
                        }
                        continue;
                    }

                    if (p2 == null || !p2.isOnline() || p2.isDead()) {
                        activeMatches.remove(roomId);
                        playerToRoom.remove(match.player2);
                        returnLocations.remove(match.player2);
                        playerToRoom.remove(match.player1);
                        teleportBackToSavedPosition(match.player1);
                        continue;
                    }

                    // 2-minute hard domain timer: return both players to their pre-domain locations
                    if (now >= match.expiresAtTimestamp) {
                        activeMatches.remove(roomId);
                        playerToRoom.remove(match.player1);
                        playerToRoom.remove(match.player2);

                        teleportBackToSavedPosition(match.player1);
                        teleportBackToSavedPosition(match.player2);

                        p1.sendMessage(Component.text("Infinity Castle time is up (2 minutes).", NamedTextColor.YELLOW));
                        p2.sendMessage(Component.text("Infinity Castle time is up (2 minutes).", NamedTextColor.YELLOW));

                        if (activeMatches.isEmpty()) {
                            Bukkit.broadcast(Component.text("Infinity Castle ended. The End Portal is unlocked!", NamedTextColor.LIGHT_PURPLE));
                        }
                        continue;
                    }

                    long idleMs = now - match.lastCombatTimestamp;
                    if (idleMs >= STALL_THRESHOLD_MS) {
                        long extraSeconds = (idleMs - STALL_THRESHOLD_MS) / 1000L;
                        double stallDamage = Math.min(6.0, 2.0 + (extraSeconds * 0.5));

                        p1.damage(stallDamage);
                        p2.damage(stallDamage);

                        p1.playSound(p1.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1.0f, 1.2f);
                        p2.playSound(p2.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1.0f, 1.2f);
                    }
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    public void clearAllMatches() {
        List<UUID> trackedIds = List.copyOf(returnLocations.keySet());
        for (UUID id : trackedIds) {
            teleportBackToSavedPosition(id);
        }
        activeMatches.clear();
        playerToRoom.clear();
        returnLocations.clear();
    }

    private static final class DomainMatch {
        final int roomId;
        final UUID player1;
        final UUID player2;
        long lastCombatTimestamp;
        final long expiresAtTimestamp;

        DomainMatch(int roomId, UUID player1, UUID player2, long createdAt, long expiresAt) {
            this.roomId = roomId;
            this.player1 = player1;
            this.player2 = player2;
            this.lastCombatTimestamp = createdAt;
            this.expiresAtTimestamp = expiresAt;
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
