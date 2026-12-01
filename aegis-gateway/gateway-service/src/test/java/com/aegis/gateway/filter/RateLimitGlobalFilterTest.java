package com.aegis.gateway.filter;

import com.aegis.gateway.config.ResilienceConfig;
import com.aegis.gateway.ratelimit.ClientKeyResolver;
import com.aegis.gateway.ratelimit.ResilientRateLimiter;
import com.aegis.gateway.ratelimit.model.RateLimitAlgorithm;
import com.aegis.gateway.ratelimit.model.RateLimitDecision;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import com.aegis.gateway.ratelimit.strategy.RateLimitStrategy;
import com.aegis.gateway.ratelimit.strategy.RateLimitStrategyRegistry;
import com.aegis.gateway.rule.DefaultRules;
import com.aegis.gateway.rule.RuleProvider;
import com.aegis.gateway.telemetry.TrafficTelemetryBus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.util.AntPathMatcher;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitGlobalFilterTest {

    private static RuleProvider staticRuleProvider() {
        AntPathMatcher matcher = new AntPathMatcher();
        List<RateLimitRule> rules = DefaultRules.starterRules();
        return new RuleProvider() {
            @Override
            public List<RateLimitRule> getAllRules() {
                return rules;
            }

            @Override
            public Optional<RateLimitRule> matchRule(String path, String httpMethod) {
                return rules.stream()
                        .filter(RateLimitRule::enabled)
                        .filter(r -> "*".equals(r.httpMethod()) || r.httpMethod().equalsIgnoreCase(httpMethod))
                        .filter(r -> matcher.match(r.pathPattern(), path))
                        .min(Comparator.comparingInt(RateLimitRule::priority));
            }
        };
    }

    private static RateLimitStrategy stubStrategy(RateLimitAlgorithm algorithm, Mono<RateLimitDecision> outcome) {
        return new RateLimitStrategy() {
            @Override
            public RateLimitAlgorithm getAlgorithm() {
                return algorithm;
            }

            @Override
            public Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey) {
                return outcome;
            }
        };
    }

    @Test
    void forwardsRequestAndAddsRateLimitHeadersWhenAllowed() {
        RateLimitStrategy tokenBucket = stubStrategy(
                RateLimitAlgorithm.TOKEN_BUCKET,
                Mono.just(new RateLimitDecision(true, 20, 19, 1796130000L, 0, "rule-products", RateLimitAlgorithm.TOKEN_BUCKET, "k"))
        );

        ResilientRateLimiter limiter = new ResilientRateLimiter(
                new RateLimitStrategyRegistry(List.of(tokenBucket)),
                new ResilienceConfig().redisRateLimiterCircuitBreaker(),
                150
        );

        TrafficTelemetryBus bus = new TrafficTelemetryBus(null, null, new ObjectMapper());
        RateLimitGlobalFilter filter = new RateLimitGlobalFilter(
                staticRuleProvider(),
                new ClientKeyResolver(),
                limiter,
                bus,
                new ObjectMapper(),
                "gateway-test"
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/products").header("X-Forwarded-For", "198.51.100.5").build()
        );

        AtomicBoolean forwarded = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            forwarded.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(forwarded.get()).isTrue();
        assertThat(exchange.getResponse().getHeaders().getFirst(RateLimitGlobalFilter.HEADER_LIMIT)).isEqualTo("20");
        assertThat(exchange.getResponse().getHeaders().getFirst(RateLimitGlobalFilter.HEADER_REMAINING)).isEqualTo("19");
    }

    @Test
    void returnsHttp429WithRetryAfterWhenBlocked() {
        RateLimitStrategy slidingWindow = stubStrategy(
                RateLimitAlgorithm.SLIDING_WINDOW,
                Mono.just(new RateLimitDecision(false, 5, 0, 1796130060L, 42, "rule-auth-login", RateLimitAlgorithm.SLIDING_WINDOW, "k"))
        );

        ResilientRateLimiter limiter = new ResilientRateLimiter(
                new RateLimitStrategyRegistry(List.of(slidingWindow)),
                new ResilienceConfig().redisRateLimiterCircuitBreaker(),
                150
        );

        TrafficTelemetryBus bus = new TrafficTelemetryBus(null, null, new ObjectMapper());
        RateLimitGlobalFilter filter = new RateLimitGlobalFilter(
                staticRuleProvider(),
                new ClientKeyResolver(),
                limiter,
                bus,
                new ObjectMapper(),
                "gateway-test"
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/auth/login").header("X-Forwarded-For", "198.51.100.9").build()
        );

        AtomicBoolean forwarded = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            forwarded.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(forwarded.get()).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("42");
    }

    @Test
    void returnsHttp503WithFallbackHeaderWhenRedisDownOnFailClosedRule() {
        RateLimitStrategy brokenSlidingWindow = stubStrategy(
                RateLimitAlgorithm.SLIDING_WINDOW,
                Mono.error(new RuntimeException("Redis unreachable"))
        );

        ResilientRateLimiter limiter = new ResilientRateLimiter(
                new RateLimitStrategyRegistry(List.of(brokenSlidingWindow)),
                new ResilienceConfig().redisRateLimiterCircuitBreaker(),
                150
        );

        TrafficTelemetryBus bus = new TrafficTelemetryBus(null, null, new ObjectMapper());
        RateLimitGlobalFilter filter = new RateLimitGlobalFilter(
                staticRuleProvider(),
                new ClientKeyResolver(),
                limiter,
                bus,
                new ObjectMapper(),
                "gateway-test"
        );

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/payments").header("X-User-Id", "u-7").build()
        );

        AtomicBoolean forwarded = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            forwarded.set(true);
            return Mono.empty();
        };

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertThat(forwarded.get()).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exchange.getResponse().getHeaders().getFirst(RateLimitGlobalFilter.HEADER_FALLBACK))
                .isEqualTo("FAIL_CLOSED");
    }
}
