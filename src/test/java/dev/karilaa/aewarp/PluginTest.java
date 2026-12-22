package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.TestCommands.*;
import static org.junit.jupiter.api.Assertions.*;

import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.entity.TeleportFlag;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.WorldCreator;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.CommandSourceStackMock;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.simulate.entity.PlayerSimulation;
import org.mockbukkit.mockbukkit.world.WorldMock;

class PluginTest {
    private ServerMock server;
    private AeWarpPlugin plugin;
    private PlayerMock alice;
    private TravellingPlayer bob;

    // MockBukkit leaves teleportAsync unimplemented. Let each test decide when the chunk is ready.
    private static final class TravellingPlayer extends PlayerMock {
        private Location destination;
        private CompletableFuture<Boolean> pending;

        TravellingPlayer(ServerMock server, String name) {
            super(server, name);
        }

        @Override
        public CompletableFuture<Boolean> teleportAsync(Location location, PlayerTeleportEvent.TeleportCause cause,
                                                        TeleportFlag... flags) {
            assertEquals(PlayerTeleportEvent.TeleportCause.PLUGIN, cause);
            destination = location.clone();
            pending = new CompletableFuture<>();
            return pending;
        }

        void finish() {
            assertNotNull(pending);
            pending.complete(teleport(destination));
            pending = null;
        }
    }

    @BeforeEach
    void start() {
        server = MockBukkit.mock();
        plugin = MockBukkit.load(AeWarpPlugin.class);
        assertTrue(plugin.isEnabled());
        alice = server.addPlayer("Alice");
        alice.setLocale(Locale.forLanguageTag("ru-RU"));
        bob = new TravellingPlayer(server, "Bob");
        server.addPlayer(bob);
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    private static Inventory menu(PlayerMock player) {
        Inventory menu = player.getOpenInventory().getTopInventory();
        assertInstanceOf(ChestMenu.class, menu.getHolder());
        return menu;
    }

    private static String title(PlayerMock player, int slot) {
        var item = menu(player).getItem(slot);
        assertNotNull(item, "Missing menu item in slot " + slot);
        return PlainTextComponentSerializer.plainText().serialize(item.getItemMeta().customName());
    }

    private void click(PlayerMock player, int slot, ClickType type) {
        var event = new PlayerSimulation(player).simulateInventoryClick(player.getOpenInventory(), type, slot);
        assertTrue(event.isCancelled());
        server.getScheduler().performOneTick();
    }

    @Test
    void bothAliasesOpenPublicChestInEachPlayersLanguage() {
        assertTrue(alice.performCommand("warp"));
        assertEquals(54, menu(alice).getSize());
        assertEquals("Публичные варпы", title(alice, 0));
        assertEquals("Добавить варп", title(alice, 4));
        assertTrue(bob.performCommand("warps"));
        assertEquals("Public warps", title(bob, 0));
        assertEquals("Players and warps", title(bob, 6));
        bob.setLocale(Locale.forLanguageTag("ru-UA"));
        assertTrue(bob.performCommand("warps"));
        assertEquals("Мои варпы", title(bob, 2));
        alice.setLocale(Locale.GERMANY);
        assertTrue(alice.performCommand("warp"));
        assertEquals("Add warp", title(alice, 4));
    }

    @Test
    void directoryHeadsHaveDistinctProfilesForOfflineAndOnlineOwners() {
        run(alice, "setwarp home", Lang.RU.tr("chat.created", "home"));
        run(bob, "setwarp home", Lang.EN.tr("chat.created", "home"));
        UUID aliceId = alice.getUniqueId();
        assertTrue(alice.disconnect());
        assertTrue(bob.performCommand("warp player"));
        // InventoryMock clones only ItemMeta, so verify Paper components before the mock copies the item.
        var offline = WarpMenus.playerHead(bob, new WarpIndex.Profile(aliceId, "Alice", 1))
                .getData(DataComponentTypes.PROFILE);
        var online = WarpMenus.playerHead(bob, new WarpIndex.Profile(bob.getUniqueId(), "Bob", 1))
                .getData(DataComponentTypes.PROFILE);
        assertNotNull(offline);
        assertNotNull(online);
        assertEquals(aliceId, offline.uuid());
        assertNull(offline.name());
        assertTrue(offline.properties().isEmpty());
        assertEquals(bob.getUniqueId(), online.uuid());
        assertEquals("Alice", title(bob, 10));
        click(bob, 10, ClickType.LEFT);
        assertEquals("home", title(bob, 10));
    }

    @Test
    void directoryKeepsServerTexturesAndUsesNamesForOfflineModeIds() {
        var property = new ProfileProperty("textures", "dGVzdA==");
        alice.getPlayerProfile().setProperty(property);
        var live = WarpMenus.playerHead(bob, new WarpIndex.Profile(alice.getUniqueId(), "Alice", 1))
                .getData(DataComponentTypes.PROFILE);
        assertTrue(live.properties().contains(property));
        var local = new WarpIndex.Profile(UUID.fromString("12345678-1234-3123-8123-123456789abc"), "Local", 1);
        var dynamic = WarpMenus.playerHead(bob, local).getData(DataComponentTypes.PROFILE);
        assertEquals("Local", dynamic.name());
        assertNull(dynamic.uuid());
        assertTrue(dynamic.properties().isEmpty());
    }

    @Test
    void directoryFiltersProfilesOfflinePlayersAndStaleClicks() {
        run(alice, "setwarp A", "Варп «A» создан");
        run(alice, "setwarp B", "Варп «B» создан");
        run(alice, "warp publish B", Lang.RU.tr("visibility.public.hint"));
        run(alice, "warp default hidden", "будут скрыты");
        run(alice, "warp create secret", "только вам");
        assertTrue(bob.performCommand("warps"));
        assertEquals("B", title(bob, 10));
        assertNull(menu(bob).getItem(11));
        click(bob, 6, ClickType.LEFT);
        assertEquals("All warps", title(bob, 2));
        assertEquals("Unpublished only", title(bob, 4));
        assertEquals("Alice", title(bob, 10));
        click(bob, 2, ClickType.LEFT);
        assertEquals("A", title(bob, 10));
        assertEquals("B", title(bob, 11));
        assertNull(menu(bob).getItem(12));
        click(bob, 47, ClickType.LEFT);
        click(bob, 4, ClickType.LEFT);
        assertEquals("A", title(bob, 10));
        assertNull(menu(bob).getItem(11));
        run(alice, "warp hide A", "только вам");
        click(bob, 10, ClickType.LEFT);
        assertNull(bob.pending);
        assertNull(menu(bob).getItem(10));
        assertTrue(alice.disconnect());
        assertTrue(bob.performCommand("warp player ALICE"));
        assertEquals("B", title(bob, 10));
        assertNull(menu(bob).getItem(11));
        run(bob, "warp Alice secret", "unavailable");
        assertNull(bob.pending);
    }

    @Test
    void ownerCanChangeVisibilityDefaultsAndConfirmDeletionFromChest() {
        assertTrue(alice.performCommand("warp mine"));
        click(alice, 8, ClickType.LEFT);
        expectMessage(alice, "будут скрыты");
        assertEquals(Material.IRON_DOOR, menu(alice).getItem(8).getType());
        run(alice, "setwarp Парк", "только вам");
        assertTrue(alice.performCommand("warp mine"));
        click(alice, 10, ClickType.RIGHT);
        assertEquals("Парк", title(alice, 4));
        click(alice, 15, ClickType.LEFT);
        expectMessage(alice, Lang.RU.tr("visibility.public.hint"));
        assertTrue(bob.performCommand("warp"));
        assertEquals("Парк", title(bob, 10));
        click(alice, 13, ClickType.LEFT);
        expectMessage(alice, "профиле");
        assertTrue(bob.performCommand("warp"));
        assertNull(menu(bob).getItem(10));
        assertTrue(bob.performCommand("warp unpublished"));
        assertEquals("Парк", title(bob, 10));
        click(alice, 23, ClickType.LEFT);
        click(alice, 15, ClickType.LEFT);
        assertEquals("Парк", title(alice, 4));
        assertTrue(alice.performCommand("delwarp Парк"));
        click(alice, 11, ClickType.LEFT);
        expectMessage(alice, "удалён");
        assertNull(menu(alice).getItem(10));
        assertTrue(bob.performCommand("warp all"));
        assertNull(menu(bob).getItem(10));
    }

    @Test
    void permissionAndInventoryGuardsAreEnforced() {
        run(bob, "setwarp Park", "Created warp Park");
        bob.addAttachment(plugin, Messages.PUBLISH, false);
        run(bob, "warp publish Park", "permission");
        assertTrue(bob.performCommand("warp edit Park"));
        click(bob, 15, ClickType.LEFT);
        expectMessage(bob, "permission");
        assertTrue(alice.performCommand("warp"));
        assertNull(menu(alice).getItem(10));
        var old = menu(alice);
        for (ClickType click : List.of(ClickType.SHIFT_LEFT, ClickType.NUMBER_KEY, ClickType.DOUBLE_CLICK,
                ClickType.SWAP_OFFHAND, ClickType.DROP)) {
            click(alice, 2, click);
            assertSame(old, menu(alice));
        }
        click(alice, 56, ClickType.LEFT);
        assertSame(old, menu(alice));
        var stack = ItemStack.of(Material.STONE);
        var event = new InventoryDragEvent(alice.getOpenInventory(), null, stack, false, Map.of(10, stack));
        server.getPluginManager().callEvent(event);
        assertTrue(event.isCancelled());
        bob.addAttachment(plugin, Messages.CREATE, false);
        run(bob, "setwarp Another", "permission");
        run(alice, "warp publish Park", "нет варпа");
    }

    @Test
    void customWorldAndPendingTeleportRespectRevokedVisibility() {
        var custom = new WorldMock(WorldCreator.ofKey(new NamespacedKey("islands", "northern/sea")));
        server.addWorld(custom);
        Location spawn = bob.getLocation().clone();
        Location target = new Location(custom, 81.375, 66.5, -12.25, 135.5f, -12.75f);
        alice.setLocation(target);
        run(alice, "setwarp island", "Варп «island» создан");
        run(bob, "warp island", "Warp not found");
        assertNull(bob.pending);
        assertTrue(bob.performCommand("warp go Alice island"));
        assertEquals(target, bob.destination);
        run(bob, "warp Alice island", "still in progress");
        run(alice, "warp hide island", "только вам");
        bob.finish();
        expectMessage(bob, "Teleport cancelled");
        assertEquals(spawn, bob.getLocation());
        run(alice, "warp show island", "профиле");
        assertTrue(bob.performCommand("warp Alice island"));
        bob.finish();
        server.getScheduler().performOneTick();
        assertEquals(target, bob.getLocation());
        alice.setLocation(spawn);
        bob.setLocation(spawn);
        assertTrue(server.unloadWorld(custom, false));
        run(bob, "warp Alice island", "islands:northern/sea");
        assertNull(bob.pending);
        server.addWorld(custom);
        assertTrue(bob.performCommand("warp player Alice"));
        click(bob, 10, ClickType.LEFT);
        bob.finish();
        assertEquals(target, bob.getLocation());
    }

    private static List<String> suggestions(PlayerMock player, String command) {
        var dispatcher = PaperCommandsMock.INSTANCE.getDispatcherInternal();
        var parsed = dispatcher.parse(command, CommandSourceStackMock.from(player));
        return dispatcher.getCompletionSuggestions(parsed).join().getList().stream()
                .map(s -> s.getText()).toList();
    }

    @Test
    void tabCompletionSharesTheSameAccessChecksAsCommands() {
        run(alice, "setwarp garden", "создан");
        run(alice, "setwarp park", "создан");
        run(alice, "warp publish park", Lang.RU.tr("visibility.public.hint"));
        run(alice, "setwarp bunker", "создан");
        run(alice, "warp hide bunker", "только вам");
        List<String> shortNames = suggestions(bob, "warp ");
        assertTrue(shortNames.contains("park"), shortNames::toString);
        assertFalse(shortNames.contains("garden"));
        assertFalse(shortNames.contains("bunker"));
        List<String> byOwner = suggestions(bob, "warp go Alice ");
        assertTrue(byOwner.containsAll(List.of("park", "garden")), byOwner::toString);
        assertFalse(byOwner.contains("bunker"));
        assertTrue(suggestions(alice, "warp edit ").contains("bunker"));
        assertFalse(suggestions(bob, "warp edit ").contains("park"));
    }

    @Test
    void ambiguousPublicNameOpensPickerAndProfilesAreClickable() {
        PlayerMock carol = server.addPlayer("Carol");
        run(alice, "setwarp hub", "создан");
        run(alice, "warp publish hub", Lang.RU.tr("visibility.public.hint"));
        run(carol, "setwarp hub", "Created");
        run(carol, "warp publish hub", Lang.EN.tr("visibility.public.hint"));
        assertTrue(bob.performCommand("warp hub"));
        assertNull(bob.pending);
        assertEquals("hub", title(bob, 10));
        assertEquals("hub", title(bob, 11));
        click(bob, 11, ClickType.RIGHT);
        assertEquals("hub", title(bob, 10));
        assertNull(menu(bob).getItem(11));
        click(bob, 10, ClickType.RIGHT);
        assertEquals("hub", title(bob, 11));
        run(bob, "setwarp hub", "Created");
        assertTrue(bob.performCommand("warp hub"));
        assertNotNull(bob.pending);
    }

    @Test
    void paginationClampsToLastVisiblePageAndGuardsAgainstLateEvents() {
        for (int i = 0; i < 29; i++) run(alice, "setwarp place%02d".formatted(i), "создан");
        assertTrue(bob.performCommand("warp all"));
        assertEquals("place00", title(bob, 10));
        assertEquals("place27", title(bob, 43));
        click(bob, 53, ClickType.LEFT);
        assertEquals("place28", title(bob, 10));
        click(bob, 10, ClickType.RIGHT);
        assertEquals("place00", title(bob, 10));
        click(bob, 10, ClickType.RIGHT);
        assertEquals("place28", title(bob, 10));
        run(alice, "warp hide place28", "только вам");
        click(bob, 49, ClickType.LEFT);
        assertEquals("place00", title(bob, 10));
        new PlayerSimulation(bob).simulateInventoryClick(bob.getOpenInventory(), ClickType.LEFT, 10);
        bob.closeInventory();
        server.getScheduler().performOneTick();
        assertNull(bob.pending);
    }

    @Test
    void moveRequiresConfirmationAndRemainsOwnedAndPublished() {
        run(alice, "setwarp base", "создан");
        run(alice, "warp publish base", Lang.RU.tr("visibility.public.hint"));
        Location target = new Location(alice.getWorld(), 123, 70, -81, 90, 15);
        alice.setLocation(target);
        assertTrue(alice.performCommand("warp edit base"));
        click(alice, 21, ClickType.LEFT);
        click(alice, 11, ClickType.LEFT);
        expectMessage(alice, "перенесён");
        assertTrue(bob.performCommand("warp base"));
        assertEquals(target, bob.destination);
    }

    @Test
    void unpublishNeverExposesAHiddenWarpAndShowDoesNotUnpublish() {
        run(alice, "warp default hidden", "будут скрыты");
        run(alice, "setwarp secret", "только вам");
        run(alice, "warp unpublish secret", Lang.RU.tr("error.not.public"));
        assertTrue(bob.performCommand("warp all"));
        assertNull(menu(bob).getItem(10));
        run(bob, "warp Alice secret", "unavailable");
        run(alice, "warp publish secret", Lang.RU.tr("visibility.public.hint"));
        run(alice, "warp show secret", Lang.RU.tr("error.not.hidden"));
        assertTrue(bob.performCommand("warp"));
        assertEquals("secret", title(bob, 10));
    }

    @Test
    void reservedNamesWorkAndAutomaticPublicationIsNotAnOption() {
        run(alice, "warp default public", Lang.RU.tr("error.usage.default"));
        run(alice, "setwarp mine", "Виден в профиле");
        run(alice, "setwarp MINE", "уже есть");
        assertTrue(bob.performCommand("warp"));
        assertNull(menu(bob).getItem(10));
        run(alice, "warp publish mine", Lang.RU.tr("visibility.public.hint"));
        assertTrue(bob.performCommand("warp mine"));
        assertNull(menu(bob).getItem(10));
        assertTrue(bob.performCommand("warp go mine"));
        assertNotNull(bob.pending);
    }
}
