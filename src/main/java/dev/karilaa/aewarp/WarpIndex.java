package dev.karilaa.aewarp;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

// Only the database worker writes. Readers never hold a lock during disk or game operations.
final class WarpIndex {
    private final Map<UUID, Map<String, Warp>> profiles = new HashMap<>();
    private final Set<UUID> hiddenDefaults = new HashSet<>();
    private final Set<Warp> published = new TreeSet<>(Comparator
            .comparing(Warp::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Warp::ownerName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Warp::id));
    private List<Warp> publicList = List.of();
    private List<DirectoryEntry> directory;
    private List<Warp> sharedList;
    private List<Warp> unpublishedList;

    record Profile(UUID id, String name, int count) {}

    private record DirectoryEntry(UUID id, String name, int shared, int total) {
        int countFor(UUID viewer) {
            return id.equals(viewer) ? total : shared;
        }
    }

    synchronized Visibility defaultFor(UUID player) {
        return hiddenDefaults.contains(player) ? Visibility.HIDDEN : Visibility.PROFILE;
    }

    synchronized List<Warp> published() {
        if (publicList == null) publicList = List.copyOf(published);
        return publicList;
    }

    synchronized List<Warp> profile(UUID viewer, UUID owner) {
        return profiles.getOrDefault(owner, Map.of()).values().stream()
                .filter(warp -> warp.visibleTo(viewer)).toList();
    }

    // Profiles are already sorted by warp name. Sort the owners once per change, and reuse
    // the same order for both catalogues, the player directory and command suggestions.
    private List<DirectoryEntry> directory() {
        if (directory == null) {
            directory = profiles.entrySet().stream().map(entry -> {
                var warps = entry.getValue().values();
                String name = warps.iterator().next().ownerName();
                int shared = 0;
                for (Warp warp : warps) {
                    if (warp.visibility() != Visibility.HIDDEN) {
                        name = warp.ownerName();
                        shared++;
                    }
                }
                return new DirectoryEntry(entry.getKey(), name, shared, warps.size());
            }).sorted(Comparator.comparing(DirectoryEntry::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(DirectoryEntry::id)).toList();
        }
        return directory;
    }

    synchronized List<Warp> browse(boolean unpublishedOnly) {
        if (sharedList == null) {
            sharedList = directory().stream().filter(entry -> entry.shared() > 0)
                    .flatMap(entry -> profiles.get(entry.id()).values().stream())
                    .filter(w -> w.visibility() != Visibility.HIDDEN).toList();
            unpublishedList = sharedList.stream().filter(w -> w.visibility() == Visibility.PROFILE).toList();
        }
        return unpublishedOnly ? unpublishedList : sharedList;
    }

    synchronized List<Profile> players(UUID viewer) {
        return directory().stream().filter(entry -> entry.countFor(viewer) > 0)
                .map(entry -> new Profile(entry.id(), entry.name(), entry.countFor(viewer))).toList();
    }

    synchronized List<String> playerNames(UUID viewer) {
        return directory().stream().filter(entry -> entry.countFor(viewer) > 0).map(DirectoryEntry::name).toList();
    }

    synchronized Optional<UUID> playerId(UUID viewer, String name) {
        // A recycled nickname must never silently resolve to the wrong offline player.
        List<UUID> matches = directory().stream()
                .filter(entry -> entry.countFor(viewer) > 0 && entry.name().equalsIgnoreCase(name))
                .map(DirectoryEntry::id).limit(2).toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    synchronized Optional<Warp> find(UUID viewer, UUID owner, String name) {
        Warp warp = profiles.getOrDefault(owner, Map.of()).get(Warp.key(name));
        return Optional.ofNullable(warp).filter(w -> w.visibleTo(viewer));
    }

    synchronized boolean isCurrent(UUID viewer, Warp expected) {
        return find(viewer, expected.ownerId(), expected.name()).filter(expected::equals).isPresent();
    }

    // Short commands may only discover the player's own warps and explicitly published ones.
    synchronized List<Warp> matches(UUID viewer, String name) {
        Optional<Warp> own = find(viewer, viewer, name);
        if (own.isPresent()) return List.of(own.get());
        String key = Warp.key(name);
        return published().stream().filter(w -> Warp.key(w.name()).equals(key)).toList();
    }

    private void invalidateDirectory() {
        directory = null;
        sharedList = null;
        unpublishedList = null;
    }

    synchronized void put(Warp warp) {
        invalidateDirectory();
        Warp old = profiles.computeIfAbsent(warp.ownerId(), ignored -> new TreeMap<>())
                .put(Warp.key(warp.name()), warp);
        if (old != null && published.remove(old)) publicList = null;
        if (warp.visibility() == Visibility.PUBLIC && published.add(warp)) publicList = null;
    }

    synchronized void remove(Warp warp) {
        invalidateDirectory();
        Map<String, Warp> profile = profiles.get(warp.ownerId());
        profile.remove(Warp.key(warp.name()));
        if (profile.isEmpty()) profiles.remove(warp.ownerId());
        if (published.remove(warp)) publicList = null;
    }

    synchronized void renameOwner(UUID owner, String name) {
        for (Warp warp : profile(owner, owner)) put(warp.withOwnerName(name));
    }

    synchronized void setDefault(UUID player, boolean hidden) {
        if (hidden) hiddenDefaults.add(player);
        else hiddenDefaults.remove(player);
    }
}
