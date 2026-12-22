package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.Messages.*;
import static net.kyori.adventure.text.format.NamedTextColor.GREEN;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

final class WarpActions {
    private final JavaPlugin plugin;
    private final WarpStore store;
    private final Runnable refreshMap;

    WarpActions(JavaPlugin plugin, WarpStore store, Runnable refreshMap) {
        this.plugin = plugin;
        this.store = store;
        this.refreshMap = refreshMap;
    }

    void create(Player player, String name, Optional<Boolean> hidden, Consumer<Warp> success) {
        if (!allowed(player, CREATE)) return;
        var result = store.create(player.getUniqueId(), player.getName(), name,
                Destination.from(player.getLocation()), hidden);
        complete(player, result, false, warp -> {
            created(player, warp);
            success.accept(warp);
        });
    }

    void setDefault(Player player, boolean hidden, Runnable success) {
        if (!allowed(player, USE)) return;
        complete(player, store.setDefault(player.getUniqueId(), hidden), false, visibility -> {
            defaultChanged(player, visibility);
            success.run();
        });
    }

    void visibility(Player player, Warp warp, Visibility next, Consumer<Warp> success) {
        if (!allowed(player, next == Visibility.PUBLIC ? PUBLISH : USE)) return;
        if (warp.visibility() == next) {
            player.sendMessage(Lang.of(player).line("visibility.changed", GREEN, warp.name(),
                    Lang.of(player).tr(next.key + ".hint")));
            return;
        }
        var result = store.visibility(player.getUniqueId(), warp, next);
        complete(player, result, warp.visibility() == Visibility.PUBLIC || next == Visibility.PUBLIC, updated -> {
            player.sendMessage(Lang.of(player).line("visibility.changed", GREEN, updated.name(),
                    Lang.of(player).tr(next.key + ".hint")));
            success.accept(updated);
        });
    }

    void move(Player player, Warp warp, Runnable success) {
        if (!allowed(player, CREATE)) return;
        var result = store.move(player.getUniqueId(), warp, Destination.from(player.getLocation()));
        complete(player, result, warp.visibility() == Visibility.PUBLIC, updated -> {
            player.sendMessage(Lang.of(player).line("chat.moved", GREEN, updated.name()));
            success.run();
        });
    }

    void delete(Player player, Warp warp, Runnable success) {
        if (!allowed(player, USE)) return;
        var result = store.delete(player.getUniqueId(), warp);
        complete(player, result, warp.visibility() == Visibility.PUBLIC, removed -> {
            player.sendMessage(Lang.of(player).line("chat.deleted", GREEN, removed.name()));
            success.run();
        });
    }

    void rememberName(Player player) {
        store.rememberName(player.getUniqueId(), player.getName()).whenComplete((changed, failure) -> {
            if (failure != null) {
                plugin.getLogger().log(Level.SEVERE, "Не удалось обновить ник владельца", failure);
            } else if (changed && plugin.isEnabled()) {
                plugin.getServer().getScheduler().runTask(plugin, refreshMap);
            }
        });
    }

    private <T> void complete(Player player, CompletableFuture<T> result, boolean updateMap, Consumer<T> success) {
        result.whenComplete((value, failure) -> {
            if (!plugin.isEnabled()) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
                if (cause == null) {
                    if (updateMap) refreshMap.run();
                    if (player.isOnline()) success.accept(value);
                } else if (cause instanceof WarpStore.Rejected rejected) {
                    if (player.isOnline()) error(player, rejected.getMessage(), rejected.arguments);
                } else {
                    plugin.getLogger().log(Level.SEVERE, "Ошибка записи в базу варпов", cause);
                    if (player.isOnline()) error(player, "error.save");
                }
            });
        });
    }
}
