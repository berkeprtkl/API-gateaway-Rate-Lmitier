package com.aegis.gateway.ratelimit;

import com.aegis.gateway.ratelimit.model.FailureMode;
import com.aegis.gateway.ratelimit.model.RateLimitDecision;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import com.aegis.gateway.ratelimit.strategy.RateLimitStrategy;
import com.aegis.gateway.ratelimit.strategy.RateLimitStrategyRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Wraps distributed Redis rate-limit evaluations with an aggressive timeout,
 * a Resilience4j Circuit Breaker, and per-rule hybrid fallback (FAIL_OPEN / FAIL_CLOSED).
 */
@Service
public class ResilientRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(ResilientRateLimiter.class);

    private final RateLimitStrategyRegistry strategyRegistry;
    private final CircuitBreaker redisCircuitBreaker;
    private final Duration redisTimeout;

    public ResilientRateLimiter(
            RateLimitStrategyRegistry strategyRegistry,
            CircuitBreaker redisRateLimiterCircuitBreaker,
            @Value("${aegis.ratelimit.redis-timeout-ms:150}") long redisTimeoutMs) {
        this.strategyRegistry = strategyRegistry;
        this.redisCircuitBreaker = redisRateLimiterCircuitBreaker;
        this.redisTimeout = Duration.ofMillis(redisTimeoutMs);
    }

    public Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey) {
        RateLimitStrategy strategy = strategyRegistry.getStrategy(rule.algorithm());

        return strategy.evaluate(rule, subjectKey)
                .timeout(redisTimeout)
                .transformDeferred(CircuitBreakerOperator.of(redisCircuitBreaker))
                .onErrorResume(ex -> {
                    log.warn("Redis rate-limit evaluation failed for rule='{}' (cbState={}). Applying {}: {}",
                            rule.id(), redisCircuitBreaker.getState(), rule.failureMode(), ex.getMessage());

                    if (rule.failureMode() == FailureMode.FAIL_CLOSED) {
                        return Mono.just(RateLimitDecision.failClosed(rule, subjectKey, 5L));
                    }
                    return Mono.just(RateLimitDecision.failOpen(rule, subjectKey));
                });
    }

    public CircuitBreaker.State getCircuitBreakerState() {
        return redisCircuitBreaker.getState();
    }
}
