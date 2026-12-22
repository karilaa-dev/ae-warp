package dev.karilaa.aewarp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;

final class WarpStore implements AutoCloseable {
    private final Connection connection;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("AeWarp-SQLite").factory());
    private final int limit;
    private final WarpIndex index = new WarpIndex();

    WarpStore(Path file, int limit) throws IOException, SQLException {
        this.limit = limit;
        Files.createDirectories(file.toAbsolutePath().getParent());
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
        try {
            load();
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    WarpIndex index() {
        return index;
    }

    private void load() throws SQLException {
        try (var sql = connection.createStatement()) {
            sql.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS warps (
                        id TEXT PRIMARY KEY NOT NULL DEFAULT (lower(hex(randomblob(16)))),
                        owner_id TEXT NOT NULL COLLATE NOCASE,
                        owner_name TEXT NOT NULL CHECK (length(trim(owner_name)) > 0),
                        name TEXT NOT NULL COLLATE NOCASE,
                        visibility TEXT NOT NULL DEFAULT 'PROFILE' CHECK (visibility IN ('PROFILE', 'HIDDEN', 'PUBLIC')),
                        world_id TEXT NOT NULL,
                        world_key TEXT NOT NULL CHECK (length(trim(world_key)) > 0),
                        x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL,
                        yaw REAL NOT NULL DEFAULT 0, pitch REAL NOT NULL DEFAULT 0,
                        UNIQUE (owner_id, name)
                    ) STRICT
                    """);
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS hidden_defaults (owner_id TEXT PRIMARY KEY NOT NULL COLLATE NOCASE)");
            try (ResultSet rows = sql.executeQuery("SELECT owner_id FROM hidden_defaults")) {
                while (rows.next()) index.setDefault(readUuid(rows, "owner_id"), true);
            }
            try (ResultSet rows = sql.executeQuery("SELECT * FROM warps")) {
                while (rows.next()) {
                    try {
                        loadWarp(rows);
                    } catch (IllegalArgumentException | SQLException e) {
                        throw new SQLException("Invalid entry in warps, id=" + rows.getString("id")
                                + " (" + e.getMessage() + ")", e);
                    }
                }
            }
        }
    }

    private void loadWarp(ResultSet row) throws SQLException {
        UUID owner = readUuid(row, "owner_id");
        String name = row.getString("name");
        if (!Warp.validName(name)) throw new SQLException("Invalid warp name");
        // SQLite NOCASE only folds ASCII. Also check Unicode names inserted outside the plugin.
        if (index.find(owner, owner, name).isPresent()) {
            throw new SQLException("Duplicate warp name for " + owner);
        }
        var destination = new Destination(readUuid(row, "world_id"), row.getString("world_key"),
                row.getDouble("x"), row.getDouble("y"), row.getDouble("z"),
                row.getFloat("yaw"), row.getFloat("pitch"));
        index.put(new Warp(row.getString("id"), owner, row.getString("owner_name"), name,
                Visibility.valueOf(row.getString("visibility")), destination));
    }

    private static UUID readUuid(ResultSet row, String column) throws SQLException {
        String raw = row.getString(column);
        try {
            UUID id = UUID.fromString(raw);
            // Java also accepts shortened UUIDs, which would never match the UPDATE/DELETE predicates.
            if (id.toString().equalsIgnoreCase(raw)) return id;
        } catch (IllegalArgumentException e) {
            throw new SQLException("Invalid UUID in " + column, e);
        }
        throw new SQLException("Expected full UUID in " + column);
    }

    CompletableFuture<Visibility> setDefault(UUID player, boolean hidden) {
        return submit(() -> {
            String query = hidden
                    ? "INSERT OR IGNORE INTO hidden_defaults (owner_id) VALUES (?)"
                    : "DELETE FROM hidden_defaults WHERE owner_id = ?";
            try (var sql = connection.prepareStatement(query)) {
                sql.setString(1, player.toString());
                sql.executeUpdate();
            }
            index.setDefault(player, hidden);
            return index.defaultFor(player);
        });
    }

    CompletableFuture<Warp> create(UUID owner, String ownerName, String name, Destination destination,
                                   Optional<Boolean> hiddenOverride) {
        return submit(() -> {
            if (!Warp.validName(name)) {
                throw new Rejected("error.name");
            }
            if (index.find(owner, owner, name).isPresent()) {
                throw new Rejected("error.duplicate");
            }
            if (limit > 0 && index.profile(owner, owner).size() >= limit) {
                throw new Rejected("error.limit", limit);
            }
            // Resolve on the writer so /warp default hidden immediately followed by /setwarp is ordered.
            Visibility visibility = hiddenOverride.map(hidden -> hidden ? Visibility.HIDDEN : Visibility.PROFILE)
                    .orElseGet(() -> index.defaultFor(owner));
            Warp warp;
            try (var sql = connection.prepareStatement("""
                    INSERT INTO warps (visibility, world_id, world_key, x, y, z, yaw, pitch,
                                       owner_id, owner_name, name)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """)) {
                bindLocation(sql, visibility, destination);
                sql.setString(9, owner.toString());
                sql.setString(10, ownerName);
                sql.setString(11, name);
                try (ResultSet row = sql.executeQuery()) {
                    if (!row.next()) throw new SQLException("Failed to create warp");
                    warp = new Warp(row.getString(1), owner, ownerName, name, visibility, destination);
                }
            }
            index.put(warp);
            return warp;
        });
    }

    CompletableFuture<Warp> visibility(UUID actor, Warp expected, Visibility next) {
        return update(actor, expected, w -> w.withVisibility(next));
    }

    CompletableFuture<Warp> move(UUID actor, Warp expected, Destination next) {
        return update(actor, expected, w -> w.movedTo(next));
    }

    private CompletableFuture<Warp> update(UUID actor, Warp expected, UnaryOperator<Warp> change) {
        return submit(() -> {
            checkOwner(actor, expected);
            Warp warp = change.apply(expected);
            try (var sql = connection.prepareStatement("""
                    UPDATE warps SET visibility = ?, world_id = ?, world_key = ?,
                                     x = ?, y = ?, z = ?, yaw = ?, pitch = ?
                    WHERE id = ? AND owner_id = ?
                    """)) {
                bindLocation(sql, warp.visibility(), warp.destination());
                sql.setString(9, warp.id());
                sql.setString(10, actor.toString());
                if (sql.executeUpdate() != 1) throw new SQLException("Варп не найден в базе");
            }
            index.put(warp);
            return warp;
        });
    }

    private static void bindLocation(PreparedStatement sql, Visibility visibility, Destination pos) throws SQLException {
        sql.setString(1, visibility.name());
        sql.setString(2, pos.worldId().toString());
        sql.setString(3, pos.worldKey());
        sql.setDouble(4, pos.x());
        sql.setDouble(5, pos.y());
        sql.setDouble(6, pos.z());
        sql.setFloat(7, pos.yaw());
        sql.setFloat(8, pos.pitch());
    }

    CompletableFuture<Warp> delete(UUID actor, Warp expected) {
        return submit(() -> {
            checkOwner(actor, expected);
            try (var sql = connection.prepareStatement("DELETE FROM warps WHERE id = ? AND owner_id = ?")) {
                sql.setString(1, expected.id());
                sql.setString(2, actor.toString());
                if (sql.executeUpdate() != 1) throw new SQLException("Варп не найден в базе");
            }
            index.remove(expected);
            return expected;
        });
    }

    private void checkOwner(UUID actor, Warp expected) {
        if (!actor.equals(expected.ownerId()) || !index.isCurrent(actor, expected)) {
            throw new Rejected("error.stale");
        }
    }

    CompletableFuture<Boolean> rememberName(UUID player, String name) {
        return submit(() -> {
            List<Warp> owned = index.profile(player, player);
            if (owned.stream().allMatch(w -> w.ownerName().equals(name))) return false;
            try (var sql = connection.prepareStatement("UPDATE warps SET owner_name = ? WHERE owner_id = ?")) {
                sql.setString(1, name);
                sql.setString(2, player.toString());
                sql.executeUpdate();
            }
            index.renameOwner(player, name);
            return true;
        });
    }

    private <T> CompletableFuture<T> submit(SqlTask<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return task.run();
            } catch (SQLException e) {
                throw new CompletionException(e);
            }
        }, writer);
    }

    @Override
    public void close() throws SQLException {
        writer.close(); // Drain accepted writes before closing the connection.
        connection.close();
    }

    @FunctionalInterface
    private interface SqlTask<T> {
        T run() throws SQLException;
    }

    static final class Rejected extends RuntimeException {
        final Object[] arguments;

        Rejected(String key, Object... arguments) {
            super(key);
            this.arguments = arguments;
        }
    }
}
