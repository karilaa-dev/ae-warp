package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.BlueMapOverlay.SET_ID;
import static dev.karilaa.aewarp.TestCommands.*;
import static org.junit.jupiter.api.Assertions.*;

import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.BlueMapWorld;
import de.bluecolored.bluemap.api.RenderManager;
import de.bluecolored.bluemap.api.WebApp;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.markers.POIMarker;
import de.bluecolored.bluemap.api.plugin.Plugin;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.simulate.entity.PlayerSimulation;
import org.mockbukkit.mockbukkit.world.WorldMock;

class BlueMapOverlayTest {
    private final TestAPI api = new TestAPI();

    @AfterEach
    void stop() throws Exception {
        try {
            api.stop();
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void onlyPublicWarpsReachEachCorrectMapAcrossLifecycleAndMoves() throws Exception {
        var server = MockBukkit.mock();
        MockBukkit.createMockPlugin("BlueMap");
        var plugin = MockBukkit.load(AeWarpPlugin.class);
        var player = server.addPlayer("Alice");
        var origin = player.getLocation();
        var custom = new WorldMock(WorldCreator.ofKey(new NamespacedKey("ae", "islands")));
        server.addWorld(custom);
        var normal = api.addMap(player.getWorld(), "surface");
        var islandDay = api.addMap(custom, "islands-day");
        var islandNight = api.addMap(custom, "islands-night");
        MarkerSet foreign = MarkerSet.builder().label("Other plugin").build();
        normal.put("other", foreign);

        run(player, "setwarp secret", "Created");
        run(player, "warp hide secret", Lang.EN.tr("visibility.hidden.hint"));
        run(player, "setwarp unlisted", "Created");
        player.setLocation(new Location(custom, -19.125, 76, 10.5, 27, 8));
        run(player, "setwarp island", "Created");
        run(player, "warp publish island", Lang.EN.tr("visibility.public.hint"));
        assertTrue(islandDay.isEmpty());
        api.start();
        server.getScheduler().performOneTick();
        assertEquals(Map.of("other", foreign), normal);
        assertEquals(1, islandDay.get(SET_ID).getMarkers().size());
        assertEquals("Публичные варпы", islandDay.get(SET_ID).getLabel());
        assertEquals(islandDay, islandNight);
        String id = islandDay.get(SET_ID).getMarkers().keySet().iterator().next();
        var marker = assertInstanceOf(POIMarker.class, islandDay.get(SET_ID).get(id));
        assertEquals("island (Alice)", marker.getLabel());
        assertTrue(marker.getDetail().contains("/warp go Alice island"));
        assertEquals(-19.125, marker.getPosition().getX());
        assertEquals(76, marker.getPosition().getY());
        assertEquals(10.5, marker.getPosition().getZ());

        api.stop();
        assertTrue(islandNight.isEmpty());
        api.start();
        server.getScheduler().performOneTick();
        assertEquals(marker, islandNight.get(SET_ID).get(id));

        player.setLocation(origin);
        assertTrue(server.unloadWorld(custom, false));
        server.getScheduler().performOneTick();
        assertTrue(islandDay.isEmpty());
        server.addWorld(custom);
        server.getPluginManager().callEvent(new org.bukkit.event.world.WorldLoadEvent(custom));
        server.getScheduler().performOneTick();
        assertNotNull(islandDay.get(SET_ID).get(id));

        assertTrue(player.performCommand("warp edit island"));
        var clicks = new PlayerSimulation(player);
        clicks.simulateInventoryClick(21);
        server.getScheduler().performOneTick();
        clicks.simulateInventoryClick(11);
        expectMessage(player, "Moved");
        assertTrue(islandDay.isEmpty() && islandNight.isEmpty());
        assertNotNull(normal.get(SET_ID).get(id));
        assertEquals(1, normal.get(SET_ID).getMarkers().size());
        run(player, "warp unpublish island", "profile");
        assertEquals(Map.of("other", foreign), normal);
        run(player, "warp publish island", Lang.EN.tr("visibility.public.hint"));
        run(player, "warp hide island", Lang.EN.tr("visibility.hidden.hint"));
        assertEquals(Map.of("other", foreign), normal);
        run(player, "warp publish island", Lang.EN.tr("visibility.public.hint"));
        assertTrue(player.performCommand("delwarp island"));
        clicks.simulateInventoryClick(11);
        expectMessage(player, "Deleted");
        assertEquals(Map.of("other", foreign), normal);
        run(player, "warp publish unlisted", Lang.EN.tr("visibility.public.hint"));
        assertNotNull(normal.get(SET_ID));
        server.getPluginManager().disablePlugin(plugin);
        assertEquals(Map.of("other", foreign), normal);
        api.stop();
        api.start();
        server.getScheduler().performOneTick();
        assertEquals(Map.of("other", foreign), normal);
    }

    // Real BlueMap lifecycle, marker sets and POIs, with map storage backed by in-memory maps.
    private static final class TestAPI extends BlueMapAPI {
        private final Map<World, TestWorld> worlds = new HashMap<>();

        Map<String, MarkerSet> addMap(World world, String id) {
            var markers = new HashMap<String, MarkerSet>();
            var mapped = worlds.computeIfAbsent(world, w -> new TestWorld(w.getKey().toString(), new ArrayList<>()));
            mapped.getMaps().add((BlueMapMap) Proxy.newProxyInstance(BlueMapMap.class.getClassLoader(),
                    new Class<?>[]{BlueMapMap.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getId" -> id;
                        case "getWorld" -> mapped;
                        case "getMarkerSets" -> markers;
                        default -> throw new UnsupportedOperationException(method.getName());
                    }));
            return markers;
        }

        void start() throws Exception { assertTrue(registerInstance(this)); }
        void stop() throws Exception { unregisterInstance(this); }

        @Override public Collection<BlueMapWorld> getWorlds() { return List.copyOf(worlds.values()); }
        @Override public Optional<BlueMapWorld> getWorld(Object world) { return Optional.ofNullable(worlds.get(world)); }
        @Override public Collection<BlueMapMap> getMaps() {
            return worlds.values().stream().flatMap(world -> world.getMaps().stream()).toList();
        }
        @Override public Optional<BlueMapMap> getMap(String id) {
            return getMaps().stream().filter(map -> map.getId().equals(id)).findFirst();
        }
        @Override public RenderManager getRenderManager() { throw new UnsupportedOperationException(); }
        @Override public WebApp getWebApp() { throw new UnsupportedOperationException(); }
        @Override public Plugin getPlugin() { throw new UnsupportedOperationException(); }
        @Override public String getBlueMapVersion() { return "test"; }
    }

    private record TestWorld(String getId, List<BlueMapMap> getMaps) implements BlueMapWorld {
        @Override @Deprecated public Path getSaveFolder() { throw new UnsupportedOperationException(); }
    }
}
