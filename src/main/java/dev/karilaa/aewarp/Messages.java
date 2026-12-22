package dev.karilaa.aewarp;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

final class Messages {
    static final String USE = "aewarp.use";
    static final String CREATE = "aewarp.create";
    static final String PUBLISH = "aewarp.publish";

    static final List<String> HELP_LINES = List.of("help.setwarp", "help.warp", "help.player", "help.all",
            "help.unpublished", "help.go", "help.edit", "help.publish");

    private Messages() {}

    static void error(CommandSender sender, String key, Object... args) {
        sender.sendMessage(Lang.of(sender).line(key, RED, args));
    }

    static boolean allowed(Player player, String permission) {
        if (player.hasPermission(USE) && player.hasPermission(permission)) return true;
        error(player, "error.permission");
        return false;
    }

    private static Component link(String title, String command) {
        return text(title, AQUA).clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(text(command, GRAY));
    }

    static void created(Player player, Warp warp) {
        Lang lang = Lang.of(player);
        player.sendMessage(lang.line("chat.created", GREEN, warp.name()).appendSpace()
                .append(link(lang.tr("chat.settings"), "/warp edit " + warp.name())).appendNewline()
                .append(lang.line(warp.visibility() == Visibility.HIDDEN
                        ? "chat.created.hidden" : "chat.created.profile", GRAY)));
    }

    static void defaultChanged(Player player, Visibility visibility) {
        Lang lang = Lang.of(player);
        player.sendMessage(lang.line(visibility == Visibility.HIDDEN
                        ? "chat.default.hidden" : "chat.default.profile", GREEN)
                .appendNewline().append(lang.line("list.hide.existing", GRAY)));
    }

    static Component defaultLinks(Lang lang) {
        return Component.empty().append(link(lang.tr("chat.default.hide"), "/warp default hidden"))
                .append(text("  ")).append(link(lang.tr("chat.default.show"), "/warp default profile"));
    }

    static void help(Player player) {
        Lang lang = Lang.of(player);
        player.sendMessage(Component.empty().append(link(lang.tr("help.title"), "/warp"))
                .append(text("    ")).append(link(lang.tr("list.mine"), "/warp mine"))
                .append(text("    ")).append(link(lang.tr("help.create"), "/warp create")));
        for (String key : HELP_LINES) {
            player.sendMessage(lang.line(key, GRAY));
        }
        player.sendMessage(lang.line("help.defaults", GRAY).append(text("  ")).append(defaultLinks(lang)));
    }
}
