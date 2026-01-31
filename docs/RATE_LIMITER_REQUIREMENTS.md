# Rate Limiter — Requirements & Design Draft

A research-backed requirements document for a production-grade rate limiter. Sources: IETF draft (RateLimit headers), system design guides, GitHub/Stripe implementations, and industry best practices (2024–2025).

---

## 1. Goals & Scope

- **Purpose**: Control request frequency to ensure fairness, prevent abuse, and keep infrastructure stable under load.
- **Out of scope**: Authorization, SLA guarantees, or mandating a specific throttling algorithm.
- **Placement**: Enforce at API gateway / reverse proxy / middleware (server-side); not client-only.

---

## 2. Functional Requirements

### 2.1 Core Behavior

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-1 | **Enforce request quota** per configurable key: IP, user ID, API key, tenant, service, or endpoint. | Must |
| FR-2 | **Support multiple policies** per key (e.g. 10 req/s + 100 req/min + 1000 req/hr). | Must |
| FR-3 | **Configurable thresholds** without code changes (e.g. config/DB/dynamic). | Must |
| FR-4 | **Return clear rejection**: HTTP **429 Too Many Requests** when limit exceeded. | Must |
| FR-5 | **Distributed consistency**: Same limit enforced across all servers/regions for a given key. | Must |
| FR-6 | **Usage visibility**: Expose remaining quota, limit, and reset time to clients (headers/body). | Should |
| FR-7 | **Different limits per API/endpoint** (e.g. stricter for auth, higher for read-only). | Should |
| FR-8 | **Optional quotas** by unit: requests, content-bytes, concurrent-requests (IETF draft). | Could |

### 2.2 Response Contract

- **On allow**: Process request; optionally add rate-limit headers to response.
- **On deny**: Respond with **429**, include **Retry-After** (seconds or HTTP-date), and optional **RateLimit** / **X-RateLimit-\*** headers and/or **application/problem+json** body.

### 2.3 Standard Headers (IETF & Common Practice)

- **RateLimit-Policy** (draft): Advertise quota policy, e.g. `"default";q=100;w=60` (100 units, 60s window).
- **RateLimit** (draft): Current state, e.g. `"default";r=50;t=30` (remaining=50, reset in 30s). Use **delay-seconds** for reset to avoid clock skew and thundering herd.
- **Retry-After**: When to retry (seconds or date). If both Retry-After and RateLimit `t` exist, Retry-After should not suggest a time earlier than reset.
- **Legacy / compatibility**: Support **X-RateLimit-Limit**, **X-RateLimit-Remaining**, **X-RateLimit-Reset** where needed.

### 2.4 Problem Types (RFC 9457 / IETF draft)

For 429/503 responses, support **application/problem+json** with:

- **quota-exceeded**: Client exceeded one or more quota policies (`violated-policies` array).
- **temporary-reduced-capacity**: Server temporarily lowered capacity (e.g. 503 + violated-policies).
- **abnormal-usage-detected**: Suspicious pattern (429 + violated-policies).

---

## 3. Non-Functional Requirements

| ID | Requirement | Target / Notes |
|----|-------------|----------------|
| NFR-1 | **Low latency** | Rate limit check adds only a few ms (e.g. &lt; 5 ms p99). |
| NFR-2 | **High availability** | Rate limiter must not be a single point of failure; fail-open or fail-closed by policy. |
| NFR-3 | **Scalability** | Support millions of distinct keys and high request throughput (horizontal scaling). |
| NFR-4 | **Fault tolerance** | Backend (e.g. Redis) failure must not bring down the whole service; define fail-open vs fail-closed. |
| NFR-5 | **Accuracy** | In distributed setup, counters/state must be consistent (atomic ops, no double-count or under-count). |
| NFR-6 | **Memory/storage** | Bounded growth; TTL/expiry on all stored keys; no unbounded logs per key unless required by algorithm. |

---

## 4. Algorithms — Comparison & Choice

| Algorithm | Accuracy | Memory | Burst handling | Complexity | Use case |
|-----------|----------|--------|----------------|------------|----------|
| **Fixed window** | Low (boundary 2× burst) | Lowest | Poor | Low | Simple APIs (GitHub, Twitter, Slack style). |
| **Sliding window log** | High | High (per-request timestamps) | Good | Medium | When exactness matters, lower RPS. |
| **Sliding window counter** | Medium–high | Medium | Good | Medium | Balance of accuracy and cost. |
| **Token bucket** | Medium | Low | Excellent (controlled burst) | Medium | APIs that allow short bursts. |
| **Leaky bucket** | Medium | Medium | Smooths (no burst) | Medium | Strictly smooth throughput. |

**Recommendations:**

- **Default**: Token bucket or sliding window counter for most APIs (burst + reasonable accuracy).
- **Strict smoothing**: Leaky bucket.
- **Maximum accuracy**: Sliding window log (accept higher memory/cost).
- **Simplicity**: Fixed window only if boundary burst is acceptable; consider layering with a short-window limit (e.g. 2 req/s + 100 req/min) to cap bursts.

**Edge cases to handle:**

- **Boundary burst (fixed window)**: At window boundary, 2× limit in a short time. Mitigate with multi-tier limits or sliding/token-bucket.
- **Thundering herd**: Many clients retry at same reset time. Use **delay-seconds** (not only timestamp) for reset and add **jitter** in Retry-After / client guidance.
- **Redis replica lag**: Replicas may not expire keys at the same time as primary; do not rely solely on TTL for “reset at” (see GitHub post). Prefer storing explicit “reset at” in app/DB and using it for response headers; use TTL for cleanup only.

---

## 5. Data Store & Distributed Design

### 5.1 Storage Options

- **In-memory (single node)**: Fast, simple; limits are not shared across instances.
- **Redis (recommended for distributed)**: Atomic ops (INCR, EXPIRE), Lua for compound atomic logic, TTL for cleanup, replication/sharding. Prefer over Memcached (eviction can drop active rate-limit keys).
- **Other**: SQL/NoSQL possible for audit/quota; usually not the primary path for per-request checks due to latency.

### 5.2 Consistency & Concurrency

- **Atomic updates**: Use Redis single commands or **Lua scripts** so that “read–check–increment–expire” is one atomic operation. Prevents over-limit leaks under concurrency.
- **Reset time**: Store “reset at” (or equivalent) in the store and use it for headers; do not derive reset only from TTL in application code (avoids “wobble” and replica vs primary expiry bugs).
- **Single round-trip for reject**: For a request that will be rejected, use the result of the same atomic op for both “allowed?” and “X-RateLimit-*” headers. Avoid a second read that might see a newly expired window and show inconsistent remaining count (GitHub lesson).

### 5.3 Sharding & Scaling

- **Partitioning**: By key (e.g. hash(user_id) or hash(api_key)) so each key maps to one shard.
- **Sharding strategy**: Client-side sharding across Redis clusters; consistent hashing to minimize rebalancing.
- **Read scaling**: Primary for writes; replicas for reads if needed, with awareness that replica expiry can lag—prefer using stored “reset at” and treating replica data as possibly stale for expiry decisions.

### 5.4 TTL & Cleanup

- Set TTL on every key (e.g. window length + buffer) so storage does not grow unbounded.
- Prefer **expireat(next_reset + 1)** so cleanup happens after the logical window ends; reduces impact of clock skew.

---

## 6. Fault Tolerance & Resilience

| Scenario | Policy | Notes |
|----------|--------|-------|
| **Rate limiter backend down** | **Fail-open** (allow) for most APIs; **fail-closed** (reject) for sensitive paths (e.g. login). | Configurable per endpoint or policy. |
| **Backend slow/timeout** | Time-bounded call; on timeout, apply same fail-open/fail-closed policy. | Avoid blocking indefinitely. |
| **Redis primary failover** | Use replication + Sentinel (or similar); accept brief inconsistency during failover. | Document expected behavior. |
| **Graceful degradation** | Optional: fall back to local (per-instance) limit when global store unavailable. | Reduces impact of total loss of limit. |

- **Retries**: Exponential backoff when calling store; circuit breaker to avoid cascading failure.
- **Feature flags**: Ability to roll out new backend or algorithm gradually (e.g. % traffic) and roll back without deploy.

---

## 7. Security & Privacy

- **Information disclosure**: Do not expose internal capacity or limits that could help an attacker saturate the system. Cap or obscure very large remaining/reset values if needed.
- **Partition keys**: Avoid putting sensitive PII in partition keys if they are sent to clients; document how keys are derived.
- **Error responses**: 401/403 may or may not consume quota; document. If they do, attackers could probe other users’ usage; consider excluding auth failures from quota or using separate limits.
- **DoS**: Rate limit hints (e.g. Retry-After) should not encourage synchronized retries; use jitter. Clients should cap retry delay and request rate based on own policy.

---

## 8. Observability & Operations

### 8.1 Metrics

- Allowed requests (per key dimension optional, sampled).
- Rejected requests (429) (per policy/endpoint/key).
- Latency of rate-limit check (p50, p99).
- Backend (e.g. Redis) errors, timeouts, circuit state.
- Current number of active keys/windows (if available).

### 8.2 Logging & Auditing

- Log rejected requests (key, policy, endpoint, timestamp) for abuse analysis and support.
- Optional: audit trail for compliance; consider retention and PII.

### 8.3 Alerts

- Backend unavailable or error rate above threshold.
- Rejection rate spike (possible attack or misconfiguration).
- Latency degradation of rate-limit path.

### 8.4 Configuration

- Limits and policies configurable without app restart (e.g. config server, DB, feature store).
- Ability to tune per endpoint, per user tier, or per tenant.

---

## 9. Advanced Features (Optional)

- **Dynamic limits**: Different limits by user tier (free vs premium), tenant, or region.
- **Endpoint-specific policies**: Stricter for auth/password-reset, looser for read-only.
- **Quota by unit**: requests, content-bytes, concurrent-requests (IETF).
- **Concurrency limits**: Max concurrent requests per key (e.g. semaphore style).
- **Geo or contextual rules**: Stricter limits by region or for sensitive operations.
- **Multiple time windows**: e.g. 10/s, 100/min, 10k/day in one policy set.

---

## 10. Implementation Notes (Spring Boot / Java)

- **Placement**: Servlet filter or Spring MVC/WebFlux interceptor before controller; or API gateway (e.g. Spring Cloud Gateway) before proxying.
- **Key extraction**: From `HttpServletRequest`: API key header, user principal, IP, or combination; pluggable `KeyResolver`.
- **Storage abstraction**: Interface (e.g. `RateLimitStore`) with implementations: in-memory, Redis (with Lua), or other backends.
- **Response**: On 429, set status, `Retry-After`, `RateLimit` / `X-RateLimit-*`, and optionally `Content-Type: application/problem+json` body.
- **Testing**: Unit tests with in-memory store; integration tests with embedded or testcontainers Redis; chaos tests for timeout/fail-open/fail-closed.

---

## 11. References

- IETF draft: [RateLimit header fields for HTTP](https://datatracker.ietf.org/doc/html/draft-ietf-httpapi-ratelimit-headers) (RateLimit-Policy, RateLimit, problem types).
- RFC 6585: 429 Too Many Requests; RFC 9110: Retry-After.
- RFC 9457: Problem Details for HTTP APIs.
- [System Design Handbook — Design a Rate Limiter](https://www.systemdesignhandbook.com/guides/design-a-rate-limiter/).
- [GitHub: How we scaled the GitHub API with a sharded, replicated rate limiter in Redis](https://github.blog/engineering/infrastructure/how-we-scaled-github-api-sharded-replicated-rate-limiter-redis/).
- Stripe: “Scaling your API with Rate Limiters”; Redis rate limiter patterns.

---

## 12. Summary Checklist

- [ ] Functional: quota per key, multiple policies, 429 + Retry-After, distributed consistency, optional usage headers.
- [ ] Non-functional: low latency, HA, scalable, fault-tolerant, accurate, bounded storage.
- [ ] Algorithm chosen and edge cases (boundary burst, thundering herd, replica lag) addressed.
- [ ] Store: Redis + Lua (or equivalent) for atomicity; “reset at” in app/store; TTL for cleanup.
- [ ] Fault tolerance: fail-open/fail-closed defined; timeouts, circuit breaker, optional fallback.
- [ ] Security/privacy: no sensitive data in client-visible keys; jitter on Retry-After; document quota consumption for errors.
- [ ] Observability: metrics, logging, alerts, configurable limits.
- [ ] HTTP: 429, Retry-After, RateLimit/RateLimit-Policy or X-RateLimit-*, optional problem+json.

This document is the **single source of truth** for the rate limiter’s “best of best” requirements and can be refined per product priorities (e.g. strictness vs. simplicity, multi-region, or compliance needs).
