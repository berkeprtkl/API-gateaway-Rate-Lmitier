export type RateLimitAlgorithm = 'TOKEN_BUCKET' | 'SLIDING_WINDOW';

export type RateLimitScope =
  | 'IP'
  | 'USER'
  | 'ENDPOINT'
  | 'IP_AND_ENDPOINT'
  | 'USER_AND_ENDPOINT';

export type FailureMode = 'FAIL_OPEN' | 'FAIL_CLOSED';

export interface RateLimitRule {
  id: string;
  name: string;
  pathPattern: string;
  httpMethod: string;
  scope: RateLimitScope;
  algorithm: RateLimitAlgorithm;
  limit: number;
  windowSeconds: number;
  failureMode: FailureMode;
  enabled: boolean;
  priority: number;
}

export interface TrafficEvent {
  id: string;
  timestamp: string;
  instanceId: string;
  method: string;
  path: string;
  subjectKey: string;
  ruleId: string;
  algorithm: RateLimitAlgorithm;
  allowed: boolean;
  statusCode: number;
  remaining: number;
  limit: number;
  fallbackTriggered: boolean;
  fallbackMode: FailureMode | null;
  latencyMs: number;
}

export interface ClusterStatus {
  instanceId: string;
  redisCircuitBreaker: 'CLOSED' | 'OPEN' | 'HALF_OPEN' | string;
  activeRuleCount: number;
  checkedAt: string;
}

export interface TelemetrySnapshot {
  totalRequests: number;
  allowedRequests: number;
  blockedRequests: number;
  fallbackRequests: number;
  recentEvents: TrafficEvent[];
}

export interface ChartPoint {
  timeLabel: string;
  allowed: number;
  blocked: number;
}
