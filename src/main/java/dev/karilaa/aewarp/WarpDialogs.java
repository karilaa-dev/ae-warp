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
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

final class WarpDialogs {
    private final Plugin plugin;
    private final WarpIndex index;

    WarpDialogs(Plugin plugin, WarpIndex index) {
        this.plugin = plugin;
        this.index = index;
    }

    void create(Player player, BiConsumer<String, Boolean> submit, Runnable back) {
        boolean hidden = index.defaultFor(player.getUniqueId()) == Visibility.HIDDEN;
        create(player, new Draft("", hidden, null), submit, back);
    }

    record Draft(String name, boolean hidden, String error) {
        Draft edited(String raw, String choice, Predicate<String> taken) {
            String input = raw == null || raw.length() > Warp.MAX_NAME_LENGTH ? "" : raw.strip();
            if (!"hidden".equals(choice) && !"profile".equals(choice)) {
                return new Draft(input, hidden, "dialog.selection");
            }
            boolean onlyMe = "hidden".equals(choice);
            if (!Warp.validName(input)) return new Draft(input, onlyMe, "error.name");
            return new Draft(input, onlyMe, taken.test(input) ? "dialog.duplicate" : null);
        }
    }

    private void create(Player player, Draft draft, BiConsumer<String, Boolean> submit, Runnable back) {
        Lang lang = Lang.of(player);
        var nameInput = DialogInput.text("name", lang.line("dialog.name", WHITE))
                .maxLength(Warp.MAX_NAME_LENGTH).initial(draft.name()).width(240).build();
        var visibility = DialogInput.singleOption("visibility", 240, List.of(
                OptionEntry.create("profile", lang.line("dialog.visible", AQUA), !draft.hidden()),
                OptionEntry.create("hidden", lang.line("dialog.hidden", LIGHT_PURPLE), draft.hidden())),
                text(lang.tr("dialog.visibility")), true);
        Component hint = draft.error() == null ? lang.line("dialog.create.hint", WHITE) : lang.line(draft.error(), RED);
        var owner = player.getUniqueId();
        show(player, lang.tr("dialog.create"), lang.tr("dialog.save"), hint, List.of(nameInput, visibility), response -> {
            Draft next = draft.edited(response.getText("name"), response.getText("visibility"),
                    name -> index.find(owner, owner, name).isPresent());
            if (next.error() == null) submit.accept(next.name(), next.hidden());
            else create(player, next, submit, back);
        }, back);
    }

    void profile(Player player, Consumer<String> submit, Runnable back) {
        Lang lang = Lang.of(player);
        show(player, lang.tr("dialog.profile"), lang.tr("dialog.open"), lang.line("dialog.profile.hint", WHITE),
                List.of(DialogInput.text("name", text(lang.tr("dialog.player"))).maxLength(32).width(220).build()),
                response -> {
                    String name = response.getText("name");
                    if (name != null && !name.isBlank() && name.length() <= 32) submit.accept(name.strip());
                    else back.run();
                }, back);
    }

    private void show(Player player, String title, String confirm, Component hint, List<DialogInput> inputs,
                      Consumer<DialogResponseView> submit, Runnable back) {
        var consumed = new AtomicBoolean();
        ActionButton yes = button(player, consumed, text(confirm, GREEN), submit);
        ActionButton no = button(player, consumed, Lang.of(player).line("button.back", WHITE), response -> back.run());
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(text(title, AQUA))
                        .body(List.of(DialogBody.plainMessage(hint, 270)))
                        .inputs(inputs).canCloseWithEscape(true)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.confirmation(yes, no)));
        player.closeInventory();
        player.showDialog(dialog);
    }

    private ActionButton button(Player player, AtomicBoolean consumed, Component title,
                                Consumer<DialogResponseView> action) {
        var options = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(2)).build();
        return ActionButton.create(title, null, 115, DialogAction.customClick((response, audience) -> {
            if (audience != player || !plugin.isEnabled() || !consumed.compareAndSet(false, true)) return;
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && Messages.allowed(player, Messages.USE)) action.accept(response);
            });
        }, options));
    }
}
