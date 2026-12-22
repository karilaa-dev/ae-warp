package dev.karilaa.aewarp;

import java.util.List;
import java.util.UUID;

record WarpSearch(String name, String owner, String world, String scope) {
    static final List<String> SCOPES = List.of("all", "public", "unpublished", "mine");
    static final WarpSearch EMPTY = new WarpSearch("", "", "", "all");

    static WarpSearch parse(String name, String owner, String world, String scope) {
        if (name == null || name.length() > Warp.MAX_NAME_LENGTH || owner == null || owner.length() > 32
                || world == null || world.length() > 128 || scope == null || !SCOPES.contains(scope)) return null;
        return new WarpSearch(name.strip(), owner.strip(), world.strip(), scope);
    }

    List<Warp> results(WarpIndex index, UUID viewer) {
        List<Warp> source = switch (scope) {
            case "mine" -> index.profile(viewer, viewer);
            case "public" -> index.published();
            case "unpublished" -> index.browse(true);
            default -> index.browse(false);
        };
        if (name.isEmpty() && owner.isEmpty() && world.isEmpty()) return source;
        String warpKey = Warp.key(name);
        String ownerKey = Warp.key(owner);
        String worldKey = Warp.key(world);
        return source.stream()
                .filter(warp -> warpKey.isEmpty() || Warp.key(warp.name()).contains(warpKey))
                .filter(warp -> ownerKey.isEmpty() || Warp.key(warp.ownerName()).contains(ownerKey))
                .filter(warp -> worldKey.isEmpty() || Warp.key(warp.destination().worldKey()).contains(worldKey))
                .toList();
    }
}
