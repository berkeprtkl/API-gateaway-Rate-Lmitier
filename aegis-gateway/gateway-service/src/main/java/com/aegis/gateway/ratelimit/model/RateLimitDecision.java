package com.aegis.gateway.ratelimit.model;

public record RateLimitDecision(
        boolean allowed,
        long limit,
        long remaining,
        long resetEpochSeconds,
        long retryAfterSeconds,
        String ruleId,
        RateLimitAlgorithm algorithm,
        String key,
        boolean fallbackTriggered,
        FailureMode fallbackMode
) {
    public RateLimitDecision(
            boolean allowed,
            long limit,
            long remaining,
            long resetEpochSeconds,
            long retryAfterSeconds,
            String ruleId,
            RateLimitAlgorithm algorithm,
            String key) {
        this(allowed, limit, remaining, resetEpochSeconds, retryAfterSeconds, ruleId, algorithm, key, false, null);
    }

    public static RateLimitDecision failOpen(RateLimitRule rule, String key) {
        return new RateLimitDecision(
                true,
                rule.limit(),
                rule.limit(),
                0L,
                0L,
                rule.id(),
                rule.algorithm(),
                key,
                true,
                FailureMode.FAIL_OPEN
        );
    }

    public static RateLimitDecision failClosed(RateLimitRule rule, String key, long retryAfterSeconds) {
        return new RateLimitDecision(
                false,
                rule.limit(),
                0L,
                0L,
                retryAfterSeconds,
                rule.id(),
                rule.algorithm(),
                key,
                true,
                FailureMode.FAIL_CLOSED
        );
    }
}
