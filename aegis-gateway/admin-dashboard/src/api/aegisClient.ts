import type {
  ClusterStatus,
  RateLimitRule,
  TelemetrySnapshot,
} from '../types/aegis';

export async function fetchClusterStatus(): Promise<ClusterStatus> {
  const res = await fetch('/admin/status');
  if (!res.ok) throw new Error(`Status check failed: ${res.status}`);
  return res.json();
}

export async function fetchRules(): Promise<RateLimitRule[]> {
  const res = await fetch('/admin/rules');
  if (!res.ok) throw new Error(`Failed to fetch rules: ${res.status}`);
  return res.json();
}

export async function saveRule(
  rule: Omit<RateLimitRule, 'id'> & { id?: string }
): Promise<RateLimitRule> {
  const isUpdate = Boolean(rule.id);
  const url = isUpdate ? `/admin/rules/${encodeURIComponent(rule.id!)}` : '/admin/rules';
  const method = isUpdate ? 'PUT' : 'POST';

  const res = await fetch(url, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(rule),
  });
  if (!res.ok) {
    const errBody = await res.json().catch(() => ({}));
    throw new Error(errBody.error || `Rule save failed (${res.status})`);
  }
  return res.json();
}

export async function removeRule(ruleId: string): Promise<void> {
  const res = await fetch(`/admin/rules/${encodeURIComponent(ruleId)}`, {
    method: 'DELETE',
  });
  if (!res.ok && res.status !== 204) {
    throw new Error(`Rule delete failed (${res.status})`);
  }
}

export async function fetchTelemetrySnapshot(): Promise<TelemetrySnapshot> {
  const res = await fetch('/admin/telemetry/recent');
  if (!res.ok) throw new Error(`Telemetry snapshot failed: ${res.status}`);
  return res.json();
}

export interface BurstResult {
  total: number;
  okCount: number;
  rateLimitedCount: number;
  unavailableCount: number;
  instancesSeen: string[];
}

export async function fireTestBurst(
  endpoint: string,
  method: 'GET' | 'POST',
  count: number,
  userId?: string
): Promise<BurstResult> {
  const headers: Record<string, string> = {};
  if (userId && userId.trim()) {
    headers['X-User-Id'] = userId.trim();
  }

  const tasks = Array.from({ length: count }, async () => {
    const res = await fetch(endpoint, { method, headers });
    const inst = res.headers.get('X-Gateway-Instance') || 'unknown';
    return { status: res.status, inst };
  });

  const outcomes = await Promise.all(tasks);
  const instances = new Set<string>();
  let okCount = 0;
  let rateLimitedCount = 0;
  let unavailableCount = 0;

  for (const item of outcomes) {
    if (item.inst !== 'unknown') instances.add(item.inst);
    if (item.status >= 200 && item.status < 300) okCount++;
    else if (item.status === 429) rateLimitedCount++;
    else if (item.status === 503) unavailableCount++;
  }

  return {
    total: count,
    okCount,
    rateLimitedCount,
    unavailableCount,
    instancesSeen: Array.from(instances),
  };
}
