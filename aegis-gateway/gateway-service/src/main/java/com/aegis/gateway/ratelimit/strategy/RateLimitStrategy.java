package com.aegis.gateway.ratelimit.strategy;

import com.aegis.gateway.ratelimit.model.RateLimitAlgorithm;
import com.aegis.gateway.ratelimit.model.RateLimitDecision;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import reactor.core.publisher.Mono;

public interface RateLimitStrategy {

    RateLimitAlgorithm getAlgorithm();

    Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey);
}
