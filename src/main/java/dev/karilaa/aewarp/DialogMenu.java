package dev.karilaa.aewarp;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

final class DialogMenu {
    record Button(Component label, Component tooltip, Consumer<DialogResponseView> action) {}

    final Player player;
    final Lang lang;
    final String title;
    final List<Component> lines = new ArrayList<>();
    final List<Supplier<DialogInput>> inputs = new ArrayList<>();
    final List<Button> buttons = new ArrayList<>();
    Material icon;
    final Button exit;
    private final BooleanSupplier current;
    private final AtomicBoolean consumed = new AtomicBoolean();

    DialogMenu(Player player, String titleKey, BooleanSupplier current, String exitKey, Runnable back) {
        this.player = player;
        this.lang = Lang.of(player);
        this.title = lang.tr(titleKey);
        this.current = current;
        exit = new Button(lang.line(exitKey, WHITE), null, back == null ? null : response -> back.run());
    }

    void button(String key, String hint, Runnable action) {
        button(lang.line(key, WHITE), hint, action);
    }

    void button(Component label, String hint, Runnable action) {
        buttons.add(new Button(label, hint == null ? null : lang.line(hint, GRAY), response -> action.run()));
    }

    void submit(String key, Consumer<DialogResponseView> action) {
        buttons.add(new Button(lang.line(key, GREEN), null, action));
    }

    // An async write may finish after another command has opened a new dialog or inventory.
    void resume(Runnable action) {
        if (!player.isOnline() || !current.getAsBoolean()) return;
        InventoryType type = player.getOpenInventory().getType();
        if ((type == InventoryType.CRAFTING || type == InventoryType.CREATIVE)
                && Messages.allowed(player, Messages.USE)) action.run();
    }

    void show(Plugin plugin) {
        Dialog dialog = Dialog.create(factory -> build(factory.empty(), plugin));
        player.closeInventory();
        player.showDialog(dialog);
    }

    void build(DialogRegistryEntry.Builder builder, Plugin plugin) {
        var body = new ArrayList<DialogBody>();
        for (Component line : lines) {
            if (icon != null && body.isEmpty()) {
                body.add(DialogBody.item(ItemStack.of(icon)).showTooltip(false)
                        .description(DialogBody.plainMessage(line, 260)).build());
            } else {
                body.add(DialogBody.plainMessage(line, 290));
            }
        }
        var base = DialogBase.builder(text(title, AQUA)).body(body)
                .inputs(inputs.stream().map(Supplier::get).toList()).canCloseWithEscape(true)
                .afterAction(DialogBase.DialogAfterAction.CLOSE).build();
        ActionButton back = render(plugin, exit);
        DialogType type = switch (buttons.size()) {
            case 0 -> DialogType.notice(back);
            case 1 -> DialogType.confirmation(render(plugin, buttons.getFirst()), back);
            default -> DialogType.multiAction(buttons.stream().map(b -> render(plugin, b)).toList(), back, 2);
        };
        builder.base(base).type(type);
    }

    void click(Plugin plugin, Button button, DialogResponseView response, Audience audience) {
        if (audience != player || !plugin.isEnabled() || !consumed.compareAndSet(false, true)) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> resume(() -> button.action().accept(response)));
    }

    private ActionButton render(Plugin plugin, Button button) {
        DialogAction action = null;
        if (button.action() != null) {
            var options = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(2)).build();
            action = DialogAction.customClick((response, audience) ->
                    click(plugin, button, response, audience), options);
        }
        return ActionButton.create(button.label(), button.tooltip(), 140, action);
    }
}
