package com.letterworld.game;

/**
 * Shared world constants. Keep in sync with client/js/level.js.
 */
public final class World {

    public static final int WIDTH = 4096;
    public static final int HEIGHT = 960;

    /** Where new players appear (center of the player sprite). */
    public static final double SPAWN_X = 160;
    public static final double SPAWN_Y = 820;

    public static final int MAX_NOTE_LENGTH = 500;

    /** Notes closer than this (in pixels) to an existing note are rejected so they don't stack. */
    public static final double NOTE_MIN_SPACING = 36;

    /** How often one player may leave a note. */
    public static final long NOTE_COOLDOWN_MS = 10_000;

    private World() {
    }
}
