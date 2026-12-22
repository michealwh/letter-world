package com.letterworld.game;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.letterworld.metrics.GameMetrics;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Notes are stored permanently in Redis. Each replica also keeps an in-memory copy,
 * loaded at startup and kept current through pub/sub, so joining players get the
 * full wall without a Redis round trip per note.
 */
@Service
public class NoteService {

    private static final Logger log = LoggerFactory.getLogger(NoteService.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final GameMetrics metrics;
    private final Map<Long, Note> cache = new ConcurrentHashMap<>();
    private volatile boolean loaded;

    public NoteService(StringRedisTemplate redis, ObjectMapper mapper, GameMetrics metrics) {
        this.redis = redis;
        this.mapper = mapper;
        this.metrics = metrics;
        metrics.gauge("letterworld.notes.total", "Notes on the wall", cache::size);
    }

    @PostConstruct
    void init() {
        try {
            load();
        } catch (RuntimeException e) {
            // Redis may still be starting. PresenceJanitor retries until it works.
            log.warn("Could not load notes from Redis yet: {}", e.getMessage());
        }
    }

    public void load() {
        Map<Object, Object> entries = redis.opsForHash().entries(RedisKeys.NOTES);
        for (Object value : entries.values()) {
            try {
                Note note = mapper.readValue((String) value, Note.class);
                cache.put(note.id(), note);
            } catch (JsonProcessingException | ClassCastException e) {
                log.warn("Skipping unreadable note: {}", e.getMessage());
            }
        }
        loaded = true;
        log.info("Loaded {} notes from Redis", cache.size());
    }

    public boolean isLoaded() {
        return loaded;
    }

    public List<Note> all() {
        return cache.values().stream().sorted(Comparator.comparingLong(Note::id)).toList();
    }

    /**
     * Saves a new note. Returns null if it would overlap an existing note.
     */
    public synchronized Note create(String author, double x, double y, String text) {
        if (isTooClose(x, y)) {
            return null;
        }
        Long id = redis.opsForValue().increment(RedisKeys.NOTE_SEQ);
        if (id == null) {
            throw new IllegalStateException("Redis did not return a note id");
        }
        Note note = new Note(id, Validation.round1(x), Validation.round1(y), text, author, System.currentTimeMillis());
        try {
            redis.opsForHash().put(RedisKeys.NOTES, String.valueOf(id), mapper.writeValueAsString(note));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        cache.put(id, note);
        metrics.noteCreated();
        return note;
    }

    /** A note created on another replica. */
    public void addFromRemote(Note note) {
        cache.putIfAbsent(note.id(), note);
    }

    public boolean isTooClose(double x, double y) {
        double min = World.NOTE_MIN_SPACING * World.NOTE_MIN_SPACING;
        for (Note n : cache.values()) {
            double dx = n.x() - x;
            double dy = n.y() - y;
            if (dx * dx + dy * dy < min) {
                return true;
            }
        }
        return false;
    }
}
