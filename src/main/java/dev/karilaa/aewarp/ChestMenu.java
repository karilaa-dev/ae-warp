package dev.karilaa.aewarp;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.ITALIC;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

final class ChestMenu implements InventoryHolder {
    private final UUID viewer;
    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> buttons = new HashMap<>();
    private boolean queued;

    ChestMenu(Player player, int rows, String title) {
        viewer = player.getUniqueId();
        inventory = player.getServer().createInventory(this, rows * 9, text(title, DARK_GRAY));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    static ItemStack item(Material icon, NamedTextColor color, String name, Component... lines) {
        ItemStack stack = ItemStack.of(icon);
        stack.editMeta(meta -> {
            meta.customName(text(name, color).decoration(ITALIC, false));
            meta.lore(Arrays.stream(lines).map(line -> line.decoration(ITALIC, false)).toList());
        });
        return stack;
    }

    static ItemStack selected(ItemStack stack, boolean active) {
        if (active) stack.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return stack;
    }

    void frame(int row) {
        ItemStack glass = item(Material.GRAY_STAINED_GLASS_PANE, GRAY, " ");
        for (int i = row * 9; i < row * 9 + 9; i++) inventory.setItem(i, glass);
    }

    void button(int slot, ItemStack item, Consumer<ClickType> action) {
        inventory.setItem(slot, item);
        buttons.put(slot, action);
    }

    void button(int slot, ItemStack item, Runnable action) {
        button(slot, item, click -> action.run());
    }

    void open(Player player) {
        player.openInventory(inventory);
    }

    boolean showing(Player player) {
        return player.isOnline() && player.getUniqueId().equals(viewer) && current(player) == this;
    }

    static ChestMenu current(Player player) {
        Inventory top = player.getOpenInventory().getTopInventory();
        return top != null && top.getHolder() instanceof ChestMenu menu ? menu : null;
    }

    static final class Events implements Listener {
        private final JavaPlugin plugin;

        Events(JavaPlugin plugin) {
            this.plugin = plugin;
        }

        @EventHandler(ignoreCancelled = true)
        public void click(InventoryClickEvent event) {
            if (!(event.getView().getTopInventory().getHolder() instanceof ChestMenu menu)) return;
            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof Player player) || menu.queued) return;
            ClickType click = event.getClick();
            if (click != ClickType.LEFT && click != ClickType.RIGHT) return;
            Consumer<ClickType> action = menu.buttons.get(event.getRawSlot());
            if (action == null) return;
            // Inventory changes inside the click event can be overwritten by the server.
            menu.queued = true;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                menu.queued = false;
                if (menu.showing(player) && Messages.allowed(player, Messages.USE)) action.accept(click);
            });
        }

        @EventHandler
        public void drag(InventoryDragEvent event) {
            if (event.getView().getTopInventory().getHolder() instanceof ChestMenu) event.setCancelled(true);
        }
    }
}
