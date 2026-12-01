package com.aegis.gateway.admin;

import com.aegis.gateway.ratelimit.ResilientRateLimiter;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import com.aegis.gateway.rule.RedisRuleRepository;
import com.aegis.gateway.telemetry.TrafficEvent;
import com.aegis.gateway.telemetry.TrafficTelemetryBus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Configuration
public class AegisAdminRouter {

    private final RedisRuleRepository ruleStore;
    private final ResilientRateLimiter resilientLimiter;
    private final TrafficTelemetryBus telemetryBus;
    private final String gatewayNodeId;

    public AegisAdminRouter(
            RedisRuleRepository ruleStore,
            ResilientRateLimiter resilientLimiter,
            TrafficTelemetryBus telemetryBus,
            @Value("${aegis.instance-id:gateway-local}") String gatewayNodeId) {
        this.ruleStore = ruleStore;
        this.resilientLimiter = resilientLimiter;
        this.telemetryBus = telemetryBus;
        this.gatewayNodeId = gatewayNodeId;
    }

    @Bean
    public RouterFunction<ServerResponse> aegisControlPlaneRoutes() {
        return RouterFunctions.route()
                .GET("/admin/status", this::clusterStatus)
                .GET("/admin/telemetry/recent", req -> ServerResponse.ok().bodyValue(telemetryBus.snapshot()))
                .GET("/admin/telemetry/stream", this::telemetrySseStream)
                .GET("/admin/rules", req -> ServerResponse.ok().bodyValue(ruleStore.getAllRules()))
                .GET("/admin/rules/{ruleId}", this::fetchRule)
                .POST("/admin/rules", this::upsertRule)
                .PUT("/admin/rules/{ruleId}", this::replaceRule)
                .DELETE("/admin/rules/{ruleId}", this::removeRule)
                .build();
    }

    private Mono<ServerResponse> telemetrySseStream(ServerRequest req) {
        Flux<ServerSentEvent<TrafficEvent>> trafficFrames = telemetryBus.stream()
                .map(ev -> ServerSentEvent.<TrafficEvent>builder()
                        .id(ev.id())
                        .event("traffic")
                        .data(ev)
                        .build());

        Flux<ServerSentEvent<TrafficEvent>> keepAliveFrames = Flux.interval(Duration.ofSeconds(15))
                .map(tick -> ServerSentEvent.<TrafficEvent>builder()
                        .comment("keep-alive")
                        .build());

        return ServerResponse.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(BodyInserters.fromServerSentEvents(Flux.merge(trafficFrames, keepAliveFrames)));
    }

    private Mono<ServerResponse> clusterStatus(ServerRequest req) {
        return ServerResponse.ok().bodyValue(Map.of(
                "instanceId", gatewayNodeId,
                "redisCircuitBreaker", resilientLimiter.getCircuitBreakerState().name(),
                "activeRuleCount", ruleStore.getAllRules().size(),
                "checkedAt", Instant.now().toString()
        ));
    }

    private Mono<ServerResponse> fetchRule(ServerRequest req) {
        return ruleStore.getRule(req.pathVariable("ruleId"))
                .map(rule -> ServerResponse.ok().bodyValue(rule))
                .orElseGet(() -> ServerResponse.notFound().build());
    }

    private Mono<ServerResponse> upsertRule(ServerRequest req) {
        return req.bodyToMono(RateLimitRule.class)
                .flatMap(this::validateAndPersist);
    }

    private Mono<ServerResponse> replaceRule(ServerRequest req) {
        String targetId = req.pathVariable("ruleId");
        return req.bodyToMono(RateLimitRule.class)
                .map(body -> new RateLimitRule(
                        targetId,
                        body.name(),
                        body.pathPattern(),
                        body.httpMethod(),
                        body.scope(),
                        body.algorithm(),
                        body.limit(),
                        body.windowSeconds(),
                        body.failureMode(),
                        body.enabled(),
                        body.priority()
                ))
                .flatMap(this::validateAndPersist);
    }

    private Mono<ServerResponse> removeRule(ServerRequest req) {
        return ruleStore.deleteRule(req.pathVariable("ruleId"))
                .flatMap(deleted -> Boolean.TRUE.equals(deleted)
                        ? ServerResponse.noContent().build()
                        : ServerResponse.notFound().build());
    }

    private Mono<ServerResponse> validateAndPersist(RateLimitRule candidate) {
        if (!StringUtils.hasText(candidate.pathPattern()) || candidate.limit() <= 0 || candidate.windowSeconds() <= 0) {
            return ServerResponse.badRequest().bodyValue(Map.of(
                    "error", "Invalid rule parameters: pathPattern required, limit and windowSeconds must be > 0"
            ));
        }
        return ruleStore.saveRule(candidate)
                .flatMap(saved -> ServerResponse.status(HttpStatus.OK).bodyValue(saved));
    }
}
