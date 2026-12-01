package com.aegis.gateway.ratelimit;

import com.aegis.gateway.config.ResilienceConfig;
import com.aegis.gateway.filter.RateLimitGlobalFilter;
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
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.util.AntPathMatcher;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Simulates 2 separate Gateway instances (gateway-1 and gateway-2) sharing a single
 * atomic counter backend under a 100-thread simultaneous burst (CyclicBarrier),
 * verifying zero race-condition overshoot and accurate HTTP 200 vs 429 counts.
 */
class MultiInstanceConcurrencyTest {

    @Test
    void enforcesExactDistributedQuotaAcrossTwoGatewayInstancesUnderHighConcurrency() throws Exception {
        ConcurrentHashMap<String, AtomicLong> sharedAtomicStore = new ConcurrentHashMap<>();

        RateLimitStrategy atomicSharedSlidingWindow = new RateLimitStrategy() {
            @Override
            public RateLimitAlgorithm getAlgorithm() {
                return RateLimitAlgorithm.SLIDING_WINDOW;
            }

            @Override
            public Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey) {
                return Mono.fromSupplier(() -> {
                    AtomicLong counter = sharedAtomicStore.computeIfAbsent(
                            rule.id() + ":" + subjectKey, k -> new AtomicLong(0));
                    long current = counter.incrementAndGet();
                    boolean allowed = current <= rule.limit();
                    long remaining = Math.max(0L, rule.limit() - current);
                    long reset = Instant.now().getEpochSecond() + rule.windowSeconds();
                    return new RateLimitDecision(
                            allowed,
                            rule.limit(),
                            remaining,
                            reset,
                            allowed ? 0L : rule.windowSeconds(),
                            rule.id(),
                            RateLimitAlgorithm.SLIDING_WINDOW,
                            subjectKey
                    );
                });
            }
        };

        RuleProvider ruleProvider = createRuleProvider();
        RateLimitGlobalFilter gatewayNode1 = buildGatewayNode("gateway-1", ruleProvider, atomicSharedSlidingWindow);
        RateLimitGlobalFilter gatewayNode2 = buildGatewayNode("gateway-2", ruleProvider, atomicSharedSlidingWindow);

        int totalRequests = 100;
        int expectedAllowed = 10; // /api/payments rule limit is 10 per user
        CyclicBarrier startGate = new CyclicBarrier(totalRequests);
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();

        AtomicInteger okCount = new AtomicInteger();
        AtomicInteger tooManyCount = new AtomicInteger();

        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < totalRequests; i++) {
                final RateLimitGlobalFilter targetNode = (i % 2 == 0) ? gatewayNode1 : gatewayNode2;
                tasks.add(() -> {
                    startGate.await();
                    MockServerWebExchange exchange = MockServerWebExchange.from(
                            MockServerHttpRequest.post("/api/payments")
                                    .header("X-User-Id", "shared-user-99")
                                    .build()
                    );
                    GatewayFilterChain chain = ex -> {
                        ex.getResponse().setStatusCode(HttpStatus.OK);
                        return Mono.empty();
                    };
                    targetNode.filter(exchange, chain).block();

                    HttpStatus code = (HttpStatus) exchange.getResponse().getStatusCode();
                    if (code == HttpStatus.OK) {
                        okCount.incrementAndGet();
                    } else if (code == HttpStatus.TOO_MANY_REQUESTS) {
                        tooManyCount.incrementAndGet();
                    }
                    return null;
                });
            }

            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(okCount.get()).isEqualTo(expectedAllowed);
        assertThat(tooManyCount.get()).isEqualTo(totalRequests - expectedAllowed);
    }

    private static RateLimitGlobalFilter buildGatewayNode(
            String nodeId,
            RuleProvider ruleProvider,
            RateLimitStrategy strategy) {
        ResilientRateLimiter limiter = new ResilientRateLimiter(
                new RateLimitStrategyRegistry(List.of(strategy)),
                new ResilienceConfig().redisRateLimiterCircuitBreaker(),
                200
        );
        return new RateLimitGlobalFilter(
                ruleProvider,
                new ClientKeyResolver(),
                limiter,
                new TrafficTelemetryBus(null, null, new ObjectMapper()),
                new ObjectMapper(),
                nodeId
        );
    }

    private static RuleProvider createRuleProvider() {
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
}
