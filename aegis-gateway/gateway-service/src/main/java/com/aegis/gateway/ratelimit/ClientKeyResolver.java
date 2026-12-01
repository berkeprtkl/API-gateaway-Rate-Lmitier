package com.aegis.gateway.ratelimit;

import com.aegis.gateway.ratelimit.model.RateLimitScope;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;

import java.net.InetSocketAddress;

/**
 * Resolves the rate-limit subject identifier from the incoming request
 * based on the rule's configured scope (IP, User, Endpoint, or combinations).
 */
@Component
public class ClientKeyResolver {

    public String resolveKey(ServerWebExchange exchange, RateLimitScope scope) {
        String ip = extractClientIp(exchange);
        String user = extractUserId(exchange, ip);
        String endpoint = exchange.getRequest().getMethod().name() + ":" + exchange.getRequest().getPath().value();

        return switch (scope) {
            case IP -> "ip:" + ip;
            case USER -> "user:" + user;
            case ENDPOINT -> "ep:" + endpoint;
            case IP_AND_ENDPOINT -> "ip:" + ip + ":ep:" + endpoint;
            case USER_AND_ENDPOINT -> "user:" + user + ":ep:" + endpoint;
        };
    }

    public String extractClientIp(ServerWebExchange exchange) {
        HttpHeaders headers = exchange.getRequest().getHeaders();

        String forwardedFor = headers.getFirst("X-Forwarded-For");
        if (StringUtils.hasText(forwardedFor)) {
            return forwardedFor.split(",")[0].trim();
        }

        String realIp = headers.getFirst("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }

        InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
        if (remoteAddress != null && remoteAddress.getAddress() != null) {
            return remoteAddress.getAddress().getHostAddress();
        }
        return "unknown";
    }

    public String extractUserId(ServerWebExchange exchange, String fallbackIp) {
        HttpHeaders headers = exchange.getRequest().getHeaders();
        String userId = headers.getFirst("X-User-Id");
        if (StringUtils.hasText(userId)) {
            return userId.trim();
        }
        String apiKey = headers.getFirst("X-API-Key");
        if (StringUtils.hasText(apiKey)) {
            return apiKey.trim();
        }
        return "anon-" + fallbackIp;
    }
}
