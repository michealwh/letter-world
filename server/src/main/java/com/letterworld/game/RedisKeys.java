package com.letterworld.game;

public final class RedisKeys {

    /** Hash: note id -> note JSON. The permanent store for all notes. */
    public static final String NOTES = "lw:notes";
    /** Counter used to assign note ids. */
    public static final String NOTE_SEQ = "lw:notes:seq";
    /** Hash: player id -> PlayerState JSON for everyone online on any replica. */
    public static final String PLAYERS = "lw:players";
    /** Hash: lower-cased username -> player id, so names are unique across replicas. */
    public static final String USERNAMES = "lw:usernames";
    /** Prefix for per-replica heartbeat keys (with TTL). */
    public static final String INSTANCE_PREFIX = "lw:instance:";
    /** Pub/sub channel that keeps replicas in sync. */
    public static final String EVENTS_CHANNEL = "lw:events";

    private RedisKeys() {
    }
}
