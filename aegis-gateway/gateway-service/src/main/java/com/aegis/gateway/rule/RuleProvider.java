package com.aegis.gateway.rule;

import com.aegis.gateway.ratelimit.model.RateLimitRule;

import java.util.List;
import java.util.Optional;

public interface RuleProvider {

    List<RateLimitRule> getAllRules();

    Optional<RateLimitRule> matchRule(String path, String httpMethod);
}
