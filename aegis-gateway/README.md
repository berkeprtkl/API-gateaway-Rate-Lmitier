# Aegis Gateway — Distributed API Gateway & Rate Limiter

Aegis Gateway is a production-inspired **Distributed API Gateway and Rate Limiter** engineered to enforce accurate, race-condition-free traffic quotas across multiple horizontally scaled gateway instances. It pairs a non-blocking **Spring Cloud Gateway (WebFlux)** data plane and **Redis Lua** atomic state engine with a real-time **React + TypeScript** Control Plane Dashboard supporting live SSE telemetry, hot-reloaded rules, Light/Dark themes, and English/Turkish (`EN`/`TR`) localization.

---

## 1. Objectives & Core Engineering Challenges Solved

Local in-memory rate limiters break as soon as an API scales beyond a single server: two instances maintaining isolated counters inadvertently allow $N \times \text{limit}$ traffic. Naive shared-counter implementations (`GET` → compare → `INCR`) introduce **Time-of-Check to Time-of-Use (TOCTOU) race conditions** under high concurrency and suffer from **clock skew** across container hosts.

Aegis Gateway addresses four distributed systems challenges end-to-end:
1. **Cluster-Wide Atomic Concurrency:** Executes read-compute-write quota checks inside single-threaded **Redis Lua scripts**, guaranteeing zero overshoot even under simultaneous bursts across multiple gateway replicas.
2. **Clock-Skew Immunity:** Relies exclusively on Redis server time (`redis.call('TIME')`) inside Lua rather than JVM wall clocks.
3. **Zero-Downtime Rule Synchronization:** Persists policies in a Redis Hash (`aegis:rules`) while serving hot-path lookups from a lock-free local `ConcurrentHashMap`, kept in sync across all gateway nodes via **Redis Pub/Sub** (`aegis:rules:updates`).
4. **Hybrid Fault Tolerance:** Combines an aggressive timeout (`150ms`), a **Resilience4j Circuit Breaker**, and per-rule **`FAIL_OPEN` / `FAIL_CLOSED`** policies so Redis outages neither hang threads nor blindly take down non-critical endpoints.

---

## 2. System Architecture

```mermaid
flowchart LR
    Client["Clients / Load Tests"] --> LB["Nginx Load Balancer :8080"]
    LB --> GW1["Gateway #1 (WebFlux)"]
    LB --> GW2["Gateway #2 (WebFlux)"]
    GW1 <-->|"Atomic Lua + Pub/Sub"| Redis[("Redis 7 :6379")]
    GW2 <-->|"Atomic Lua + Pub/Sub"| Redis
    GW1 -->|"Allowed Requests"| Upstream["Mock Upstream :9000"]
    GW2 -->|"Allowed Requests"| Upstream
    Admin["Admin Dashboard :5173"] -->|"REST CRUD + SSE Stream"| LB
```

- **Nginx Load Balancer (`:8080`):** Distributes incoming API and Control Plane traffic round-robin across `gateway-1` and `gateway-2` with SSE-friendly unbuffered proxying.
- **API Gateway Cluster (`gateway-service`):** Evaluates scoped rules (`IP`, `USER`, `ENDPOINT`, `IP_AND_ENDPOINT`, `USER_AND_ENDPOINT`), stamps standard `X-RateLimit-*` headers, routes valid requests, and broadcasts telemetry events.
- **Redis (`:6379`):** Acts as both the atomic rate-limit state store and the cluster-wide event bus for rule updates and live telemetry fan-out.
- **Mock Upstream Service (`:9000`):** Target microservice exposing `/api/products`, `/api/payments`, `/api/auth/login`, and `/api/health`.
- **Admin Dashboard (`:5173`):** Real-time observability UI with live area charts, request logs, one-click burst simulator, hot-reload rule CRUD, Light/Dark mode, and `EN`/`TR` language switching.

---

## 3. Technology Stack & Architectural Rationale

| Layer | Technology | Why We Chose It |
| :--- | :--- | :--- |
| **API Gateway** | Java 21, Spring Boot 3.4, Spring Cloud Gateway (Reactive WebFlux / Netty) | Non-blocking event-loop I/O handles massive concurrent connections with minimal thread overhead compared to blocking Servlet filters. |
| **Redis Client** | Spring Data Redis Reactive (**Lettuce**) | Netty-native non-blocking connection multiplexing, built-in `EVALSHA` Lua script caching, and reactive Pub/Sub listeners. |
| **Resilience** | Resilience4j (`CircuitBreaker` + Reactor Operator) | Trips open when Redis fails (`>=50%` failure rate), preventing cascading latency spikes and routing directly to fallback logic. |
| **Live Telemetry** | Server-Sent Events (**SSE** `text/event-stream`) + Redis Pub/Sub | Lightweight unidirectional HTTP streaming with native browser `EventSource` auto-reconnect; Redis Pub/Sub aggregates events from *all* gateway nodes, falling back to local memory sinks during Redis outages. |
| **Admin UI** | React 19, TypeScript, Vite 6, Tailwind CSS v4, Recharts, Lucide | Type-safe SPA with instant Light/Dark theme switching, `EN`/`TR` i18n, and responsive real-time time-series visualizations. |
| **Infrastructure** | Docker Compose, Nginx 1.27 Alpine, Eclipse Temurin 21 | Reproducible multi-instance cluster on any developer machine. |

---

## 4. Rate-Limiting Algorithms & Fault-Tolerance Policies

Implemented via the **Strategy Pattern** (`RateLimitStrategy` + `RateLimitStrategyRegistry`), selectable per rule at runtime:

- **Token Bucket (`token_bucket.lua`):** Replenishes tokens continuously at $\text{limit} / \text{windowSeconds}$ up to bucket capacity. Ideal for user-facing endpoints (`/api/products`) that benefit from short burst tolerance while enforcing steady average throughput.
- **Sliding Window Counter (`sliding_window.lua`):** Computes a weighted count across the previous and current fixed windows in $O(1)$ memory, eliminating the $2\times$ boundary-burst vulnerability of naive fixed windows. Ideal for strict security/financial quotas (`/api/auth/login`, `/api/payments`).

### Hybrid Redis Outage Handling
- **`FAIL_OPEN` (Availability First):** Used on catalog/browsing endpoints (`/api/products`). If Redis is down or the Circuit Breaker is `OPEN`, requests pass through with `X-RateLimit-Fallback: FAIL_OPEN` to protect customer experience.
- **`FAIL_CLOSED` (Security & Cost First):** Used on `/api/payments` and `/api/auth/**`. When Redis is unreachable, requests are rejected immediately with **`HTTP 503 Service Unavailable`**, `Retry-After`, and `X-RateLimit-Fallback: FAIL_CLOSED`.

---

## 5. HTTP Standards & Response Headers

Every evaluated API response includes transparent quota metadata:
- `X-RateLimit-Limit`: Maximum allowed requests/tokens in the active policy.
- `X-RateLimit-Remaining`: Remaining quota for the caller's resolved subject key.
- `X-RateLimit-Reset`: Unix epoch timestamp (seconds) when the quota resets/refills.
- `X-RateLimit-Policy`: Applied algorithm and rule ID (e.g., `TOKEN_BUCKET; rule=rule-products`).
- `X-Gateway-Instance`: Identifier of the gateway replica (`gateway-1` or `gateway-2`) that served the call.
- `Retry-After`: Seconds to wait before retrying (included on `HTTP 429 Too Many Requests` and `HTTP 503 Service Unavailable`).

---

## 6. Project Structure

```text
aegis-gateway/
├── docker-compose.yml              # Orchestrates Redis, Mock Upstream, 2x Gateways & Nginx LB
├── infra/nginx/nginx.conf          # Round-robin upstream & SSE proxy configuration
├── gateway-service/                # Reactive API Gateway, Lua scripts, Pub/Sub & Resilience4j
├── mock-upstream/                  # Target backend API (/api/products, /api/payments, /api/auth)
├── admin-dashboard/                # React + TypeScript + Tailwind v4 Control Plane (EN/TR, Light/Dark)
└── load-tests/                     # Automated concurrency proof (.mjs) & Redis chaos test (.ps1)
```

---

## 7. Quick Start & Verification

### 1. Launch the Distributed Cluster
Ensure Docker Desktop is running, then from `aegis-gateway/`:
```bash
docker compose up --build -d
curl -i http://localhost:8080/api/products
```

### 2. Start the Admin Dashboard
```bash
cd admin-dashboard
npm install
npm run dev
```
Open `http://localhost:5173` to monitor live SSE traffic, switch between **Light/Dark** themes and **TR/EN** languages, edit rules on the fly, or fire 15-request concurrent bursts from the built-in simulator.

### 3. Run Unit, Concurrency & Chaos Tests
```bash
# Run offline unit & 100-thread Virtual Thread multi-instance concurrency tests
mvn -f gateway-service/pom.xml test

# Verify 50-request parallel burst across live Docker cluster (Zero Race Condition)
node load-tests/verify-distributed-cluster.mjs

# Simulate live Redis outage to verify FAIL_OPEN (200) vs FAIL_CLOSED (503) & auto-recovery
powershell -ExecutionPolicy Bypass -File load-tests/chaos-redis-outage.ps1
```
