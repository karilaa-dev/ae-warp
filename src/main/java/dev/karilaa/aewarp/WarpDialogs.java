package dev.karilaa.aewarp;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.bukkit.Material;
import org.bukkit.entity.Player;

final class WarpDialogs {
    private final WarpIndex index;
    private final WarpActions actions;
    private final WarpTravel travel;
    private final Consumer<DialogMenu> presenter;
    private final Map<Player, Object> sessions = new WeakHashMap<>();

    WarpDialogs(WarpIndex index, WarpActions actions, WarpTravel travel, Consumer<DialogMenu> presenter) {
        this.index = index;
        this.actions = actions;
        this.travel = travel;
        this.presenter = presenter;
    }

    private DialogMenu menu(Player player, String title, Runnable back) {
        return menu(player, title, back == null ? "list.close" : "button.back", back);
    }

    private DialogMenu menu(Player player, String title, String exitKey, Runnable back) {
        Object token = new Object();
        sessions.put(player, token);
        return new DialogMenu(player, title, () -> sessions.get(player) == token, exitKey, back);
    }

    void invalidate(Player player) {
        sessions.remove(player);
    }

    void home(Player player, WarpMenus menus) {
        var menu = menu(player, "help.title", null);
        Lang lang = menu.lang;
        menu.icon = Material.COMPASS;
        menu.lines.add(lang.line("dialog.browse", WHITE));
        menu.button(lang.line("list.global", AQUA), "list.global.hint", () -> menus.global(player));
        menu.button(lang.line("list.mine", LIGHT_PURPLE), "list.mine.hint", () -> menus.mine(player));
        menu.button("list.all", "list.all.hint", () -> menus.all(player, false));
        menu.button("list.unpublished", "list.unpublished.hint", () -> menus.all(player, true));
        menu.button("dialog.players", "dialog.players.hint", () -> menus.players(player));
        menu.button("list.find", "dialog.profile.hint", () -> profile(player, name -> menus.profile(player, name),
                () -> menus.home(player)));
        menu.button(lang.line("search.title", AQUA), "search.hint", () -> menus.search(player));
        if (player.hasPermission(Messages.CREATE)) {
            menu.button(lang.line("list.add", GREEN), "list.add.hint", () -> menus.create(player, () -> menus.home(player)));
        }
        menu.button("dialog.defaults", "list.hide.existing", () -> menus.defaults(player));
        menu.button("list.help", "list.help.commands", () -> menus.help(player));
        presenter.accept(menu);
    }

    void help(Player player, Runnable back) {
        var menu = menu(player, "list.help", back);
        menu.lines.add(menu.lang.line("card.left", AQUA));
        menu.lines.add(menu.lang.line("list.help.right", AQUA));
        for (String key : Messages.HELP_LINES) menu.lines.add(menu.lang.line(key, WHITE));
        menu.lines.add(menu.lang.line("dialog.help.defaults", WHITE));
        presenter.accept(menu);
    }

    void defaults(Player player, Runnable back) {
        var menu = menu(player, "dialog.defaults", back);
        boolean hidden = index.defaultFor(player.getUniqueId()) == Visibility.HIDDEN;
        menu.lines.add(menu.lang.line("list.hide.existing", GRAY));
        menu.inputs.add(() -> visibilityInput(menu.lang, hidden));
        menu.submit("dialog.apply", response -> {
            String choice = response.getText("visibility");
            if (!validVisibility(choice)) defaults(player, back);
            else if (hidden == choice.equals("hidden")) back.run();
            else actions.setDefault(player, choice.equals("hidden"), () -> menu.resume(back));
        });
        presenter.accept(menu);
    }

    private static boolean validVisibility(String choice) {
        return "hidden".equals(choice) || "profile".equals(choice);
    }

    private static DialogInput visibilityInput(Lang lang, boolean hidden) {
        return DialogInput.singleOption("visibility", 250, List.of(
                OptionEntry.create("profile", lang.line("dialog.visible", AQUA), !hidden),
                OptionEntry.create("hidden", lang.line("dialog.hidden", LIGHT_PURPLE), hidden)),
                text(lang.tr("dialog.visibility")), true);
    }

    void create(Player player, Consumer<Warp> success, Runnable back) {
        boolean hidden = index.defaultFor(player.getUniqueId()) == Visibility.HIDDEN;
        create(player, new Draft("", hidden, null), success, back);
    }

    record Draft(String name, boolean hidden, String error) {
        Draft edited(String raw, String choice, Predicate<String> taken) {
            String input = raw == null || raw.length() > Warp.MAX_NAME_LENGTH ? "" : raw.strip();
            if (!validVisibility(choice)) return new Draft(input, hidden, "dialog.selection");
            boolean onlyMe = "hidden".equals(choice);
            if (!Warp.validName(input)) return new Draft(input, onlyMe, "error.name");
            return new Draft(input, onlyMe, taken.test(input) ? "dialog.duplicate" : null);
        }
    }

    private void create(Player player, Draft draft, Consumer<Warp> success, Runnable back) {
        var menu = menu(player, "dialog.create", back);
        Lang lang = menu.lang;
        menu.lines.add(draft.error() == null ? lang.line("dialog.create.hint", WHITE) : lang.line(draft.error(), RED));
        menu.inputs.add(() -> DialogInput.text("name", lang.line("dialog.name", WHITE))
                .maxLength(Warp.MAX_NAME_LENGTH).initial(draft.name()).width(250).build());
        menu.inputs.add(() -> visibilityInput(lang, draft.hidden()));
        var owner = player.getUniqueId();
        menu.submit("dialog.save", response -> {
            Draft next = draft.edited(response.getText("name"), response.getText("visibility"),
                    name -> index.find(owner, owner, name).isPresent());
            if (next.error() == null) {
                actions.create(player, next.name(), Optional.of(next.hidden()),
                        warp -> menu.resume(() -> success.accept(warp)));
            } else create(player, next, success, back);
        });
        presenter.accept(menu);
    }

    void profile(Player player, Consumer<String> submit, Runnable back) {
        var menu = menu(player, "dialog.profile", back);
        menu.lines.add(menu.lang.line("dialog.profile.hint", WHITE));
        menu.inputs.add(() -> DialogInput.text("name", text(menu.lang.tr("dialog.player")))
                .maxLength(32).width(220).build());
        menu.submit("dialog.open", response -> {
            String name = response.getText("name");
            if (name != null && !name.isBlank() && name.length() <= 32) submit.accept(name.strip());
            else back.run();
        });
        presenter.accept(menu);
    }

    void search(Player player, WarpSearch previous, Consumer<WarpSearch> submit, Runnable back) {
        var menu = menu(player, "search.title", back);
        Lang lang = menu.lang;
        menu.icon = Material.SPYGLASS;
        menu.lines.add(lang.line("search.hint", WHITE));
        menu.inputs.add(() -> DialogInput.text("name", lang.line("search.name", WHITE))
                .initial(previous.name()).maxLength(Warp.MAX_NAME_LENGTH).width(250).build());
        menu.inputs.add(() -> DialogInput.text("owner", lang.line("dialog.player", WHITE))
                .initial(previous.owner()).maxLength(32).width(250).build());
        menu.inputs.add(() -> DialogInput.text("world", lang.line("search.world", WHITE))
                .initial(previous.world()).maxLength(128).width(250).build());
        menu.inputs.add(() -> DialogInput.singleOption("scope", 250, WarpSearch.SCOPES.stream()
                .map(scope -> OptionEntry.create(scope, lang.line("search." + scope, AQUA),
                        scope.equals(previous.scope()))).toList(), lang.line("search.scope", WHITE), true));
        menu.submit("search.submit", response -> {
            var query = WarpSearch.parse(response.getText("name"), response.getText("owner"),
                    response.getText("world"), response.getText("scope"));
            if (query != null) submit.accept(query);
            else search(player, previous, submit, back);
        });
        presenter.accept(menu);
    }

    private static void describe(DialogMenu menu, Warp warp) {
        var point = warp.destination();
        menu.icon = WarpMenus.worldIcon(point);
        menu.lines.add(text(warp.name(), AQUA));
        menu.lines.add(text(point.worldKey() + "   " + point.coordinates(), GRAY));
        menu.lines.add(menu.lang.line(warp.visibility().key, WarpMenus.color(warp.visibility())));
        menu.lines.add(menu.lang.line(warp.visibility().key + ".hint", WHITE));
    }

    void edit(Player player, Warp warp, Runnable back) {
        if (!index.isCurrent(player.getUniqueId(), warp) || !warp.ownerId().equals(player.getUniqueId())) {
            Messages.error(player, "error.unavailable");
            return;
        }
        var menu = menu(player, "edit.title", back);
        describe(menu, warp);
        menu.button("dialog.teleport", null, () -> travel.go(player, warp));
        for (var next : Visibility.values()) {
            if (next == warp.visibility() || next == Visibility.PUBLIC && !player.hasPermission(Messages.PUBLISH)) continue;
            menu.button(menu.lang.line(next.key + ".action", WarpMenus.color(next)), next.key + ".hint",
                    () -> actions.visibility(player, warp, next, result -> menu.resume(() -> edit(player, result, back))));
        }
        if (player.hasPermission(Messages.CREATE)) {
            menu.button(menu.lang.line("edit.move", GOLD), "edit.move.hint",
                    () -> confirm(player, warp, false, back));
        }
        menu.button(menu.lang.line("edit.remove", RED), "edit.confirm",
                () -> confirm(player, warp, true, back));
        presenter.accept(menu);
    }

    void confirm(Player player, Warp warp, boolean delete, Runnable back) {
        String key = delete ? "confirm.delete" : "confirm.move";
        var menu = menu(player, key + ".title", "confirm.cancel", () -> edit(player, warp, back));
        describe(menu, warp);
        menu.lines.add(menu.lang.line(key + ".hint", delete ? RED : GOLD));
        menu.button(menu.lang.line(delete ? "edit.remove" : "edit.move", delete ? RED : GOLD), null, () -> {
            Runnable done = () -> menu.resume(back);
            if (delete) actions.delete(player, warp, done);
            else actions.move(player, warp, done);
        });
        presenter.accept(menu);
    }
}
