package dev.karilaa.aewarp;

interface MapOverlay extends AutoCloseable {
    void refresh();

    @Override
    default void close() {}
}
