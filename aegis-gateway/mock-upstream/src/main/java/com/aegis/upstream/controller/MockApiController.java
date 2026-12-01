package com.aegis.upstream.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class MockApiController {

    @GetMapping("/products")
    public Mono<Map<String, Object>> getProducts(
            @RequestHeader(value = "X-User-Id", required = false, defaultValue = "anonymous") String userId) {
        return Mono.just(Map.of(
                "service", "mock-upstream",
                "endpoint", "/api/products",
                "userId", userId,
                "timestamp", Instant.now().toString(),
                "items", List.of(
                        Map.of("id", "prod-1", "name", "Distributed Systems Handbook", "price", 49.90),
                        Map.of("id", "prod-2", "name", "Mechanical Keyboard", "price", 129.00)
                )
        ));
    }

    @PostMapping("/payments")
    public Mono<Map<String, Object>> createPayment(
            @RequestHeader(value = "X-User-Id", required = false, defaultValue = "anonymous") String userId) {
        return Mono.just(Map.of(
                "service", "mock-upstream",
                "endpoint", "/api/payments",
                "status", "PROCESSED",
                "userId", userId,
                "timestamp", Instant.now().toString()
        ));
    }

    @GetMapping("/payments")
    public Mono<Map<String, Object>> getPayments(
            @RequestHeader(value = "X-User-Id", required = false, defaultValue = "anonymous") String userId) {
        return Mono.just(Map.of(
                "service", "mock-upstream",
                "endpoint", "/api/payments",
                "userId", userId,
                "timestamp", Instant.now().toString(),
                "transactions", List.of(Map.of("txId", "tx-9001", "amount", 129.00, "currency", "USD"))
        ));
    }

    @PostMapping("/auth/login")
    public Mono<Map<String, Object>> login() {
        return Mono.just(Map.of(
                "service", "mock-upstream",
                "endpoint", "/api/auth/login",
                "authenticated", true,
                "timestamp", Instant.now().toString()
        ));
    }

    @GetMapping("/health")
    public Mono<Map<String, Object>> health() {
        return Mono.just(Map.of(
                "service", "mock-upstream",
                "status", "UP",
                "timestamp", Instant.now().toString()
        ));
    }
}
