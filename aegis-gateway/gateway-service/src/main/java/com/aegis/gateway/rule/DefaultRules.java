package com.aegis.gateway.rule;

import com.aegis.gateway.ratelimit.model.FailureMode;
import com.aegis.gateway.ratelimit.model.RateLimitAlgorithm;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import com.aegis.gateway.ratelimit.model.RateLimitScope;

import java.util.List;

public final class DefaultRules {

    private DefaultRules() {
    }

    public static List<RateLimitRule> starterRules() {
        return List.of(
                new RateLimitRule(
                        "rule-auth-login",
                        "Auth Brute-Force Protection",
                        "/api/auth/**",
                        "POST",
                        RateLimitScope.IP_AND_ENDPOINT,
                        RateLimitAlgorithm.SLIDING_WINDOW,
                        5,
                        60,
                        FailureMode.FAIL_CLOSED,
                        true,
                        10
                ),
                new RateLimitRule(
                        "rule-payments",
                        "Payments Strict Quota",
                        "/api/payments/**",
                        "*",
                        RateLimitScope.USER_AND_ENDPOINT,
                        RateLimitAlgorithm.SLIDING_WINDOW,
                        10,
                        60,
                        FailureMode.FAIL_CLOSED,
                        true,
                        20
                ),
                new RateLimitRule(
                        "rule-products",
                        "Products Burst-Friendly Limit",
                        "/api/products/**",
                        "GET",
                        RateLimitScope.IP_AND_ENDPOINT,
                        RateLimitAlgorithm.TOKEN_BUCKET,
                        20,
                        60,
                        FailureMode.FAIL_OPEN,
                        true,
                        30
                ),
                new RateLimitRule(
                        "rule-api-default",
                        "Default API Catch-All",
                        "/api/**",
                        "*",
                        RateLimitScope.IP,
                        RateLimitAlgorithm.TOKEN_BUCKET,
                        50,
                        60,
                        FailureMode.FAIL_OPEN,
                        true,
                        100
                )
        );
    }
}
