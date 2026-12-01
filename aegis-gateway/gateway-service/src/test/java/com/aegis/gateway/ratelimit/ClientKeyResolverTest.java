package com.aegis.gateway.ratelimit;

import com.aegis.gateway.ratelimit.model.RateLimitScope;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import static org.assertj.core.api.Assertions.assertThat;

class ClientKeyResolverTest {

    private final ClientKeyResolver resolver = new ClientKeyResolver();

    @Test
    void extractsFirstIpFromXForwardedForHeader() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/products")
                .header("X-Forwarded-For", "203.0.113.10, 10.0.0.1")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        String key = resolver.resolveKey(exchange, RateLimitScope.IP);

        assertThat(key).isEqualTo("ip:203.0.113.10");
    }

    @Test
    void extractsUserAndEndpointScope() {
        MockServerHttpRequest request = MockServerHttpRequest.post("/api/payments")
                .header("X-User-Id", "user-42")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        String key = resolver.resolveKey(exchange, RateLimitScope.USER_AND_ENDPOINT);

        assertThat(key).isEqualTo("user:user-42:ep:POST:/api/payments");
    }

    @Test
    void fallsBackToApiKeyWhenUserIdMissing() {
        MockServerHttpRequest request = MockServerHttpRequest.get("/api/products")
                .header("X-API-Key", "key-abc")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        String key = resolver.resolveKey(exchange, RateLimitScope.USER);

        assertThat(key).isEqualTo("user:key-abc");
    }
}
