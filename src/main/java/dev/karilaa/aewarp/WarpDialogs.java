package dev.karilaa.aewarp;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

final class WarpDialogs {
    private final Plugin plugin;

    WarpDialogs(Plugin plugin) {
        this.plugin = plugin;
    }

    void create(Player player, boolean hidden, BiConsumer<String, Boolean> submit, Runnable back) {
        create(player, hidden, submit, back, null);
    }

    private void create(Player player, boolean hidden, BiConsumer<String, Boolean> submit, Runnable back,
                        String previousName) {
        Lang lang = Lang.of(player);
        boolean retry = previousName != null;
        show(player, lang.tr("dialog.create"), lang.tr("help.create"),
                lang.tr(retry ? "error.name" : "dialog.create.hint"),
                List.of(DialogInput.text("name", text(lang.tr("dialog.name"))).maxLength(Warp.MAX_NAME_LENGTH)
                                .initial(retry ? previousName : "").width(240).build(),
                        DialogInput.bool("hidden", text(lang.tr("dialog.hidden"))).initial(hidden).build()),
                response -> {
                    String name = response.getText("name");
                    Boolean onlyMe = response.getBoolean("hidden");
                    if (name == null || !Warp.validName(name.strip()) || onlyMe == null) {
                        String retryName = name != null && name.length() <= Warp.MAX_NAME_LENGTH ? name : "";
                        create(player, onlyMe != null ? onlyMe : hidden, submit, back, retryName);
                        return;
                    }
                    submit.accept(name.strip(), onlyMe);
                }, back);
    }

    void profile(Player player, Consumer<String> submit, Runnable back) {
        Lang lang = Lang.of(player);
        show(player, lang.tr("dialog.profile"), lang.tr("dialog.open"), lang.tr("dialog.profile.hint"),
                List.of(DialogInput.text("name", text(lang.tr("dialog.player"))).maxLength(32).width(220).build()),
                response -> {
                    String name = response.getText("name");
                    if (name != null && !name.isBlank() && name.length() <= 32) submit.accept(name.strip());
                    else back.run();
                }, back);
    }

    private void show(Player player, String title, String confirm, String hint, List<DialogInput> inputs,
                      Consumer<DialogResponseView> submit, Runnable back) {
        var consumed = new AtomicBoolean();
        ActionButton yes = button(player, consumed, confirm, submit);
        ActionButton no = button(player, consumed, Lang.of(player).tr("button.back"), response -> back.run());
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(text(title, AQUA))
                        .body(List.of(DialogBody.plainMessage(text(hint, GRAY), 300)))
                        .inputs(inputs).canCloseWithEscape(true)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.confirmation(yes, no)));
        player.closeInventory();
        player.showDialog(dialog);
    }

    private ActionButton button(Player player, AtomicBoolean consumed, String title,
                                Consumer<DialogResponseView> action) {
        var options = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(2)).build();
        return ActionButton.create(text(title), null, 110, DialogAction.customClick((response, audience) -> {
            if (audience != player || !plugin.isEnabled() || !consumed.compareAndSet(false, true)) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && Messages.allowed(player, Messages.USE)) action.accept(response);
            });
        }, options));
    }
}
