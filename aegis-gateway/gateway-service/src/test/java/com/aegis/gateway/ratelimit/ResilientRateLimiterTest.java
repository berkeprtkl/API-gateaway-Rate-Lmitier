package com.aegis.gateway.ratelimit;

import com.aegis.gateway.config.ResilienceConfig;
import com.aegis.gateway.ratelimit.model.FailureMode;
import com.aegis.gateway.ratelimit.model.RateLimitAlgorithm;
import com.aegis.gateway.ratelimit.model.RateLimitDecision;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import com.aegis.gateway.ratelimit.model.RateLimitScope;
import com.aegis.gateway.ratelimit.strategy.RateLimitStrategy;
import com.aegis.gateway.ratelimit.strategy.RateLimitStrategyRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResilientRateLimiterTest {

    private static RateLimitRule sampleRule(FailureMode mode) {
        return new RateLimitRule(
                "rule-test",
                "Test Rule",
                "/api/test/**",
                "GET",
                RateLimitScope.IP,
                RateLimitAlgorithm.TOKEN_BUCKET,
                10,
                60,
                mode,
                true,
                10
        );
    }

    private static RateLimitStrategy failingRedisStrategy() {
        return new RateLimitStrategy() {
            @Override
            public RateLimitAlgorithm getAlgorithm() {
                return RateLimitAlgorithm.TOKEN_BUCKET;
            }

            @Override
            public Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey) {
                return Mono.error(new RuntimeException("Redis connection refused"));
            }
        };
    }

    @Test
    void allowsTrafficWhenRedisFailsAndRuleIsFailOpen() {
        CircuitBreaker cb = new ResilienceConfig().redisRateLimiterCircuitBreaker();
        ResilientRateLimiter limiter = new ResilientRateLimiter(
                new RateLimitStrategyRegistry(List.of(failingRedisStrategy())),
                cb,
                100
        );

        StepVerifier.create(limiter.evaluate(sampleRule(FailureMode.FAIL_OPEN), "ip:1.2.3.4"))
                .assertNext(decision -> {
                    assertThat(decision.allowed()).isTrue();
                    assertThat(decision.fallbackTriggered()).isTrue();
                    assertThat(decision.fallbackMode()).isEqualTo(FailureMode.FAIL_OPEN);
                })
                .verifyComplete();
    }

    @Test
    void blocksTrafficAndTripsCircuitBreakerWhenRedisFailsAndRuleIsFailClosed() {
        CircuitBreaker cb = new ResilienceConfig().redisRateLimiterCircuitBreaker();
        ResilientRateLimiter limiter = new ResilientRateLimiter(
                new RateLimitStrategyRegistry(List.of(failingRedisStrategy())),
                cb,
                100
        );

        RateLimitRule failClosedRule = sampleRule(FailureMode.FAIL_CLOSED);

        for (int i = 0; i < 6; i++) {
            StepVerifier.create(limiter.evaluate(failClosedRule, "ip:1.2.3.4"))
                    .assertNext(decision -> {
                        assertThat(decision.allowed()).isFalse();
                        assertThat(decision.fallbackTriggered()).isTrue();
                        assertThat(decision.fallbackMode()).isEqualTo(FailureMode.FAIL_CLOSED);
                    })
                    .verifyComplete();
        }

        assertThat(limiter.getCircuitBreakerState()).isEqualTo(CircuitBreaker.State.OPEN);
    }
}
