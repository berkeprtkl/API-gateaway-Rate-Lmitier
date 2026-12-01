package com.aegis.gateway.ratelimit.model;

public record RateLimitRule(
        String id,
        String name,
        String pathPattern,
        String httpMethod,
        RateLimitScope scope,
        RateLimitAlgorithm algorithm,
        long limit,
        long windowSeconds,
        FailureMode failureMode,
        boolean enabled,
        int priority
) {
}
