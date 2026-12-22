package com.letterworld.game;

import org.springframework.web.socket.WebSocketSession;

/** State for one WebSocket connection on this replica. */
final class Connection {

    final WebSocketSession session;

    private volatile String playerId;
    private volatile String username;

    volatile double x = World.SPAWN_X;
    volatile double y = World.SPAWN_Y;
    volatile double vx;
    volatile double vy;
    volatile int facing = 1;
    volatile String anim = "idle";

    /** Set when the player moved since the last tick broadcast. */
    volatile boolean dirty;
    volatile long lastNoteAt;
    volatile long lastIdeasAt;
    volatile boolean ideasPending;

    Connection(WebSocketSession session) {
        this.session = session;
    }

    void join(String id, String name) {
        this.username = name;
        this.playerId = id; // set last: isJoined() becomes true only once both are set
    }

    boolean isJoined() {
        return playerId != null;
    }

    String playerId() {
        return playerId;
    }

    String username() {
        return username;
    }

    PlayerState toState(String instanceId) {
        return new PlayerState(playerId, username, Validation.round1(x), Validation.round1(y), facing, anim, instanceId);
    }
}
