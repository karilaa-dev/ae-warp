package dev.karilaa.aewarp;

import java.io.IOException;
import java.sql.SQLException;
import java.util.logging.Level;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class AeWarpPlugin extends JavaPlugin implements Listener {
    private WarpStore store;
    private WarpActions actions;
    private MapOverlay overlay = () -> {};

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            store = new WarpStore(getDataFolder().toPath().resolve("warps.db"),
                    getConfig().getInt("max-warps-per-player"));
        } catch (IOException | SQLException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "Cannot load warps.db. Disabling AeWarp to preserve saved data.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        var manager = getServer().getPluginManager();
        if (getConfig().getBoolean("bluemap", true) && manager.isPluginEnabled("BlueMap")) {
            try {
                overlay = new BlueMapOverlay(this, store.index(), Lang.from(getConfig().getString("bluemap-language", "ru")));
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.WARNING, "Could not connect to BlueMap. Warps will work without markers.", e);
            }
        }

        actions = new WarpActions(this, store, overlay::refresh);
        var travel = new WarpTravel(this, store.index());
        var dialogs = new WarpDialogs(store.index(), actions, travel, this::showDialog);
        var menus = new WarpMenus(store.index(), actions, travel, dialogs,
                getConfig().getBoolean("hybrid-menus", true));
        new WarpCommands(store.index(), menus, actions, travel).register(this);
        manager.registerEvents(this, this);
        manager.registerEvents(travel, this);
        manager.registerEvents(new ChestMenu.Events(this), this);
        getServer().getOnlinePlayers().forEach(actions::rememberName);
    }

    void showDialog(DialogMenu menu) {
        menu.show(this);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        actions.rememberName(event.getPlayer());
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        getServer().getScheduler().runTask(this, overlay::refresh);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldUnload(WorldUnloadEvent event) {
        getServer().getScheduler().runTask(this, overlay::refresh);
    }

    @Override
    public void onDisable() {
        try {
            for (Player player : getServer().getOnlinePlayers()) {
                if (ChestMenu.current(player) != null) player.closeInventory();
            }
            overlay.close();
        } finally {
            if (store != null) {
                try {
                    store.close();
                } catch (SQLException e) {
                    getLogger().log(Level.SEVERE, "Could not close warps.db", e);
                }
            }
        }
    }
}
