package dev.karilaa.aewarp;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

enum Lang {
    EN("en"), RU("ru");

    private final ResourceBundle strings;

    Lang(String code) {
        String path = "/lang/" + code + ".properties";
        try (var input = Objects.requireNonNull(Lang.class.getResourceAsStream(path), path)) {
            strings = new PropertyResourceBundle(new InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static Lang of(CommandSender sender) {
        return sender instanceof Player player ? from(player.locale().getLanguage()) : EN;
    }

    static Lang from(String language) {
        return "ru".equalsIgnoreCase(language) ? RU : EN;
    }

    String tr(String key, Object... args) {
        String template = strings.getString(key);
        return args.length == 0 ? template : String.format(Locale.ROOT, template, args);
    }

    Component line(String key, NamedTextColor color, Object... args) {
        return Component.text(tr(key, args), color);
    }
}
