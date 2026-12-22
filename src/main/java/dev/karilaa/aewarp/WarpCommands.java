package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.Messages.*;
import static dev.karilaa.aewarp.Visibility.*;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

final class WarpCommands implements BasicCommand {
    private static final List<String> COMMANDS = List.of("mine", "player", "all", "unpublished", "create", "go", "edit",
            "publish", "unpublish", "hide", "show", "default", "delete", "help");
    private final WarpIndex index;
    private final WarpMenus menus;
    private final WarpActions actions;
    private final WarpTravel travel;

    WarpCommands(WarpIndex index, WarpMenus menus, WarpActions actions, WarpTravel travel) {
        this.index = index;
        this.menus = menus;
        this.actions = actions;
        this.travel = travel;
    }

    void register(JavaPlugin plugin) {
        plugin.registerCommand("warp", "Warps / Варпы", List.of("warps"), this);
        plugin.registerCommand("setwarp", "Create warp / Создать варп", shortcut("create"));
        plugin.registerCommand("delwarp", "Delete warp / Удалить варп", shortcut("delete"));
    }

    private BasicCommand shortcut(String subcommand) {
        return new BasicCommand() {
            @Override
            public String permission() {
                return USE;
            }

            private String[] prepend(String[] args) {
                String[] expanded = new String[args.length + 1];
                expanded[0] = subcommand;
                System.arraycopy(args, 0, expanded, 1, args.length);
                return expanded;
            }

            @Override
            public void execute(CommandSourceStack source, String[] args) {
                WarpCommands.this.execute(source, prepend(args));
            }

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                return WarpCommands.this.suggest(source, prepend(args));
            }
        };
    }

    @Override
    public String permission() {
        return USE;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player)) {
            error(source.getSender(), "error.player");
            return;
        }
        if (!allowed(player, USE)) return;
        if (args.length == 0) {
            menus.global(player);
            return;
        }
        String sub = Warp.key(args[0]);
        switch (sub) {
            case "mine" -> menus.mine(player);
            case "all", "unpublished" -> menus.all(player, sub.equals("unpublished"));
            case "create" -> {
                if (args.length == 1) menus.create(player);
                else if (args.length == 2) actions.create(player, args[1], Optional.empty(), warp -> {});
                else error(player, "error.usage.create");
            }
            case "player", "players", "profile" -> {
                if (args.length == 1) menus.players(player);
                else if (args.length == 2) menus.profile(player, args[1]);
                else error(player, "error.usage.player");
            }
            case "default" -> defaults(player, args);
            case "edit", "delete", "publish", "unpublish", "hide", "show" -> {
                if (args.length == 2) manage(player, sub, args[1]);
                else error(player, "error.usage.manage", sub);
            }
            case "go" -> {
                if (args.length == 2) shortcutTravel(player, args[1], false);
                else if (args.length == 3) byPlayer(player, args[1], args[2]);
                else error(player, "error.usage.go");
            }
            case "help" -> help(player);
            default -> {
                if (args.length == 1) shortcutTravel(player, args[0], true);
                else if (args.length == 2) byPlayer(player, args[0], args[1]);
                else help(player);
            }
        }
    }

    private void defaults(Player player, String[] args) {
        if (args.length == 1) {
            Visibility current = index.defaultFor(player.getUniqueId());
            Lang lang = Lang.of(player);
            player.sendMessage(lang.line("chat.default.current", GRAY, lang.tr(current.key))
                    .append(text("  ")).append(defaultLinks(lang)));
        } else if (args.length == 2 && (args[1].equalsIgnoreCase("hidden") || args[1].equalsIgnoreCase("profile"))) {
            actions.setDefault(player, args[1].equalsIgnoreCase("hidden"), () -> {});
        } else {
            error(player, "error.usage.default");
        }
    }

    private void manage(Player player, String command, String name) {
        UUID id = player.getUniqueId();
        Optional<Warp> own = index.find(id, id, name);
        if (own.isEmpty()) {
            error(player, "error.own");
            return;
        }
        Warp warp = own.get();
        switch (command) {
            case "edit" -> menus.edit(player, warp);
            case "delete" -> menus.confirmDelete(player, warp);
            case "publish" -> actions.visibility(player, warp, PUBLIC, updated -> {});
            case "hide" -> actions.visibility(player, warp, HIDDEN, updated -> {});
            case "unpublish", "show" -> {
                Visibility from = command.equals("unpublish") ? PUBLIC : HIDDEN;
                if (warp.visibility() == from) actions.visibility(player, warp, PROFILE, updated -> {});
                else error(player, command.equals("unpublish") ? "error.not.public" : "error.not.hidden");
            }
        }
    }

    private void shortcutTravel(Player player, String name, boolean allowNickname) {
        List<Warp> matches = index.matches(player.getUniqueId(), name);
        if (matches.size() > 1) menus.choose(player, name);
        else if (matches.size() == 1) travel.go(player, matches.getFirst());
        else if (allowNickname && menus.resolve(player, name).isPresent()) menus.profile(player, name);
        else error(player, "error.unknown");
    }

    private void byPlayer(Player player, String nickname, String name) {
        menus.resolve(player, nickname)
                .flatMap(owner -> index.find(player.getUniqueId(), owner, name))
                .ifPresentOrElse(warp -> travel.go(player, warp), () -> error(player, "error.unavailable"));
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player) || !player.hasPermission(USE)) return List.of();
        UUID viewer = player.getUniqueId();
        String prefix = args.length == 0 ? "" : Warp.key(args[args.length - 1]);
        String sub = args.length == 0 ? "" : Warp.key(args[0]);
        var candidates = new ArrayList<String>();
        if (args.length <= 1 || (args.length == 2 && sub.equals("go"))) {
            if (args.length <= 1) candidates.addAll(COMMANDS);
            else candidates.addAll(index.playerNames(viewer));
            Stream.concat(index.profile(viewer, viewer).stream(), index.published().stream())
                    .map(Warp::name).forEach(candidates::add);
        } else if (args.length == 2) {
            switch (sub) {
                case "default" -> candidates.addAll(List.of("hidden", "profile"));
                case "player", "players", "profile" -> candidates.addAll(index.playerNames(viewer));
                case "edit", "delete", "publish", "unpublish", "hide", "show" ->
                        index.profile(viewer, viewer).stream().map(Warp::name).forEach(candidates::add);
                default -> {
                    if (!COMMANDS.contains(sub)) addProfileNames(candidates, viewer, args[0]);
                }
            }
        } else if (args.length == 3 && sub.equals("go")) {
            addProfileNames(candidates, viewer, args[1]);
        }
        return candidates.stream().filter(s -> Warp.key(s).startsWith(prefix)).distinct().limit(80).toList();
    }

    private void addProfileNames(List<String> candidates, UUID viewer, String nickname) {
        index.playerId(viewer, nickname).ifPresent(owner ->
                index.profile(viewer, owner).stream().map(Warp::name).forEach(candidates::add));
    }
}
