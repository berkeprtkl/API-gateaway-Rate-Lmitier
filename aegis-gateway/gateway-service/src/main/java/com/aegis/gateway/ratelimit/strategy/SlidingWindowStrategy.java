package com.aegis.gateway.ratelimit.strategy;

import com.aegis.gateway.ratelimit.model.RateLimitAlgorithm;
import com.aegis.gateway.ratelimit.model.RateLimitDecision;
import com.aegis.gateway.ratelimit.model.RateLimitRule;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class SlidingWindowStrategy implements RateLimitStrategy {

    private final ReactiveStringRedisTemplate redisTemplate;
    @SuppressWarnings("rawtypes")
    private final DefaultRedisScript<List> slidingWindowScript;

    public SlidingWindowStrategy(
            ReactiveStringRedisTemplate redisTemplate,
            @Qualifier("slidingWindowScript") @SuppressWarnings("rawtypes") DefaultRedisScript<List> slidingWindowScript) {
        this.redisTemplate = redisTemplate;
        this.slidingWindowScript = slidingWindowScript;
    }

    @Override
    public RateLimitAlgorithm getAlgorithm() {
        return RateLimitAlgorithm.SLIDING_WINDOW;
    }

    @Override
    public Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey) {
        String baseKey = "aegis:rl:sw:" + rule.id() + ":" + subjectKey;
        long windowMs = rule.windowSeconds() * 1000L;

        List<String> keys = List.of(baseKey);
        List<String> args = List.of(
                String.valueOf(rule.limit()),
                String.valueOf(windowMs)
        );

        return redisTemplate.execute(slidingWindowScript, keys, args)
                .next()
                .map(result -> toDecision(result, rule, baseKey));
    }

    private RateLimitDecision toDecision(List<?> result, RateLimitRule rule, String baseKey) {
        boolean allowed = ((Number) result.get(0)).longValue() == 1L;
        long remaining = ((Number) result.get(1)).longValue();
        long resetEpoch = ((Number) result.get(2)).longValue();
        long retryAfter = ((Number) result.get(3)).longValue();

        return new RateLimitDecision(
                allowed,
                rule.limit(),
                remaining,
                resetEpoch,
                retryAfter,
                rule.id(),
                getAlgorithm(),
                baseKey
        );
    }
}
