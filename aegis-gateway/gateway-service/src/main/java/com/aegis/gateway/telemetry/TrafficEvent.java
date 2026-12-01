package com.aegis.gateway.telemetry;

public record TrafficEvent(
        String id,
        String timestamp,
        String instanceId,
        String method,
        String path,
        String subjectKey,
        String ruleId,
        String algorithm,
        boolean allowed,
        int statusCode,
        long remaining,
        long limit,
        boolean fallbackTriggered,
        String fallbackMode,
        long latencyMs
) {
}
