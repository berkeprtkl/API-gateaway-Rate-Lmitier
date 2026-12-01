package com.aegis.gateway.filter;

import com.aegis.gateway.ratelimit.ClientKeyResolver;
import com.aegis.gateway.ratelimit.ResilientRateLimiter;
import com.aegis.gateway.ratelimit.model.RateLimitDecision;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import com.aegis.gateway.rule.RuleProvider;
import com.aegis.gateway.telemetry.TrafficEvent;
import com.aegis.gateway.telemetry.TrafficTelemetryBus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class RateLimitGlobalFilter implements GlobalFilter, Ordered {

    public static final String HEADER_LIMIT = "X-RateLimit-Limit";
    public static final String HEADER_REMAINING = "X-RateLimit-Remaining";
    public static final String HEADER_RESET = "X-RateLimit-Reset";
    public static final String HEADER_POLICY = "X-RateLimit-Policy";
    public static final String HEADER_FALLBACK = "X-RateLimit-Fallback";

    private final RuleProvider ruleProvider;
    private final ClientKeyResolver clientKeyResolver;
    private final ResilientRateLimiter resilientRateLimiter;
    private final TrafficTelemetryBus telemetryBus;
    private final ObjectMapper objectMapper;
    private final String instanceId;

    public RateLimitGlobalFilter(
            RuleProvider ruleProvider,
            ClientKeyResolver clientKeyResolver,
            ResilientRateLimiter resilientRateLimiter,
            TrafficTelemetryBus telemetryBus,
            ObjectMapper objectMapper,
            @Value("${aegis.instance-id:gateway-local}") String instanceId) {
        this.ruleProvider = ruleProvider;
        this.clientKeyResolver = clientKeyResolver;
        this.resilientRateLimiter = resilientRateLimiter;
        this.telemetryBus = telemetryBus;
        this.objectMapper = objectMapper;
        this.instanceId = instanceId;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (path.startsWith("/actuator") || path.startsWith("/admin")) {
            return chain.filter(exchange);
        }

        String method = exchange.getRequest().getMethod().name();
        Optional<RateLimitRule> matchedRule = ruleProvider.matchRule(path, method);
        if (matchedRule.isEmpty()) {
            return chain.filter(exchange);
        }

        long startNanos = System.nanoTime();
        RateLimitRule rule = matchedRule.get();
        String subjectKey = clientKeyResolver.resolveKey(exchange, rule.scope());

        return resilientRateLimiter.evaluate(rule, subjectKey)
                .flatMap(decision -> handleDecision(exchange, chain, rule, subjectKey, decision, startNanos));
    }

    private Mono<Void> handleDecision(
            ServerWebExchange exchange,
            GatewayFilterChain chain,
            RateLimitRule rule,
            String subjectKey,
            RateLimitDecision decision,
            long startNanos) {

        HttpHeaders responseHeaders = exchange.getResponse().getHeaders();
        responseHeaders.set(HEADER_LIMIT, String.valueOf(decision.limit()));
        responseHeaders.set(HEADER_REMAINING, String.valueOf(decision.remaining()));
        responseHeaders.set(HEADER_RESET, String.valueOf(decision.resetEpochSeconds()));
        responseHeaders.set(HEADER_POLICY, decision.algorithm().name() + "; rule=" + rule.id());
        if (decision.fallbackTriggered() && decision.fallbackMode() != null) {
            responseHeaders.set(HEADER_FALLBACK, decision.fallbackMode().name());
        }

        if (decision.allowed()) {
            return chain.filter(exchange)
                    .doFinally(signal -> recordTelemetry(exchange, rule, subjectKey, decision, 200, startNanos));
        }

        HttpStatus status = decision.fallbackTriggered()
                ? HttpStatus.SERVICE_UNAVAILABLE
                : HttpStatus.TOO_MANY_REQUESTS;
        String errorTitle = decision.fallbackTriggered()
                ? "Service Unavailable (Fail-Closed)"
                : "Too Many Requests";
        String detailMessage = decision.fallbackTriggered()
                ? "Rate limiter store is unreachable and rule '" + rule.name() + "' enforces FAIL_CLOSED."
                : "Rate limit exceeded for rule '" + rule.name() + "'. Please retry later.";

        exchange.getResponse().setStatusCode(status);
        responseHeaders.set(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1L, decision.retryAfterSeconds())));
        responseHeaders.setContentType(MediaType.APPLICATION_JSON);

        recordTelemetry(exchange, rule, subjectKey, decision, status.value(), startNanos);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", errorTitle);
        body.put("message", detailMessage);
        body.put("ruleId", rule.id());
        body.put("algorithm", decision.algorithm().name());
        body.put("limit", decision.limit());
        body.put("fallbackTriggered", decision.fallbackTriggered());
        body.put("retryAfterSeconds", Math.max(1L, decision.retryAfterSeconds()));
        body.put("resetEpochSeconds", decision.resetEpochSeconds());
        body.put("timestamp", Instant.now().toString());

        byte[] jsonBytes = toJsonBytes(body);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(jsonBytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private void recordTelemetry(
            ServerWebExchange exchange,
            RateLimitRule rule,
            String subjectKey,
            RateLimitDecision decision,
            int defaultStatusCode,
            long startNanos) {
        if (telemetryBus == null) {
            return;
        }
        int resolvedStatus = exchange.getResponse().getStatusCode() != null
                ? exchange.getResponse().getStatusCode().value()
                : defaultStatusCode;
        long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);

        TrafficEvent event = new TrafficEvent(
                UUID.randomUUID().toString().substring(0, 8),
                Instant.now().toString(),
                instanceId,
                exchange.getRequest().getMethod().name(),
                exchange.getRequest().getPath().value(),
                subjectKey,
                rule.id(),
                decision.algorithm().name(),
                decision.allowed(),
                resolvedStatus,
                decision.remaining(),
                decision.limit(),
                decision.fallbackTriggered(),
                decision.fallbackMode() != null ? decision.fallbackMode().name() : null,
                latencyMs
        );
        telemetryBus.publish(event);
    }

    private byte[] toJsonBytes(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException e) {
            return "{\"status\":429,\"error\":\"Too Many Requests\"}".getBytes(StandardCharsets.UTF_8);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
