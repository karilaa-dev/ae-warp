package dev.karilaa.aewarp;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;

record Destination(UUID worldId, String worldKey, double x, double y, double z, float yaw, float pitch) {
    Destination {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("Некорректные координаты варпа");
        }
    }

    static Destination from(Location location) {
        World world = location.getWorld();
        return new Destination(world.getUID(), world.getKey().toString(), location.getX(),
                location.getY(), location.getZ(), location.getYaw(), location.getPitch());
    }

    Location in(World world) {
        if (!world.getUID().equals(worldId)) {
            throw new IllegalArgumentException("Мир не соответствует варпу");
        }
        return new Location(world, x, y, z, yaw, pitch);
    }

    String coordinates() {
        return (int) Math.floor(x) + "  " + (int) Math.floor(y) + "  " + (int) Math.floor(z);
    }
}
