package com.letterworld.metrics;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Game metrics, exposed at /actuator/prometheus as:
 * <ul>
 *   <li>letterworld_players_connected - players connected to this replica</li>
 *   <li>letterworld_players_online - players online across all replicas (same on every replica; use max())</li>
 *   <li>letterworld_notes_total - notes on the wall</li>
 *   <li>letterworld_notes_created_total - notes created through this replica</li>
 *   <li>letterworld_messages_received_total{type} / letterworld_messages_sent_total</li>
 *   <li>letterworld_pubsub_latency_seconds - publish on one replica to receipt on another, via Redis</li>
 *   <li>letterworld_client_rtt_seconds - WebSocket round trip measured by browsers</li>
 * </ul>
 */
@Component
public class GameMetrics {

    private static final Set<String> MESSAGE_TYPES = Set.of("join", "move", "note", "ping", "rtt","suggest");

    private final MeterRegistry registry;
    private final AtomicLong online = new AtomicLong();
    private final Counter notesCreated;
    private final Counter messagesSent;
    private final Counter eventsPublished;
    private final Timer pubSubLatency;
    private final Timer clientRtt;

    public GameMetrics(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder("letterworld.players.online", online, AtomicLong::doubleValue)
                .description("Players online across all replicas")
                .register(registry);
        this.notesCreated = Counter.builder("letterworld.notes.created")
                .description("Notes created through this replica")
                .register(registry);
        this.messagesSent = Counter.builder("letterworld.messages.sent")
                .description("WebSocket messages sent to clients")
                .register(registry);
        this.eventsPublished = Counter.builder("letterworld.events.published")
                .description("Events published to Redis pub/sub")
                .register(registry);
        this.pubSubLatency = Timer.builder("letterworld.pubsub.latency")
                .description("Time from an event being published on one replica to arriving on another")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(1))
                .maximumExpectedValue(Duration.ofSeconds(2))
                .register(registry);
        this.clientRtt = Timer.builder("letterworld.client.rtt")
                .description("WebSocket round-trip time reported by clients")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(1))
                .maximumExpectedValue(Duration.ofSeconds(5))
                .register(registry);
    }

    public void gauge(String name, String description, Supplier<Number> supplier) {
        Gauge.builder(name, supplier).description(description).register(registry);
    }

    public void setOnline(long count) {
        online.set(count);
    }

    public void messageReceived(String type) {
        if (MESSAGE_TYPES.contains(type)) {
            registry.counter("letterworld.messages.received", "type", type).increment();
        }
    }

    public void messageSent() {
        messagesSent.increment();
    }

    public void noteCreated() {
        notesCreated.increment();
    }

    public void eventPublished() {
        eventsPublished.increment();
    }

    public void recordPubSubLatency(long millis) {
        pubSubLatency.record(Math.max(0, millis), TimeUnit.MILLISECONDS);
    }

    public void recordIdeas(String outcome, long nanos) {
        Timer.builder("letterworld.ai.requests")
                .description("OpenAI note-idea requests")
                .tag("outcome", outcome)
                .publishPercentileHistogram()
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
    }
    
    public void recordClientRtt(double millis) {
        clientRtt.record((long) (millis * 1000), TimeUnit.MICROSECONDS);
    }
}
