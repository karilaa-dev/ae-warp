package dev.karilaa.aewarp;

import static net.kyori.adventure.text.Component.text;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.event.RegistryEvents;
import io.papermc.paper.registry.keys.DialogKeys;
import io.papermc.paper.registry.keys.tags.DialogTagKeys;
import java.io.IOException;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

public final class WarpBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        // Quick Actions is a shared client registry. Use command labels here and let
        // the command handler build each player's translated, permission-aware menu.
        var file = context.getDataDirectory().resolve("config.yml").toFile();
        if (file.isFile()) {
            var config = new YamlConfiguration();
            try {
                config.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                context.getLogger().warn("Cannot read config.yml, skipping Quick Actions", e);
                return;
            }
            if (!config.getBoolean("hybrid-menus", true)) return;
        }

        var key = DialogKeys.create(Key.key("aewarp", "warps"));
        var lifecycle = context.getLifecycleManager();
        lifecycle.registerEventHandler(RegistryEvents.DIALOG.compose(), event ->
                event.registry().register(key, WarpBootstrap::quickActions));
        lifecycle.registerEventHandler(LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG),
                event -> event.registrar().addToTag(DialogTagKeys.QUICK_ACTIONS, List.of(key)));
    }

    static void quickActions(DialogRegistryEntry.Builder builder) {
        builder.base(DialogBase.builder(text("AeWarp")).canCloseWithEscape(true).build())
                .type(DialogType.multiAction(List.of(shortcut("/warp"), shortcut("/warp mine"),
                        shortcut("/warp player"), shortcut("/setwarp")), null, 2));
    }

    private static ActionButton shortcut(String command) {
        return ActionButton.create(text(command), null, 130, DialogAction.staticAction(ClickEvent.runCommand(command)));
    }
}
