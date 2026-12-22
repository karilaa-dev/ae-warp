package dev.karilaa.aewarp;

import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.markers.POIMarker;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;

// This class is loaded only when BlueMap is present. Its API may become ready after the server starts.
final class BlueMapOverlay implements MapOverlay {
    static final String SET_ID = "aewarp-public";
    private final JavaPlugin plugin;
    private final WarpIndex index;
    private final Lang lang;
    private final Consumer<BlueMapAPI> enable = api -> scheduleRefresh();
    private final Consumer<BlueMapAPI> disable = this::clear;
    private boolean closed;

    BlueMapOverlay(JavaPlugin plugin, WarpIndex index, Lang lang) {
        this.plugin = plugin;
        this.index = index;
        this.lang = lang;
        BlueMapAPI.onDisable(disable);
        BlueMapAPI.onEnable(enable);
    }

    private void scheduleRefresh() {
        // BlueMap can invoke lifecycle callbacks off-thread. Resolve Paper worlds on the main thread.
        if (plugin.isEnabled()) plugin.getServer().getScheduler().runTask(plugin, this::refresh);
    }

    @Override
    public synchronized void refresh() {
        if (closed) return;
        BlueMapAPI.getInstance().ifPresent(api -> {
            try {
                sync(api);
            } catch (RuntimeException | LinkageError e) {
                clear(api);
                plugin.getLogger().log(Level.WARNING, "Failed to update BlueMap warp markers", e);
            }
        });
    }

    private void sync(BlueMapAPI api) {
        Map<UUID, MarkerSet> byWorld = new HashMap<>();
        for (Warp warp : index.published()) {
            Destination point = warp.destination();
            MarkerSet set = byWorld.computeIfAbsent(point.worldId(),
                    id -> MarkerSet.builder().label(lang.tr("map.layer")).build());
            String owner = escape(warp.ownerName());
            String name = escape(warp.name());
            set.put(warp.id(), POIMarker.builder()
                    .label(name + " (" + owner + ")")
                    .detail("<b>" + name + "</b><br>" + lang.tr("map.owner", owner)
                            + "<br><code>/warp go " + owner + " " + name + "</code>")
                    .position(point.x(), point.y(), point.z()).build());
        }
        Map<String, MarkerSet> byMap = new HashMap<>();
        byWorld.forEach((id, markers) -> {
            World world = plugin.getServer().getWorld(id);
            if (world != null) api.getWorld(world).ifPresent(mapped ->
                    mapped.getMaps().forEach(map -> byMap.put(map.getId(), markers)));
        });
        for (BlueMapMap map : api.getMaps()) {
            MarkerSet desired = byMap.get(map.getId());
            if (desired == null) map.getMarkerSets().remove(SET_ID);
            else map.getMarkerSets().put(SET_ID, desired);
        }
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private synchronized void clear(BlueMapAPI api) {
        try {
            api.getMaps().forEach(map -> map.getMarkerSets().remove(SET_ID));
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Failed to remove BlueMap warp markers", e);
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        BlueMapAPI.unregisterListener(enable);
        BlueMapAPI.unregisterListener(disable);
        BlueMapAPI.getInstance().ifPresent(this::clear);
    }
}
