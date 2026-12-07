package com.yunexal.zomboid.state;

import com.yunexal.zomboid.storage.DatabaseManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class StateManager extends BukkitRunnable implements Listener {

    private final DatabaseManager db;
    private final Map<UUID, PlayerSurvivalState> cache = new ConcurrentHashMap<>();

    public StateManager(DatabaseManager db) {
        this.db = db;
    }

    public PlayerSurvivalState get(Player player) {
        return get(player.getUniqueId());
    }

    public PlayerSurvivalState get(UUID uuid) {
        return cache.computeIfAbsent(uuid, db::loadPlayerState);
    }

    public PlayerSurvivalState getIfLoaded(UUID uuid) {
        return cache.get(uuid);
    }

    public void loadOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            cache.put(player.getUniqueId(), db.loadPlayerState(player.getUniqueId()));
        }
    }

    public void saveAndFlushAll() {
        for (PlayerSurvivalState state : cache.values()) {
            db.savePlayerState(state);
        }
    }

    @Override
    public void run() {
        saveAndFlushAll();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        cache.put(uuid, db.loadPlayerState(uuid));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        PlayerSurvivalState state = cache.remove(uuid);
        if (state != null) {
            db.savePlayerState(state);
        }
    }
}
