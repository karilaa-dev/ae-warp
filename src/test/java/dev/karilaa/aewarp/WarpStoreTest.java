package dev.karilaa.aewarp;

import static dev.karilaa.aewarp.Visibility.HIDDEN;
import static dev.karilaa.aewarp.Visibility.PROFILE;
import static dev.karilaa.aewarp.Visibility.PUBLIC;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WarpStoreTest {
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID guest = UUID.randomUUID();
    private final Destination home = new Destination(UUID.randomUUID(), "custom:moon/caves",
            -5.25, 74.75, 17.1, -80.5f, 22.875f);

    @TempDir Path folder;
    private Path file;
    private WarpStore store;
    private WarpIndex index;

    @BeforeEach
    void open() throws Exception {
        file = folder.resolve("warps.db");
        store = new WarpStore(file, 0);
        index = store.index();
    }

    @AfterEach
    void close() throws Exception {
        store.close();
    }

    private void restart() throws Exception {
        close();
        open();
    }

    private Warp create(String name) {
        return store.create(alice, "Alice", name, home, Optional.empty()).join();
    }

    private static void assertRejected(CompletableFuture<?> action) {
        CompletionException error = assertThrows(CompletionException.class, action::join);
        assertInstanceOf(WarpStore.Rejected.class, error.getCause());
    }

    @Test
    void profileIsNotGlobalAndHiddenDoesNotLeakByNameOrStaleSelection() {
        Warp warp = create("Мой_дом-2");
        assertEquals(PROFILE, warp.visibility());
        assertEquals(List.of(warp), index.profile(guest, alice));
        assertEquals(warp, index.find(guest, alice, "мой_ДОМ-2").orElseThrow());
        assertEquals(alice, index.playerId(guest, "aLiCe").orElseThrow());
        assertTrue(index.published().isEmpty());
        assertTrue(index.matches(guest, warp.name()).isEmpty());
        Warp published = store.visibility(alice, warp, PUBLIC).join();
        assertEquals(List.of(published), index.published());
        assertEquals(List.of(published), index.matches(guest, warp.name()));
        Warp hidden = store.visibility(alice, published, HIDDEN).join();
        assertTrue(index.published().isEmpty());
        assertFalse(index.isCurrent(guest, published));
        assertFalse(index.isCurrent(guest, hidden));
        assertTrue(index.profile(guest, alice).isEmpty());
        assertTrue(index.playerNames(guest).isEmpty());
        assertTrue(index.playerId(guest, "Alice").isEmpty());
        assertTrue(index.find(guest, alice, warp.name()).isEmpty());
        assertTrue(index.matches(guest, warp.name()).isEmpty());
        assertEquals(List.of(hidden), index.matches(alice, warp.name()));
        Warp shown = store.visibility(alice, hidden, PROFILE).join();
        assertEquals(List.of(shown), index.profile(guest, alice));
        assertTrue(index.published().isEmpty());
    }

    @Test
    void defaultAppliesOnlyToFutureWarpsAndSurvivesRestartAndDeletingEverything() throws Exception {
        Warp existing = create("Before");
        var setting = store.setDefault(alice, true);
        Warp secret = create("After");
        assertEquals(HIDDEN, setting.join());
        assertEquals(HIDDEN, secret.visibility());
        assertEquals(List.of(existing), index.profile(bob, alice));
        assertEquals(PROFILE, store.create(bob, "Bob", "After", home, Optional.empty()).join().visibility());
        restart();
        assertEquals(HIDDEN, index.defaultFor(alice));
        assertEquals(PROFILE, index.defaultFor(bob));
        assertEquals(List.of(existing), index.profile(bob, alice));
        assertEquals(secret, index.find(alice, alice, "after").orElseThrow());
        store.delete(alice, secret).join();
        store.delete(alice, existing).join();
        restart();
        assertEquals(HIDDEN, create("Секрет").visibility());
        store.setDefault(alice, false).join();
        restart();
        assertEquals(PROFILE, create("Кафе").visibility());
        assertEquals(HIDDEN, index.find(alice, alice, "Секрет").orElseThrow().visibility());
    }

    @Test
    void oneOffDialogChoiceDoesNotChangeDefault() {
        assertEquals(HIDDEN, store.create(alice, "Alice", "one", home, Optional.of(true)).join().visibility());
        assertEquals(PROFILE, create("two").visibility());
        store.setDefault(alice, true).join();
        assertEquals(PROFILE, store.create(alice, "Alice", "three", home, Optional.of(false)).join().visibility());
        assertEquals(HIDDEN, create("four").visibility());
    }

    @Test
    void ownerCheckAndIdentityPreventStaleOrForeignWrites() {
        Warp original = create("house");
        assertRejected(store.visibility(guest, original, PUBLIC));
        assertRejected(store.move(bob, original, home));
        assertRejected(store.delete(guest, original));
        Warp updated = store.visibility(alice, original, PUBLIC).join();
        assertRejected(store.visibility(alice, original, HIDDEN));
        store.delete(alice, updated).join();
        Warp replacement = create("house");
        assertNotEquals(updated.id(), replacement.id());
        assertRejected(store.delete(alice, updated));
        assertFalse(index.isCurrent(guest, updated));
        assertTrue(index.isCurrent(guest, replacement));
    }

    @Test
    void duplicateNamesAreLocalToAnOwnerAndGlobalAmbiguityIsExplicit() {
        var first = store.create(alice, "Alice", "Дом", home, Optional.empty());
        var second = store.create(alice, "Alice", "доМ", home, Optional.empty());
        Warp a = store.visibility(alice, first.join(), PUBLIC).join();
        assertRejected(second);
        Warp b = store.create(bob, "Bob", "ДОМ", home, Optional.empty()).join();
        assertEquals(List.of(a), index.matches(guest, "дом"));
        assertEquals(List.of(b), index.matches(bob, "дом"));
        b = store.visibility(bob, b, PUBLIC).join();
        assertEquals(List.of(a, b), index.matches(guest, "дом"));
        assertEquals(List.of(a), index.matches(alice, "дом"));
    }

    @Test
    void customWorldExactPositionAndRenamesSurviveReopening() throws Exception {
        Warp warp = store.visibility(alice, create("shop"), PUBLIC).join();
        restart();
        assertEquals(home, index.published().getFirst().destination());
        assertEquals("-6  74  17", home.coordinates());
        var another = new Destination(UUID.randomUUID(), "other:moon/caves", 3, -2, -6, 2, 31);
        Warp moved = store.move(alice, warp, another).join();
        assertTrue(store.rememberName(alice, "NewAlice").join());
        restart();
        assertEquals(List.of(moved.withOwnerName("NewAlice")), index.published());
        assertTrue(index.playerId(bob, "alice").isEmpty());
        assertEquals(alice, index.playerId(bob, "newalice").orElseThrow());
        assertEquals(another, index.published().getFirst().destination());
    }

    @Test
    void persistenceFailureNeverAcknowledgesOrExposesAnUncommittedPublication() throws Exception {
        Warp warp = create("secret");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var sql = connection.createStatement()) {
            sql.executeUpdate("""
                    CREATE TRIGGER fail_writes BEFORE UPDATE ON warps
                    BEGIN SELECT RAISE(ABORT, 'test failure'); END
                    """);
            var error = assertThrows(CompletionException.class, () -> store.visibility(alice, warp, PUBLIC).join());
            assertInstanceOf(SQLException.class, error.getCause());
        }
        assertTrue(index.published().isEmpty());
        assertTrue(index.isCurrent(alice, warp));
        restart();
        assertTrue(index.isCurrent(alice, warp));
    }

    @Test
    void validationAndConfiguredLimitAreEnforced() throws Exception {
        for (String name : List.of("", "a b", "🔑", "../path", "<b>", "a".repeat(33))) {
            assertRejected(store.create(alice, "Alice", name, home, Optional.empty()));
        }
        close();
        store = new WarpStore(file, 1);
        Warp first = create("а".repeat(32));
        assertRejected(store.create(alice, "Alice", "second", home, Optional.empty()));
        store.delete(alice, first).join();
        assertEquals("second", create("second").name());
    }

    @Test
    void manualSqlRowsDefaultToProfileAndRemainEditable() throws Exception {
        close();
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var sql = connection.prepareStatement("""
                     INSERT INTO warps (owner_id, owner_name, name, world_id, world_key, x, y, z)
                     VALUES (?, 'Alice', 'Рынок', ?, 'custom:town', 12.5, 71, -3)
                     """)) {
            sql.setString(1, alice.toString().toUpperCase(java.util.Locale.ROOT));
            sql.setString(2, home.worldId().toString());
            assertEquals(1, sql.executeUpdate());
        }
        open();
        Warp warp = index.find(bob, alice, "рынок").orElseThrow();
        assertEquals(PROFILE, warp.visibility());
        assertEquals(0, warp.destination().yaw());
        assertEquals(0, warp.destination().pitch());
        assertTrue(index.published().isEmpty());
        assertEquals(List.of(warp), index.browse(true));
        assertEquals(List.of(warp), index.browse(false));
        assertEquals(List.of(new WarpIndex.Profile(alice, "Alice", 1)), index.players(bob));
        Warp published = store.visibility(alice, warp, PUBLIC).join();
        assertTrue(index.browse(true).isEmpty());
        assertEquals(List.of(published), index.browse(false));
        store.visibility(alice, published, HIDDEN).join();
        assertTrue(index.browse(false).isEmpty());
        assertTrue(index.players(bob).isEmpty());
        assertEquals(1, index.players(alice).size());
        restart();
        assertTrue(index.browse(false).isEmpty());
        assertTrue(index.find(alice, alice, "Рынок").isPresent());
    }

    @Test
    void directoryCountsAndNamesAreIsolatedAndAlwaysFollowVisibility() {
        Warp aliceShared = create("Park");
        Warp aliceSecret = store.create(alice, "Alice", "Island", home, Optional.of(true)).join();
        Warp bobSecret = store.create(bob, "Bob", "Island", home, Optional.of(true)).join();
        assertEquals(List.of(new WarpIndex.Profile(alice, "Alice", 1)), index.players(guest));
        assertEquals(List.of(new WarpIndex.Profile(alice, "Alice", 2)), index.players(alice));
        assertEquals(List.of("Alice", "Bob"), index.playerNames(bob));
        assertEquals(List.of("Alice"), index.playerNames(alice));
        assertEquals(List.of(aliceShared), index.browse(true));
        Warp published = store.visibility(bob, bobSecret, PUBLIC).join();
        assertEquals(List.of(aliceShared, published), index.browse(false));
        assertEquals(List.of("Alice", "Bob"), index.playerNames(guest));
        store.visibility(alice, aliceShared, HIDDEN).join();
        assertEquals(List.of("Bob"), index.playerNames(guest));
        assertTrue(index.browse(true).isEmpty());
        store.delete(alice, aliceSecret).join();
        assertEquals(1, index.players(alice).getFirst().count());
        assertTrue(store.rememberName(bob, "Alex").join());
        assertTrue(index.playerId(guest, "Bob").isEmpty());
        assertEquals(bob, index.playerId(guest, "Alex").orElseThrow());
        assertEquals("Alex", index.browse(false).getFirst().ownerName());
    }

    @Test
    void recycledNamesAreAmbiguousUntilAnOwnerIsRenamed() {
        create("First");
        store.create(bob, "ALICE", "Second", home, Optional.empty()).join();
        assertTrue(index.playerId(guest, "Alice").isEmpty());
        assertEquals(2, index.players(guest).size());
        assertTrue(store.rememberName(alice, "Zoe").join());
        assertEquals(bob, index.playerId(guest, "alice").orElseThrow());
        assertEquals(List.of("ALICE", "Zoe"), index.playerNames(guest));
        assertEquals(List.of("Second", "First"), index.browse(true).stream().map(Warp::name).toList());
    }

    @Test
    void malformedSqlEntryIdentifiesTheRowAndDoesNotRewriteTheDatabase() throws Exception {
        Warp valid = create("Café");
        close();
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var sql = db.createStatement()) {
            sql.executeUpdate("""
                    INSERT INTO warps (id, owner_id, owner_name, name, world_id, world_key, x, y, z)
                    SELECT 'invalid', '1-1-1-1-1', owner_name, 'Park', world_id, world_key, x, y, z
                    FROM warps
                    """);
            SQLException failure = assertThrows(SQLException.class, () -> new WarpStore(file, 0));
            assertTrue(failure.getMessage().contains("id=invalid"));
            assertTrue(failure.getMessage().contains("owner_id"));
            assertEquals(1, sql.executeUpdate("DELETE FROM warps WHERE id = 'invalid'"));
            assertThrows(SQLException.class, () -> sql.executeUpdate("UPDATE warps SET x = 'bad coordinate'"));
            sql.executeUpdate("""
                    INSERT INTO warps (id, owner_id, owner_name, name, world_id, world_key, x, y, z)
                    SELECT 'duplicate', owner_id, owner_name, 'CAFÉ', world_id, world_key, x, y, z
                    FROM warps
                    """);
            SQLException duplicate = assertThrows(SQLException.class, () -> new WarpStore(file, 0));
            assertTrue(duplicate.getMessage().contains("Duplicate warp name"));
            assertEquals(1, sql.executeUpdate("DELETE FROM warps WHERE id = 'duplicate'"));
        }
        open();
        assertEquals(List.of(valid), index.profile(alice, alice));
    }
}
