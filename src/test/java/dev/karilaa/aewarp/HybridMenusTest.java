package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.TestCommands.*;
import static org.junit.jupiter.api.Assertions.*;

import io.papermc.paper.dialog.DialogResponseView;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.inventory.ClickType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.simulate.entity.PlayerSimulation;

class HybridMenusTest {
    // MockBukkit does not implement Paper's native dialog renderer.
    public static class CapturingPlugin extends AeWarpPlugin {
        DialogMenu shown;

        @Override
        void showDialog(DialogMenu menu) {
            menu.player.closeInventory();
            shown = menu;
        }
    }

    private record Response(Map<String, String> fields) implements DialogResponseView {
        public String getText(String key) { return fields.get(key); }
        public Boolean getBoolean(String key) { throw new AssertionError(key); }
        public Float getFloat(String key) { throw new AssertionError(key); }
        public BinaryTagHolder payload() { throw new AssertionError(); }
    }

    private ServerMock server;
    private CapturingPlugin plugin;
    private PlayerMock alice;

    @BeforeEach
    void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(CapturingPlugin.class);
        alice = server.addPlayer("Alice");
        alice.addAttachment(plugin, Messages.USE, true);
        alice.addAttachment(plugin, Messages.CREATE, true);
        alice.addAttachment(plugin, Messages.PUBLISH, true);
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private DialogMenu.Button button(String label) {
        var menu = plugin.shown;
        if (plain(menu.exit.label()).equals(label)) return menu.exit;
        return menu.buttons.stream().filter(b -> plain(b.label()).equals(label)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing " + label + " in " + menu.title));
    }

    private void press(String label) {
        submit(label, Map.of());
    }

    private void submit(String label, Map<String, String> fields) {
        plugin.shown.click(plugin, button(label), new Response(fields), alice);
        server.getScheduler().performOneTick();
    }

    private String slot(int slot) {
        var item = ChestMenu.current(alice).getInventory().getItem(slot);
        return item == null ? null : plain(item.getItemMeta().customName());
    }

    private void click(int slot, ClickType click) {
        var event = new PlayerSimulation(alice).simulateInventoryClick(alice.getOpenInventory(), click, slot);
        assertTrue(event.isCancelled());
        server.getScheduler().performOneTick();
    }

    @Test
    void homeUsesLocalizedDialogsWithChestListsAndProfiles() {
        assertTrue(plugin.getConfig().getBoolean("hybrid-menus"));
        assertTrue(alice.performCommand("warp"));
        assertEquals("Warps", plugin.shown.title);
        press("Public warps");
        assertEquals(54, ChestMenu.current(alice).getInventory().getSize());
        assertEquals("Warp menu", slot(47));
        click(47, ClickType.LEFT);
        press("Help");
        assertEquals("Help", plugin.shown.title);
        press("Back");
        press("Players");
        assertEquals("Find a player", slot(6));
        click(47, ClickType.LEFT);
        alice.setLocale(Locale.forLanguageTag("ru-RU"));
        assertTrue(alice.performCommand("warps"));
        assertEquals("Варпы", plugin.shown.title);
        press("Мои варпы");
        assertEquals("Найти варпы", slot(8));
    }

    @Test
    void defaultsAndCreationOpenTheEditorAndReturnToTheUpdatedList() {
        assertTrue(alice.performCommand("warp default"));
        assertEquals("Warp defaults", plugin.shown.title);
        submit("Save", Map.of("visibility", "hidden"));
        expectMessage(alice, "will be hidden");
        assertEquals("Warps", plugin.shown.title);
        run(alice, "setwarp private", "Only you");
        press("Add warp");
        submit("Save here", Map.of("name", "private", "visibility", "profile"));
        assertEquals("New warp", plugin.shown.title);
        assertEquals(Lang.EN.tr("dialog.duplicate"), plain(plugin.shown.lines.getFirst()));
        submit("Save here", Map.of("name", "Park", "visibility", "profile"));
        expectMessage(alice, "Created warp Park");
        assertEquals("Warp settings", plugin.shown.title);
        press("Publish");
        expectMessage(alice, Lang.EN.tr("visibility.public.hint"));
        assertEquals("Park", plain(plugin.shown.lines.getFirst()));
        press("Back");
        assertEquals("Park", slot(10));
        click(10, ClickType.RIGHT);
        press("Hide");
        expectMessage(alice, Lang.EN.tr("visibility.hidden.hint"));
        press("Show in profile");
        expectMessage(alice, Lang.EN.tr("visibility.profile.hint"));
        press("Back");
        assertEquals("Park", slot(10));
        assertEquals("private", slot(11));
    }

    @Test
    void moveAndDeleteRequireFreshConfirmation() {
        run(alice, "setwarp base", "Created");
        assertTrue(alice.performCommand("warp edit base"));
        press("Move here");
        assertEquals("Move warp?", plugin.shown.title);
        press("Cancel");
        assertEquals("Warp settings", plugin.shown.title);
        alice.setLocation(alice.getLocation().add(12, 0, 0));
        press("Move here");
        press("Move here");
        expectMessage(alice, "Moved warp base");
        click(10, ClickType.RIGHT);
        assertTrue(plain(plugin.shown.lines.get(1)).contains(Destination.from(alice.getLocation()).coordinates()));
        press("Delete warp");
        assertEquals("Delete warp?", plugin.shown.title);
        press("Cancel");
        press("Back");
        assertEquals("base", slot(10));
        assertTrue(alice.performCommand("delwarp base"));
        assertEquals("Delete warp?", plugin.shown.title);
        press("Delete warp");
        expectMessage(alice, "Deleted warp base");
        assertNull(slot(10));
    }

    @Test
    void searchRespectsVisibilityWorldOwnerAndStaleResults() {
        var bob = server.addPlayer("Bob");
        bob.addAttachment(plugin, Messages.USE, true);
        bob.addAttachment(plugin, Messages.CREATE, true);
        bob.addAttachment(plugin, Messages.PUBLISH, true);
        run(bob, "setwarp Парк", "Created");
        run(bob, "setwarp Парк2", "Created");
        run(bob, "warp publish Парк2", Lang.EN.tr("visibility.public.hint"));
        run(bob, "setwarp Парк3", "Created");
        run(bob, "warp hide Парк3", "Only you");
        run(alice, "setwarp Парк4", "Created");
        run(alice, "warp hide Парк4", "Only you");
        assertTrue(alice.performCommand("warp"));
        press("Find warps");
        assertEquals(4, plugin.shown.inputs.size());
        String world = alice.getWorld().getKey().toString().toUpperCase(Locale.ROOT);
        submit("Search", Map.of("name", " арК ", "owner", "BO", "world", world, "scope", "all"));
        assertEquals("Парк", slot(10));
        assertEquals("Парк2", slot(11));
        assertNull(slot(12));
        click(8, ClickType.LEFT);
        submit("Search", Map.of("name", "", "owner", "", "world", "other:world", "scope", "all"));
        assertEquals("No matching warps", slot(22));
        click(22, ClickType.LEFT);
        submit("Search", Map.of("name", "", "owner", "", "world", "", "scope", "mine"));
        assertEquals("Парк4", slot(10));
        assertNull(slot(11));
        click(47, ClickType.LEFT);
        submit("Search", Map.of("name", "", "owner", "", "world", "", "scope", "unpublished"));
        assertEquals("Парк", slot(10));
        assertNull(slot(11));
        click(8, ClickType.LEFT);
        submit("Search", Map.of("name", "", "owner", "", "world", "", "scope", "public"));
        assertEquals("Парк2", slot(10));
        run(bob, "warp hide Парк2", "Only you");
        click(10, ClickType.LEFT);
        assertNull(slot(10));
        expectMessage(alice, "list changed");
    }

    @Test
    void callbacksRejectOtherPlayersReplaysAndSupersededScreens() {
        run(alice, "setwarp Park", "Created");
        assertTrue(alice.performCommand("delwarp Park"));
        var confirm = plugin.shown;
        var delete = button("Delete warp");
        confirm.click(plugin, delete, new Response(Map.of()), server.addPlayer("Bob"));
        press("Cancel");
        assertEquals("Warp settings", plugin.shown.title);
        confirm.click(plugin, delete, new Response(Map.of()), alice);
        server.getScheduler().performOneTick();
        press("Delete warp");
        var stale = plugin.shown;
        var staleDelete = button("Delete warp");
        assertTrue(alice.performCommand("warp help"));
        stale.click(plugin, staleDelete, new Response(Map.of()), alice);
        server.getScheduler().performOneTick();
        assertEquals("Help", plugin.shown.title);
        run(alice, "warp publish Park", Lang.EN.tr("visibility.public.hint"));
    }

    @Test
    void editingFromSearchReturnsToTheSamePageAndRechecksTheResults() {
        for (int i = 0; i < 29; i++) run(alice, "setwarp place%02d".formatted(i), "Created");
        assertTrue(alice.performCommand("warp"));
        press("Find warps");
        submit("Search", Map.of("name", "place", "owner", "", "world", "", "scope", "unpublished"));
        click(53, ClickType.LEFT);
        assertEquals("place28", slot(10));
        click(10, ClickType.RIGHT);
        press("Back");
        assertEquals("place28", slot(10));
        click(10, ClickType.RIGHT);
        press("Publish");
        expectMessage(alice, Lang.EN.tr("visibility.public.hint"));
        press("Back");
        assertEquals("place00", slot(10));
        assertNotEquals("Next page", slot(53));
    }

    @Test
    void malformedFormValuesCannotPublishOrExposeHiddenWarps() {
        run(alice, "warp default hidden", "will be hidden");
        assertTrue(alice.performCommand("warp default"));
        submit("Save", Map.of("visibility", "public"));
        assertEquals("Warp defaults", plugin.shown.title);
        run(alice, "setwarp secret", "Only you");
        press("Back");
        press("Find warps");
        submit("Search", Map.of("name", "", "owner", "", "world", "", "scope", "hidden"));
        assertNull(ChestMenu.current(alice));
        assertEquals("Find warps", plugin.shown.title);
        assertNull(WarpSearch.parse("x".repeat(33), "", "", "all"));
        assertNull(WarpSearch.parse("", null, "", "mine"));
    }

    @Test
    void permissionsAreCheckedAgainOnSubmit() {
        run(alice, "setwarp Park", "Created");
        assertTrue(alice.performCommand("warp edit Park"));
        alice.addAttachment(plugin, Messages.PUBLISH, false);
        press("Publish");
        expectMessage(alice, "permission");
        alice.addAttachment(plugin, Messages.CREATE, false);
        assertTrue(alice.performCommand("warp edit Park"));
        assertEquals(List.of("Teleport", "Hide", "Delete warp"),
                plugin.shown.buttons.stream().map(b -> plain(b.label())).toList());
        press("Delete warp");
        alice.addAttachment(plugin, Messages.USE, false);
        press("Delete warp");
        expectMessage(alice, "permission");
        alice.addAttachment(plugin, Messages.USE, true);
        assertTrue(alice.performCommand("warp mine"));
        assertEquals("Park", slot(10));
    }
}
