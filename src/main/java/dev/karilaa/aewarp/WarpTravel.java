package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.Messages.*;
import static net.kyori.adventure.text.format.NamedTextColor.AQUA;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

final class WarpTravel implements Listener {
    private final JavaPlugin plugin;
    private final WarpIndex index;
    private final Map<UUID, Warp> pending = new HashMap<>();

    WarpTravel(JavaPlugin plugin, WarpIndex index) {
        this.plugin = plugin;
        this.index = index;
    }

    void go(Player player, Warp warp) {
        if (!allowed(player, USE)) return;
        UUID id = player.getUniqueId();
        if (!index.isCurrent(id, warp)) {
            error(player, "error.stale");
            return;
        }
        World world = plugin.getServer().getWorld(warp.destination().worldId());
        if (world == null) {
            error(player, "error.world", warp.destination().worldKey());
            return;
        }
        Location location = warp.destination().in(world);
        if (!world.getWorldBorder().isInside(location)) {
            error(player, "error.border");
            return;
        }
        if (pending.putIfAbsent(id, warp) != null) {
            error(player, "error.busy");
            return;
        }
        try {
            player.teleportAsync(location).whenComplete((ok, failure) -> {
                if (!plugin.isEnabled()) return;
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline() || !pending.remove(id, warp)) return;
                    if (failure != null) plugin.getLogger().log(Level.WARNING, "Ошибка телепортации", failure);
                    if (Boolean.TRUE.equals(ok)) {
                        player.sendActionBar(Lang.of(player).line("chat.arrived", AQUA, warp.name()));
                    } else {
                        error(player, "error.teleport");
                    }
                });
            });
        } catch (RuntimeException e) {
            pending.remove(id);
            plugin.getLogger().log(Level.WARNING, "Не удалось начать телепортацию", e);
            error(player, "error.start");
        }
    }

    // Chunk loading can take several ticks. Recheck access when Paper actually teleports.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.PLUGIN) return;
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Warp warp = pending.get(id);
        if (warp == null) return;
        Location to = event.getTo();
        Destination target = warp.destination();
        if (to.getWorld().getUID().equals(target.worldId()) && to.getX() == target.x()
                && to.getY() == target.y() && to.getZ() == target.z()
                && (!player.hasPermission(USE) || !index.isCurrent(id, warp))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }
}
