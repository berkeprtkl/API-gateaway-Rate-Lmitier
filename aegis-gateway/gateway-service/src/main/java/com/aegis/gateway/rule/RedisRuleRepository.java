package com.aegis.gateway.rule;

import com.aegis.gateway.ratelimit.model.RateLimitRule;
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
import org.springframework.stereotype.Repository;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Distributed rule store backed by Redis Hash ("aegis:rules") with:
 * - Zero-latency local in-memory cache for hot-path request matching
 * - Redis Pub/Sub ("aegis:rules:updates") for instant cross-instance cache sync
 */
@Repository
public class RedisRuleRepository implements RuleProvider {

    private static final Logger log = LoggerFactory.getLogger(RedisRuleRepository.class);
    public static final String RULES_HASH_KEY = "aegis:rules";
    public static final String RULES_UPDATES_CHANNEL = "aegis:rules:updates";

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ReactiveRedisMessageListenerContainer listenerContainer;
    private final ObjectMapper objectMapper;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final ConcurrentHashMap<String, RateLimitRule> localCache = new ConcurrentHashMap<>();

    private Disposable pubSubSubscription;

    public RedisRuleRepository(
            ReactiveStringRedisTemplate redisTemplate,
            ReactiveRedisMessageListenerContainer listenerContainer,
            ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.listenerContainer = listenerContainer;
        this.objectMapper = objectMapper;
        seedLocalDefaults();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        loadOrSeedFromRedis()
                .doOnError(err -> log.warn("Could not sync initial rules from Redis (using local defaults): {}", err.getMessage()))
                .onErrorComplete()
                .subscribe();

        this.pubSubSubscription = listenerContainer
                .receive(ChannelTopic.of(RULES_UPDATES_CHANNEL))
                .flatMap(message -> {
                    log.info("Received rule sync event via Redis Pub/Sub: {}", message.getMessage());
                    return reloadFromRedis()
                            .onErrorResume(err -> {
                                log.warn("Failed to reload rules after Pub/Sub event: {}", err.getMessage());
                                return Mono.empty();
                            });
                })
                .retry()
                .subscribe();
    }

    @PreDestroy
    public void cleanup() {
        if (pubSubSubscription != null && !pubSubSubscription.isDisposed()) {
            pubSubSubscription.dispose();
        }
    }

    @Override
    public List<RateLimitRule> getAllRules() {
        return localCache.values().stream()
                .sorted(Comparator.comparingInt(RateLimitRule::priority).thenComparing(RateLimitRule::id))
                .toList();
    }

    public Optional<RateLimitRule> getRule(String id) {
        return Optional.ofNullable(localCache.get(id));
    }

    @Override
    public Optional<RateLimitRule> matchRule(String path, String httpMethod) {
        return localCache.values().stream()
                .filter(RateLimitRule::enabled)
                .filter(rule -> matchesMethod(rule.httpMethod(), httpMethod))
                .filter(rule -> pathMatcher.match(rule.pathPattern(), path))
                .min(Comparator.comparingInt(RateLimitRule::priority));
    }

    public Mono<RateLimitRule> saveRule(RateLimitRule incoming) {
        String id = StringUtils.hasText(incoming.id())
                ? incoming.id().trim()
                : "rule-" + UUID.randomUUID().toString().substring(0, 8);

        RateLimitRule rule = new RateLimitRule(
                id,
                incoming.name(),
                incoming.pathPattern(),
                StringUtils.hasText(incoming.httpMethod()) ? incoming.httpMethod().toUpperCase() : "*",
                incoming.scope(),
                incoming.algorithm(),
                incoming.limit(),
                incoming.windowSeconds(),
                incoming.failureMode(),
                incoming.enabled(),
                incoming.priority()
        );

        String json = serialize(rule);
        return redisTemplate.opsForHash()
                .put(RULES_HASH_KEY, rule.id(), json)
                .timeout(Duration.ofSeconds(2))
                .doOnSuccess(saved -> localCache.put(rule.id(), rule))
                .then(publishReloadEvent("SAVED:" + rule.id()))
                .thenReturn(rule);
    }

    public Mono<Boolean> deleteRule(String id) {
        return redisTemplate.opsForHash()
                .remove(RULES_HASH_KEY, id)
                .timeout(Duration.ofSeconds(2))
                .map(removedCount -> removedCount > 0)
                .doOnSuccess(removed -> {
                    if (Boolean.TRUE.equals(removed)) {
                        localCache.remove(id);
                    }
                })
                .flatMap(removed -> Boolean.TRUE.equals(removed)
                        ? publishReloadEvent("DELETED:" + id).thenReturn(true)
                        : Mono.just(false));
    }

    private Mono<Void> loadOrSeedFromRedis() {
        return redisTemplate.opsForHash().size(RULES_HASH_KEY)
                .timeout(Duration.ofSeconds(2))
                .flatMap(size -> {
                    if (size == 0) {
                        log.info("No rules found in Redis. Seeding {} starter rules.", DefaultRules.starterRules().size());
                        return Flux.fromIterable(DefaultRules.starterRules())
                                .flatMap(rule -> redisTemplate.opsForHash()
                                        .put(RULES_HASH_KEY, rule.id(), serialize(rule)))
                                .then(reloadFromRedis());
                    }
                    return reloadFromRedis();
                });
    }

    public Mono<Void> reloadFromRedis() {
        return redisTemplate.opsForHash().entries(RULES_HASH_KEY)
                .timeout(Duration.ofSeconds(2))
                .collectMap(
                        entry -> String.valueOf(entry.getKey()),
                        entry -> deserialize(String.valueOf(entry.getValue()))
                )
                .doOnNext(freshRules -> {
                    localCache.clear();
                    for (Map.Entry<String, RateLimitRule> e : freshRules.entrySet()) {
                        if (e.getValue() != null) {
                            localCache.put(e.getKey(), e.getValue());
                        }
                    }
                    log.info("Synced {} rate-limit rules into local cache.", localCache.size());
                })
                .then();
    }

    private Mono<Long> publishReloadEvent(String event) {
        return redisTemplate.convertAndSend(RULES_UPDATES_CHANNEL, event)
                .timeout(Duration.ofSeconds(2))
                .onErrorResume(err -> {
                    log.warn("Failed to publish rule update event '{}': {}", event, err.getMessage());
                    return Mono.just(0L);
                });
    }

    private void seedLocalDefaults() {
        for (RateLimitRule rule : DefaultRules.starterRules()) {
            localCache.put(rule.id(), rule);
        }
    }

    private boolean matchesMethod(String ruleMethod, String requestMethod) {
        return "*".equals(ruleMethod) || ruleMethod.equalsIgnoreCase(requestMethod);
    }

    private String serialize(RateLimitRule rule) {
        try {
            return objectMapper.writeValueAsString(rule);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize rate-limit rule " + rule.id(), e);
        }
    }

    private RateLimitRule deserialize(String json) {
        try {
            return objectMapper.readValue(json, RateLimitRule.class);
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize rule JSON: {}", json, e);
            return null;
        }
    }
}
