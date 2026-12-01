package com.aegis.gateway.ratelimit.model;

public enum RateLimitScope {
    IP,
    USER,
    ENDPOINT,
    IP_AND_ENDPOINT,
    USER_AND_ENDPOINT
}
