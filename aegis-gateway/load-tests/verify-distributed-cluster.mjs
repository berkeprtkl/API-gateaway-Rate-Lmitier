#!/usr/bin/env node
/**
 * Phase 5 Distributed Verification Suite:
 * 1. Verifies Round-Robin load balancing across gateway-1 and gateway-2 via Nginx.
 * 2. Hot-reloads a high-priority rule via Control Plane REST API + Redis Pub/Sub.
 * 3. Fires 50 concurrent requests simultaneously across the cluster and proves
 *    EXACTLY 10 succeed (200) and 40 are rate-limited (429) — zero Race Condition.
 */

const BASE_URL = process.env.GATEWAY_URL || 'http://localhost:8080';

async function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function verifyLoadBalancing() {
  console.log('\n[1/3] Checking Nginx Round-Robin Load Balancing across Gateway instances...');
  const seenInstances = new Set();

  for (let i = 0; i < 8; i++) {
    const res = await fetch(`${BASE_URL}/api/health`, {
      headers: { 'X-Forwarded-For': `10.99.0.${i + 1}` },
    });
    const inst = res.headers.get('x-gateway-instance');
    if (inst) seenInstances.add(inst);
  }

  console.log('  -> Instances observed:', Array.from(seenInstances).join(', '));
  if (seenInstances.size < 2) {
    throw new Error(`Expected at least 2 gateway instances behind LB, saw: ${[...seenInstances]}`);
  }
  console.log('  [PASS] Multi-instance load balancing verified.');
}

async function verifyAtomicConcurrency(algorithm) {
  const ruleId = `rule-race-${algorithm.toLowerCase()}`;
  const exactLimit = 10;
  const totalConcurrent = 50;
  const uniqueUser = `concurrent-user-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;

  console.log(`\n[2/3] Testing Atomic Concurrency (${algorithm}): ${totalConcurrent} parallel requests for limit=${exactLimit}...`);

  const createRes = await fetch(`${BASE_URL}/admin/rules`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      id: ruleId,
      name: `Concurrency Proof (${algorithm})`,
      pathPattern: '/api/products',
      httpMethod: 'GET',
      scope: 'USER_AND_ENDPOINT',
      algorithm,
      limit: exactLimit,
      windowSeconds: 60,
      failureMode: 'FAIL_CLOSED',
      enabled: true,
      priority: 1,
    }),
  });

  if (!createRes.ok) {
    throw new Error(`Failed to create test rule: ${createRes.status}`);
  }

  // Allow Redis Pub/Sub sync across gateway-1 and gateway-2
  await sleep(350);

  try {
    const burst = Array.from({ length: totalConcurrent }, () =>
      fetch(`${BASE_URL}/api/products`, {
        method: 'GET',
        headers: { 'X-User-Id': uniqueUser },
      }).then((res) => ({
        status: res.status,
        instance: res.headers.get('x-gateway-instance'),
        remaining: res.headers.get('x-ratelimit-remaining'),
        retryAfter: res.headers.get('retry-after'),
      }))
    );

    const results = await Promise.all(burst);
    const allowed200 = results.filter((r) => r.status === 200);
    const blocked429 = results.filter((r) => r.status === 429);
    const nodesUsed = new Set(results.map((r) => r.instance).filter(Boolean));

    console.log(`  -> Handled across nodes : ${Array.from(nodesUsed).join(', ')}`);
    console.log(`  -> Allowed (HTTP 200)   : ${allowed200.length} (expected: ${exactLimit})`);
    console.log(`  -> Blocked (HTTP 429)   : ${blocked429.length} (expected: ${totalConcurrent - exactLimit})`);
    console.log(`  -> Sample Retry-After   : ${blocked429[0]?.retryAfter}s`);

    if (allowed200.length !== exactLimit || blocked429.length !== totalConcurrent - exactLimit) {
      throw new Error(
        `Race condition or mismatch detected! Expected ${exactLimit} allowed, got ${allowed200.length}`
      );
    }
    console.log(`  [PASS] Zero race condition verified for ${algorithm}!`);
  } finally {
    await fetch(`${BASE_URL}/admin/rules/${ruleId}`, { method: 'DELETE' });
    await sleep(200);
  }
}

async function main() {
  console.log('=== Aegis Gateway Distributed Verification Suite ===');
  await verifyLoadBalancing();
  await verifyAtomicConcurrency('TOKEN_BUCKET');
  await verifyAtomicConcurrency('SLIDING_WINDOW');
  console.log('\n[3/3] ALL DISTRIBUTED CONCURRENCY & PUB/SUB CHECKS PASSED!');
}

main().catch((err) => {
  console.error('\n[FAIL]', err.message);
  process.exit(1);
});
