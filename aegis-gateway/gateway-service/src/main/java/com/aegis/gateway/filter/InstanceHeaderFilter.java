package com.aegis.gateway.filter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Stamps every proxied response with the handling gateway instance ID
 * so we can verify load balancing across multiple distributed instances.
 */
@Component
public class InstanceHeaderFilter implements GlobalFilter, Ordered {

    private final String instanceId;

    public InstanceHeaderFilter(@Value("${aegis.instance-id:gateway-local}") String instanceId) {
        this.instanceId = instanceId;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        exchange.getResponse().getHeaders().set("X-Gateway-Instance", instanceId);
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
