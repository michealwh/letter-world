package com.letterworld.game;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Comparator;

import com.letterworld.ai.NoteIdeaService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.letterworld.metrics.GameMetrics;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * The game protocol. All messages are JSON objects with a "t" (type) field.
 *
 * <pre>
 * Client -> server
 *   {t:"join",  username, x?, y?}        first message; x/y let a reconnecting player keep their spot
 *   {t:"move",  x, y, vx, vy, f, a}      sent ~15x/second while moving
 *   {t:"note",  text}                    pin a note at the player's position
 *   {t:"ping",  c}                       answered with {t:"pong", c}
 *   {t:"rtt",   ms}                      measured round trip, for metrics
 *
 * Server -> client
 *   {t:"welcome", you, players[], notes[], world, server}
 *   {t:"join",  player}  {t:"leave", id}  {t:"note", note}
 *   {t:"moves", p:[{i, n, x, y, vx, vy, f, a}]}   batched every tick
 *   {t:"error", code, message}  {t:"pong", c}
 * </pre>
 */
@Component
public class GameWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(GameWebSocketHandler.class);
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_LIMIT = 2 * 1024 * 1024;
    private static final long PRESENCE_WRITE_INTERVAL_MS = 1_000;
    private static final double MAX_SPEED = 2_000;

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final ObjectMapper mapper;
    private final PlayerRegistry players;
    private final NoteService notes;
    private final EventBus events;
    private final GameMetrics metrics;
    private final InstanceInfo instance;
    private final NoteIdeaService noteIdeas;
    private volatile long lastPresenceWrite;

    public GameWebSocketHandler(ObjectMapper mapper, PlayerRegistry players, NoteService notes,
                                EventBus events, GameMetrics metrics, InstanceInfo instance, NoteIdeaService noteIdeas) {
        this.mapper = mapper;
        this.players = players;
        this.notes = notes;
        this.events = events;
        this.metrics = metrics;
        this.instance = instance;
        this.noteIdeas = noteIdeas;
        metrics.gauge("letterworld.players.connected", "Players connected to this replica",
                () -> connections.values().stream().filter(Connection::isJoined).count());
    }

    @PostConstruct
    void init() {
        events.subscribe(this::onRemoteEvent);
    }

    // ---------------------------------------------------------------- connection lifecycle

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_LIMIT);
        connections.put(session.getId(), new Connection(safe));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Connection c = connections.get(session.getId());
        if (c == null) {
            return;
        }
        JsonNode msg;
        try {
            msg = mapper.readTree(message.getPayload());
        } catch (JsonProcessingException e) {
            return;
        }
        if (msg == null || !msg.isObject()) {
            return;
        }
        String type = msg.path("t").asText("");
        metrics.messageReceived(type);
        try {
            switch (type) {
                case "join" -> handleJoin(c, msg);
                case "move" -> handleMove(c, msg);
                case "note" -> handleNote(c, msg);
                case "ping" -> handlePing(c, msg);
                case "rtt" -> handleRtt(msg);
                case "suggest" -> handleSuggest(c);
                default -> { /* unknown message types are ignored */ }
            }
        } catch (RuntimeException e) {
            log.warn("Failed to handle '{}' message: {}", type, e.toString());
            sendError(c, "server_error", "Something went wrong on the server. Please try again.");
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.debug("Transport error on {}: {}", session.getId(), exception.getMessage());
        try {
            if (session.isOpen()) {
                session.close(CloseStatus.SERVER_ERROR);
            }
        } catch (IOException ignored) {
            // already closing
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Connection c = connections.remove(session.getId());
        if (c != null && c.isJoined()) {
            log.info("{} left ({})", c.username(), status.getCode());
            evict(c.playerId(), c.username());
        }
    }

    @PreDestroy
    void shutdown() {
        // Free names and tell everyone before the replica goes away. Clients reconnect
        // automatically and land on another replica.
        for (Connection c : connections.values()) {
            if (c.isJoined()) {
                evict(c.playerId(), c.username());
            }
            try {
                c.session.close(CloseStatus.SERVICE_RESTARTED);
            } catch (IOException | RuntimeException ignored) {
                // best effort
            }
        }
        try {
            players.clearHeartbeat(instance.id());
        } catch (RuntimeException ignored) {
            // Redis may already be gone; the heartbeat key expires on its own
        }
    }

    // ---------------------------------------------------------------- client messages

    private void handleJoin(Connection c, JsonNode msg) {
        if (c.isJoined()) {
            return;
        }
        String username = msg.path("username").asText("").trim();
        if (!Validation.isValidUsername(username)) {
            sendError(c, "invalid_username", "Names are 3–16 characters: letters, numbers, _ or -.");
            return;
        }
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        if (!players.claimUsername(username, id)) {
            sendError(c, "username_taken", "Someone is already playing as " + username + ".");
            return;
        }
        if (msg.hasNonNull("x") && msg.hasNonNull("y")) {
            c.x = Validation.clamp(msg.path("x").asDouble(), 0, World.WIDTH);
            c.y = Validation.clamp(msg.path("y").asDouble(), 0, World.HEIGHT);
        }
        c.join(id, username);
        PlayerState me = c.toState(instance.id());
        players.save(me);

        // From here on this connection also receives live events. The client queues
        // anything that arrives before the welcome and applies it afterwards.
        List<PlayerState.PlayerView> others = players.all().stream()
                .filter(p -> !p.id().equals(id))
                .map(PlayerState::toView)
                .toList();
        ObjectNode welcome = message("welcome");
        welcome.set("you", mapper.valueToTree(me.toView()));
        welcome.set("players", mapper.valueToTree(others));
        welcome.set("notes", mapper.valueToTree(notes.all()));
        ObjectNode world = welcome.putObject("world");
        world.put("width", World.WIDTH);
        world.put("height", World.HEIGHT);
        world.put("maxNoteLength", World.MAX_NOTE_LENGTH);
        world.put("noteCooldownMs", World.NOTE_COOLDOWN_MS);
        world.put("noteSpacing", World.NOTE_MIN_SPACING);
        world.put("noteSpacing", World.NOTE_MIN_SPACING);
        world.put("ideas", noteIdeas.isEnabled());
        welcome.put("server", instance.id());
        send(c, welcome);

        ObjectNode joined = message("join");
        joined.set("player", mapper.valueToTree(me.toView()));
        broadcastLocal(joined, c);
        events.publish(joined);
        log.info("{} joined", username);
    }

    private void handleMove(Connection c, JsonNode msg) {
        if (!c.isJoined()) {
            return;
        }
        c.x = Validation.clamp(msg.path("x").asDouble(c.x), 0, World.WIDTH);
        c.y = Validation.clamp(msg.path("y").asDouble(c.y), 0, World.HEIGHT);
        c.vx = Validation.clamp(msg.path("vx").asDouble(0), -MAX_SPEED, MAX_SPEED);
        c.vy = Validation.clamp(msg.path("vy").asDouble(0), -MAX_SPEED, MAX_SPEED);
        c.facing = msg.path("f").asInt(1) < 0 ? -1 : 1;
        c.anim = Validation.animation(msg.path("a").asText("idle"));
        c.dirty = true;
    }

    private void handleNote(Connection c, JsonNode msg) {
        if (!c.isJoined()) {
            return;
        }
        String text = Validation.cleanNoteText(msg.path("text").asText(""));
        if (text.isEmpty()) {
            sendError(c, "empty_note", "Write something first.");
            return;
        }
        if (Validation.length(text) > World.MAX_NOTE_LENGTH) {
            sendError(c, "note_too_long", "Notes can be up to " + World.MAX_NOTE_LENGTH + " characters.");
            return;
        }
        long now = System.currentTimeMillis();
        long wait = World.NOTE_COOLDOWN_MS - (now - c.lastNoteAt);
        if (wait > 0) {
            sendError(c, "slow_down", "You can pin another note in " + ((wait + 999) / 1000) + "s.");
            return;
        }
        // Pinned on the wall at the player's chest height.
        double x = Validation.clamp(c.x, 16, World.WIDTH - 16);
        double y = Validation.clamp(c.y - 6, 16, World.HEIGHT - 16);
        Note note = notes.create(c.username(), x, y, text);
        if (note == null) {
            sendError(c, "too_close", "There's already a note here. Move a little and try again.");
            return;
        }
        c.lastNoteAt = now;
        ObjectNode evt = message("note");
        evt.set("note", mapper.valueToTree(note));
        broadcastLocal(evt, null);
        events.publish(evt);
        log.info("{} pinned note #{}", c.username(), note.id());
    }

        /** How often one player can ask for note ideas. */
    private static final long IDEAS_COOLDOWN_MS = 10_000;

    /**
     * Asks OpenAI for note ideas. The call takes a second or more, so it runs in the
     * background: the player keeps playing and the ideas arrive when they're ready.
     */
    private void handleSuggest(Connection c) {
        if (!c.isJoined() || c.ideasPending) {
            return;
        }
        if (!noteIdeas.isEnabled()) {
            sendError(c, "ideas_off", "Note ideas aren't turned on for this server.");
            return;
        }
        long now = System.currentTimeMillis();
        long wait = IDEAS_COOLDOWN_MS - (now - c.lastIdeasAt);
        if (wait > 0) {
            sendError(c, "ideas_wait", "You can ask for more ideas in " + ((wait + 999) / 1000) + "s.");
            return;
        }
        boolean allowed;
        try {
            allowed = noteIdeas.tryUseDailyQuota();
        } catch (RuntimeException e) {
            sendError(c, "ideas_failed", "Couldn't get note ideas right now. Try again in a bit.");
            return;
        }
        if (!allowed) {
            sendError(c, "ideas_limit", "Note ideas hit today's limit. Try again tomorrow.");
            return;
        }

        c.lastIdeasAt = now;
        c.ideasPending = true;
        long started = System.nanoTime();
        noteIdeas.suggest(nearbyNoteTexts(c.x, c.y)).whenComplete((ideas, error) -> {
            c.ideasPending = false;
            metrics.recordIdeas(error == null ? "ok" : "failed", System.nanoTime() - started);
            if (error != null) {
                log.warn("Note ideas failed: {}", error.getMessage());
                sendError(c, "ideas_failed", "Couldn't get note ideas right now. Try again in a bit.");
                return;
            }
            ObjectNode reply = message("ideas");
            ArrayNode list = reply.putArray("ideas");
            ideas.forEach(list::add);
            send(c, reply);
        });
    }

    /** Text of up to 3 notes within 600 px of the player, closest first. */
    private List<String> nearbyNoteTexts(double x, double y) {
        return notes.all().stream()
                .filter(n -> distanceSq(n, x, y) < 600 * 600)
                .sorted(Comparator.comparingDouble(n -> distanceSq(n, x, y)))
                .limit(3)
                .map(Note::text)
                .toList();
    }

    private static double distanceSq(Note n, double x, double y) {
        double dx = n.x() - x;
        double dy = n.y() - y;
        return dx * dx + dy * dy;
    }

    private void handlePing(Connection c, JsonNode msg) {
        ObjectNode pong = message("pong");
        pong.set("c", msg.path("c"));
        send(c, pong);
    }

    private void handleRtt(JsonNode msg) {
        double ms = msg.path("ms").asDouble(-1);
        if (ms >= 0 && ms <= 60_000) {
            metrics.recordClientRtt(ms);
        }
    }

    // ---------------------------------------------------------------- ticking & sync

    /** Sends everyone's movement in one batched message about 15 times a second. */
    @Scheduled(fixedRate = 66)
    public void tick() {
        ArrayNode moves = mapper.createArrayNode();
        for (Connection c : connections.values()) {
            if (c.isJoined() && c.dirty) {
                c.dirty = false;
                ObjectNode m = moves.addObject();
                m.put("i", c.playerId());
                m.put("n", c.username());
                m.put("x", Validation.round1(c.x));
                m.put("y", Validation.round1(c.y));
                m.put("vx", Math.round(c.vx));
                m.put("vy", Math.round(c.vy));
                m.put("f", c.facing);
                m.put("a", c.anim);
            }
        }
        if (!moves.isEmpty()) {
            ObjectNode evt = message("moves");
            evt.set("p", moves);
            broadcastLocal(evt, null);
            events.publish(evt);
        }

        long now = System.currentTimeMillis();
        if (now - lastPresenceWrite >= PRESENCE_WRITE_INTERVAL_MS) {
            lastPresenceWrite = now;
            List<PlayerState> states = new ArrayList<>();
            for (Connection c : connections.values()) {
                if (c.isJoined()) {
                    states.add(c.toState(instance.id()));
                }
            }
            try {
                players.saveAll(states);
            } catch (RuntimeException e) {
                log.debug("Presence write failed: {}", e.getMessage());
            }
        }
    }

    private void onRemoteEvent(ObjectNode evt) {
        String type = evt.path("t").asText("");
        switch (type) {
            case "note" -> {
                try {
                    notes.addFromRemote(mapper.treeToValue(evt.path("note"), Note.class));
                } catch (JsonProcessingException e) {
                    log.warn("Bad note event: {}", e.getMessage());
                    return;
                }
                broadcastLocal(evt, null);
            }
            case "join", "leave", "moves" -> broadcastLocal(evt, null);
            default -> { /* not for clients */ }
        }
    }

    /** Removes a player everywhere. Safe to call more than once for the same player. */
    public void evict(String playerId, String username) {
        boolean removed;
        try {
            removed = players.remove(playerId, username);
        } catch (RuntimeException e) {
            log.warn("Could not remove {} from Redis: {}", username, e.getMessage());
            removed = true;
        }
        ObjectNode evt = message("leave");
        evt.put("id", playerId);
        broadcastLocal(evt, null);
        if (removed) {
            events.publish(evt);
        }
    }

    public Set<String> localPlayerIds() {
        Set<String> ids = new HashSet<>();
        for (Connection c : connections.values()) {
            if (c.isJoined()) {
                ids.add(c.playerId());
            }
        }
        return ids;
    }

    // ---------------------------------------------------------------- sending

    private ObjectNode message(String type) {
        ObjectNode node = mapper.createObjectNode();
        node.put("t", type);
        return node;
    }

    private void sendError(Connection c, String code, String text) {
        ObjectNode err = message("error");
        err.put("code", code);
        err.put("message", text);
        send(c, err);
    }

    private void send(Connection c, ObjectNode msg) {
        try {
            sendRaw(c, new TextMessage(mapper.writeValueAsString(msg)));
        } catch (JsonProcessingException e) {
            log.error("Could not serialize message", e);
        }
    }

    private void broadcastLocal(ObjectNode msg, Connection except) {
        TextMessage text;
        try {
            text = new TextMessage(mapper.writeValueAsString(msg));
        } catch (JsonProcessingException e) {
            log.error("Could not serialize message", e);
            return;
        }
        for (Connection c : connections.values()) {
            if (c != except && c.isJoined()) {
                sendRaw(c, text);
            }
        }
    }

    private void sendRaw(Connection c, TextMessage text) {
        if (!c.session.isOpen()) {
            return;
        }
        try {
            c.session.sendMessage(text);
            metrics.messageSent();
        } catch (IOException | RuntimeException e) {
            // Slow or broken client; the decorator closes it if it falls too far behind.
            log.debug("Send failed: {}", e.getMessage());
        }
    }
}
