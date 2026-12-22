package com.letterworld.game;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * Who is online, across every replica. Lives in Redis so a player joining on one
 * replica can see players connected to the others.
 */
@Service
public class PlayerRegistry {

    private static final Logger log = LoggerFactory.getLogger(PlayerRegistry.class);
    private static final Duration HEARTBEAT_TTL = Duration.ofSeconds(15);

    /** Deletes a username claim only if it still belongs to the given player. */
    private static final DefaultRedisScript<Long> RELEASE_USERNAME = new DefaultRedisScript<>(
            "if redis.call('HGET', KEYS[1], ARGV[1]) == ARGV[2] then "
                    + "return redis.call('HDEL', KEYS[1], ARGV[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public PlayerRegistry(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    /** Atomically reserves a username. Returns false if someone else has it. */
    public boolean claimUsername(String username, String playerId) {
        Boolean ok = redis.opsForHash().putIfAbsent(RedisKeys.USERNAMES, key(username), playerId);
        return Boolean.TRUE.equals(ok);
    }

    public void save(PlayerState state) {
        redis.opsForHash().put(RedisKeys.PLAYERS, state.id(), toJson(state));
    }

    public void saveAll(Collection<PlayerState> states) {
        if (states.isEmpty()) {
            return;
        }
        Map<String, String> values = new HashMap<>();
        for (PlayerState state : states) {
            values.put(state.id(), toJson(state));
        }
        redis.opsForHash().putAll(RedisKeys.PLAYERS, values);
    }

    /** Removes a player and frees their username. Returns true if this call removed them. */
    public boolean remove(String playerId, String username) {
        Long removed = redis.opsForHash().delete(RedisKeys.PLAYERS, playerId);
        redis.execute(RELEASE_USERNAME, List.of(RedisKeys.USERNAMES), key(username), playerId);
        return removed != null && removed > 0;
    }

    public List<PlayerState> all() {
        Map<Object, Object> entries = redis.opsForHash().entries(RedisKeys.PLAYERS);
        List<PlayerState> result = new ArrayList<>(entries.size());
        for (Object value : entries.values()) {
            try {
                result.add(mapper.readValue((String) value, PlayerState.class));
            } catch (JsonProcessingException | ClassCastException e) {
                log.warn("Skipping unreadable player record: {}", e.getMessage());
            }
        }
        return result;
    }

    public void heartbeat(String instanceId) {
        redis.opsForValue().set(RedisKeys.INSTANCE_PREFIX + instanceId, "1", HEARTBEAT_TTL);
    }

    public boolean isInstanceAlive(String instanceId) {
        return instanceId != null && Boolean.TRUE.equals(redis.hasKey(RedisKeys.INSTANCE_PREFIX + instanceId));
    }

    public void clearHeartbeat(String instanceId) {
        redis.delete(RedisKeys.INSTANCE_PREFIX + instanceId);
    }

    private static String key(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    private String toJson(PlayerState state) {
        try {
            return mapper.writeValueAsString(state);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
