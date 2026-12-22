package dev.karilaa.aewarp;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

record Warp(String id, UUID ownerId, String ownerName, String name, Visibility visibility, Destination destination) {
    static final int MAX_NAME_LENGTH = 32;
    private static final Pattern VALID_NAME = Pattern.compile("[\\p{L}\\p{Nd}_-]{1," + MAX_NAME_LENGTH + "}");

    static boolean validName(String name) {
        return VALID_NAME.matcher(name).matches();
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    boolean visibleTo(UUID viewer) {
        return visibility != Visibility.HIDDEN || ownerId.equals(viewer);
    }

    Warp withVisibility(Visibility next) {
        return new Warp(id, ownerId, ownerName, name, next, destination);
    }

    Warp movedTo(Destination next) {
        return new Warp(id, ownerId, ownerName, name, visibility, next);
    }

    Warp withOwnerName(String next) {
        return new Warp(id, ownerId, next, name, visibility, destination);
    }
}
