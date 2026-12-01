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
public class TokenBucketStrategy implements RateLimitStrategy {

    private final ReactiveStringRedisTemplate redisTemplate;
    @SuppressWarnings("rawtypes")
    private final DefaultRedisScript<List> tokenBucketScript;

    public TokenBucketStrategy(
            ReactiveStringRedisTemplate redisTemplate,
            @Qualifier("tokenBucketScript") @SuppressWarnings("rawtypes") DefaultRedisScript<List> tokenBucketScript) {
        this.redisTemplate = redisTemplate;
        this.tokenBucketScript = tokenBucketScript;
    }

    @Override
    public RateLimitAlgorithm getAlgorithm() {
        return RateLimitAlgorithm.TOKEN_BUCKET;
    }

    @Override
    public Mono<RateLimitDecision> evaluate(RateLimitRule rule, String subjectKey) {
        String redisKey = "aegis:rl:tb:" + rule.id() + ":" + subjectKey;
        double refillRatePerMs = (double) rule.limit() / (rule.windowSeconds() * 1000.0);
        long ttlSeconds = Math.max(rule.windowSeconds() * 2, 60L);

        List<String> keys = List.of(redisKey);
        List<String> args = List.of(
                String.valueOf(rule.limit()),
                String.valueOf(refillRatePerMs),
                "1",
                String.valueOf(ttlSeconds)
        );

        return redisTemplate.execute(tokenBucketScript, keys, args)
                .next()
                .map(result -> toDecision(result, rule, redisKey));
    }

    private RateLimitDecision toDecision(List<?> result, RateLimitRule rule, String redisKey) {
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
                redisKey
        );
    }
}
