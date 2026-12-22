package com.letterworld.game;

/**
 * A player's presence record as stored in Redis. {@code instance} is the id of the
 * game-server replica holding the player's WebSocket, used to clean up after a crash.
 *
 * @param f facing direction, 1 = right, -1 = left
 * @param a animation name (idle, run, jump, fall)
 */
public record PlayerState(String id, String username, double x, double y, int f, String a, String instance) {

    /** The client-facing view, without internal server details. */
    public PlayerView toView() {
        return new PlayerView(id, username, x, y, f, a);
    }

    public record PlayerView(String id, String username, double x, double y, int f, String a) {
    }
}
