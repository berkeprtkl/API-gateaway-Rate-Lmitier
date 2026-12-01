package com.aegis.gateway.telemetry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.ReactiveRedisMessageListenerContainer;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.LongAdder;

/**
 * Fan-out telemetry bus across all gateway instances via Redis Pub/Sub,
 * with automatic local sink fallback when Redis is unreachable.
 */
@Service
public class TrafficTelemetryBus {

    private static final Logger log = LoggerFactory.getLogger(TrafficTelemetryBus.class);
    public static final String TELEMETRY_CHANNEL = "aegis:telemetry:events";
    private static final int MAX_RECENT_EVENTS = 60;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ReactiveRedisMessageListenerContainer listenerContainer;
    private final ObjectMapper objectMapper;

    private final Sinks.Many<TrafficEvent> eventSink = Sinks.many().multicast().directBestEffort();
    private final Deque<TrafficEvent> recentEvents = new ConcurrentLinkedDeque<>();

    private final LongAdder totalAllowed = new LongAdder();
    private final LongAdder totalBlocked = new LongAdder();
    private final LongAdder totalFallback = new LongAdder();

    private Disposable pubSubSubscription;

    public TrafficTelemetryBus(
            ReactiveStringRedisTemplate redisTemplate,
            ReactiveRedisMessageListenerContainer listenerContainer,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.listenerContainer = listenerContainer;
        this.objectMapper = objectMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startListening() {
        if (listenerContainer == null) {
            return;
        }
        this.pubSubSubscription = listenerContainer
                .receive(ChannelTopic.of(TELEMETRY_CHANNEL))
                .mapNotNull(msg -> deserialize(msg.getMessage()))
                .doOnNext(this::ingestLocal)
                .retry()
                .subscribe();
    }

    @PreDestroy
    public void stopListening() {
        if (pubSubSubscription != null && !pubSubSubscription.isDisposed()) {
            pubSubSubscription.dispose();
        }
    }

    public void publish(TrafficEvent event) {
        if (redisTemplate == null) {
            ingestLocal(event);
            return;
        }
        String payload = serialize(event);
        if (payload == null) {
            ingestLocal(event);
            return;
        }

        redisTemplate.convertAndSend(TELEMETRY_CHANNEL, payload)
                .timeout(Duration.ofMillis(120))
                .onErrorResume(err -> {
                    ingestLocal(event);
                    return Mono.just(0L);
                })
                .subscribe();
    }

    private void ingestLocal(TrafficEvent event) {
        if (event.allowed()) {
            totalAllowed.increment();
        } else {
            totalBlocked.increment();
        }
        if (event.fallbackTriggered()) {
            totalFallback.increment();
        }

        recentEvents.addFirst(event);
        while (recentEvents.size() > MAX_RECENT_EVENTS) {
            recentEvents.pollLast();
        }

        eventSink.tryEmitNext(event);
    }

    public Flux<TrafficEvent> stream() {
        return eventSink.asFlux();
    }

    public Map<String, Object> snapshot() {
        long allowed = totalAllowed.sum();
        long blocked = totalBlocked.sum();
        return Map.of(
                "totalRequests", allowed + blocked,
                "allowedRequests", allowed,
                "blockedRequests", blocked,
                "fallbackRequests", totalFallback.sum(),
                "recentEvents", new ArrayList<>(recentEvents)
        );
    }

    public List<TrafficEvent> getRecentEvents() {
        return new ArrayList<>(recentEvents);
    }

    private String serialize(TrafficEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            log.debug("Could not serialize telemetry event: {}", e.getMessage());
            return null;
        }
    }

    private TrafficEvent deserialize(String json) {
        try {
            return objectMapper.readValue(json, TrafficEvent.class);
        } catch (JsonProcessingException e) {
            log.debug("Could not deserialize telemetry event: {}", e.getMessage());
            return null;
        }
    }
}
