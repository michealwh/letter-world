package com.letterworld.game;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.letterworld.metrics.GameMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Keeps replicas in sync. Every replica delivers its own events to its own players
 * directly, then publishes them to Redis; the other replicas pick them up here and
 * deliver them to their players. Events from this replica are ignored on the way back.
 */
@Component
public class EventBus implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(EventBus.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final InstanceInfo instance;
    private final GameMetrics metrics;
    private final List<Consumer<ObjectNode>> subscribers = new CopyOnWriteArrayList<>();
    private volatile long lastFailureLog;

    public EventBus(StringRedisTemplate redis, ObjectMapper mapper, InstanceInfo instance, GameMetrics metrics) {
        this.redis = redis;
        this.mapper = mapper;
        this.instance = instance;
        this.metrics = metrics;
    }

    public void subscribe(Consumer<ObjectNode> subscriber) {
        subscribers.add(subscriber);
    }

    public void publish(ObjectNode event) {
        ObjectNode envelope = event.deepCopy();
        envelope.put("origin", instance.id());
        envelope.put("ts", System.currentTimeMillis());
        try {
            redis.convertAndSend(RedisKeys.EVENTS_CHANNEL, mapper.writeValueAsString(envelope));
            metrics.eventPublished();
        } catch (JsonProcessingException e) {
            log.error("Could not serialize event", e);
        } catch (RuntimeException e) {
            long now = System.currentTimeMillis();
            if (now - lastFailureLog > 10_000) {
                lastFailureLog = now;
                log.warn("Could not publish event to Redis: {}", e.getMessage());
            }
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        ObjectNode event;
        try {
            JsonNode node = mapper.readTree(message.getBody());
            if (!(node instanceof ObjectNode obj)) {
                return;
            }
            event = obj;
        } catch (IOException e) {
            log.warn("Ignoring unreadable event: {}", e.getMessage());
            return;
        }
        if (instance.id().equals(event.path("origin").asText())) {
            return;
        }
        long ts = event.path("ts").asLong(0);
        if (ts > 0) {
            metrics.recordPubSubLatency(System.currentTimeMillis() - ts);
        }
        event.remove("origin");
        event.remove("ts");
        for (Consumer<ObjectNode> subscriber : subscribers) {
            try {
                subscriber.accept(event);
            } catch (RuntimeException e) {
                log.warn("Event subscriber failed", e);
            }
        }
    }
}
