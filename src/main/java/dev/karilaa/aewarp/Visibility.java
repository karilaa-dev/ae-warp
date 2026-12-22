package dev.karilaa.aewarp;

enum Visibility {
    PROFILE("visibility.profile"),
    PUBLIC("visibility.public"),
    HIDDEN("visibility.hidden");

    final String key;

    Visibility(String key) {
        this.key = key;
    }
}
