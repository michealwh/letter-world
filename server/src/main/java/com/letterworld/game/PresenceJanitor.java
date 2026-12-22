package com.letterworld.game;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.letterworld.metrics.GameMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every few seconds: refreshes this replica's heartbeat, removes players whose
 * replica has died (heartbeat expired) or who are no longer connected here,
 * updates the online-player gauge, and retries loading notes if Redis was down at startup.
 */
@Component
public class PresenceJanitor {

    private static final Logger log = LoggerFactory.getLogger(PresenceJanitor.class);

    private final PlayerRegistry players;
    private final GameWebSocketHandler handler;
    private final NoteService notes;
    private final InstanceInfo instance;
    private final GameMetrics metrics;

    public PresenceJanitor(PlayerRegistry players, GameWebSocketHandler handler, NoteService notes,
                           InstanceInfo instance, GameMetrics metrics) {
        this.players = players;
        this.handler = handler;
        this.notes = notes;
        this.instance = instance;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelay = 5_000)
    public void run() {
        try {
            players.heartbeat(instance.id());
            if (!notes.isLoaded()) {
                notes.load();
            }

            List<PlayerState> online = players.all();
            // Read local ids *after* the Redis snapshot so a player who joins in between
            // is never mistaken for a ghost.
            Set<String> localIds = handler.localPlayerIds();
            Map<String, Boolean> aliveInstances = new HashMap<>();
            int removed = 0;
            for (PlayerState p : online) {
                boolean stale = instance.id().equals(p.instance())
                        ? !localIds.contains(p.id())
                        : !aliveInstances.computeIfAbsent(p.instance(), players::isInstanceAlive);
                if (stale) {
                    handler.evict(p.id(), p.username());
                    removed++;
                }
            }
            metrics.setOnline(online.size() - removed);
            if (removed > 0) {
                log.info("Removed {} stale player(s)", removed);
            }
        } catch (RuntimeException e) {
            log.warn("Presence check failed: {}", e.getMessage());
        }
    }
}
