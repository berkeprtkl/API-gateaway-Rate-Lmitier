package com.aegis.gateway.ratelimit.strategy;

import com.aegis.gateway.ratelimit.model.RateLimitAlgorithm;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class RateLimitStrategyRegistry {

    private final Map<RateLimitAlgorithm, RateLimitStrategy> strategies = new EnumMap<>(RateLimitAlgorithm.class);

    public RateLimitStrategyRegistry(List<RateLimitStrategy> strategyList) {
        for (RateLimitStrategy strategy : strategyList) {
            strategies.put(strategy.getAlgorithm(), strategy);
        }
    }

    public RateLimitStrategy getStrategy(RateLimitAlgorithm algorithm) {
        RateLimitStrategy strategy = strategies.get(algorithm);
        if (strategy == null) {
            throw new IllegalArgumentException("Unsupported rate limit algorithm: " + algorithm);
        }
        return strategy;
    }
}
