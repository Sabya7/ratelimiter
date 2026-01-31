# Rate Limiter — High-Level Design (HLD)

World-class high-level design for a production-grade, distributed rate limiter. Aligns with [RATE_LIMITER_REQUIREMENTS.md](./RATE_LIMITER_REQUIREMENTS.md) and industry best practices (IETF draft, GitHub/Stripe patterns).

---

## 1. Design Goals & Principles

| Goal | Principle |
|------|------------|
| **Correctness** | Single atomic decision per request; no over-limit leaks; consistent across nodes. |
| **Performance** | Sub-5ms p99 added latency; no blocking I/O on hot path beyond one store call. |
| **Resilience** | Rate limiter never brings down the service; fail-open/fail-closed by policy. |
| **Scalability** | Horizontal scaling; millions of distinct keys; sharded store. |
| **Operability** | Observable, configurable, and deployable without restarts. |

---

## 2. System Context

The rate limiter sits at the **edge** between clients and backend services. It does not replace auth or business logic; it only enforces request quotas.

```mermaid
flowchart LR
    subgraph External["External"]
        C[Clients / User Agents]
    end

    subgraph Boundary["Trust Boundary"]
        GW[API Gateway / Reverse Proxy]
        RL[Rate Limiter]
        APP[Backend Services]
    end

    subgraph Data["Data Plane"]
        Redis[(Redis Cluster)]
    end

    C -->|HTTP| GW
    GW --> RL
    RL -->|allow| APP
    RL -->|deny 429| C
    RL <-->|atomic check/update| Redis
    APP --> GW
    GW --> C
```

**Out of scope (for this HLD):** Authentication, authorization, billing, and backend business logic. The rate limiter consumes a **limit key** (e.g. derived from API key, user ID, or IP) and a **policy name**; it does not interpret auth tokens.

---

## 3. Logical Architecture

### 3.1 Component Overview

```mermaid
flowchart TB
    subgraph Request["Request Path"]
        REQ[Incoming Request]
        KRES[Key Resolver]
        POL[Policy Resolver]
        ENG[Rate Limit Engine]
        RESP[Response Builder]
    end

    subgraph Storage["Storage Layer"]
        STORE[Rate Limit Store]
    end

    subgraph Config["Configuration"]
        PCR[Policy Config Repository]
    end

    REQ --> KRES
    KRES --> POL
    POL --> ENG
    ENG --> STORE
    ENG --> RESP
    POL --> PCR
    STORE -.->|Redis / In-Memory| BACKEND[(Backend)]
```

| Component | Responsibility |
|-----------|----------------|
| **Key Resolver** | Derive limit key from request (IP, API key, user ID, tenant, endpoint, or composite). Pluggable strategies. |
| **Policy Resolver** | Resolve which policy (or policies) apply: e.g. by endpoint, tier, or default. Reads from config/DB. |
| **Rate Limit Engine** | Execute algorithm (token bucket, sliding window, etc.): one atomic “consume quota / get state” call to store. |
| **Rate Limit Store** | Atomic read-check-increment and return (current count, limit, reset time). Redis + Lua or in-memory. |
| **Response Builder** | Set 429, Retry-After, RateLimit / X-RateLimit-* headers, and optional application/problem+json body. |
| **Policy Config Repository** | Source of limits and windows (static config, DB, or config server). |

### 3.2 Layered View

```mermaid
flowchart TB
    subgraph L1["Layer 1: Edge"]
        Filter[Rate Limit Filter / Interceptor]
    end

    subgraph L2["Layer 2: Core"]
        Service[Rate Limit Service]
    end

    subgraph L3["Layer 3: Storage"]
        Store[Rate Limit Store Interface]
        RedisImpl[Redis + Lua]
        MemImpl[In-Memory]
    end

    subgraph L4["Layer 4: Config"]
        ConfigSrc[Config Source]
    end

    Filter --> Service
    Service --> Store
    Store --> RedisImpl
    Store --> MemImpl
    Service --> ConfigSrc
```

- **Layer 1:** Single point of enforcement (filter/interceptor); no business logic.
- **Layer 2:** Key resolution, policy resolution, algorithm execution, response shaping.
- **Layer 3:** Pluggable store (Redis recommended for distributed; in-memory for single-node/testing).
- **Layer 4:** Policy and limit configuration (no code deploy for limit changes).

---

## 4. Request Flow

### 4.1 Happy Path (Allow)

```mermaid
sequenceDiagram
    participant C as Client
    participant GW as Gateway
    participant RL as Rate Limiter
    participant Store as Redis Store
    participant App as Backend

    C->>GW: HTTP Request
    GW->>RL: handle(request)

    RL->>RL: resolve key (e.g. api_key_xyz)
    RL->>RL: resolve policy (e.g. default: 100/min)
    RL->>Store: consume(key, policy) [Lua]
    Note over Store: Atomic: read, check, increment, set reset_at, expire
    Store-->>RL: allowed=true, remaining=99, reset_in=60

    RL->>GW: allow(request)
    GW->>App: forward request
    App-->>GW: 200 OK
    GW->>RL: add headers (RateLimit, X-RateLimit-*)
    GW->>C: 200 OK + RateLimit: "default";r=99;t=60
```

### 4.2 Reject Path (429)

```mermaid
sequenceDiagram
    participant C as Client
    participant GW as Gateway
    participant RL as Rate Limiter
    participant Store as Redis Store

    C->>GW: HTTP Request
    GW->>RL: handle(request)
    RL->>Store: consume(key, policy) [Lua]
    Store-->>RL: allowed=false, remaining=0, reset_in=45

    Note over RL: Use same result for headers (no second read)
    RL->>GW: deny(429, reset_in=45)
    GW->>C: 429 Too Many Requests<br/>Retry-After: 45<br/>RateLimit: "default";r=0;t=45<br/>Content-Type: application/problem+json
```

**Critical:** The “deny” response is built from the **same** atomic store result. No second read that could see an expired window and return inconsistent remaining (e.g. 5000) while the request is rejected.

### 4.3 Store Unavailable (Fail-Open)

```mermaid
sequenceDiagram
    participant RL as Rate Limiter
    participant Store as Redis Store
    participant CB as Circuit Breaker

    RL->>CB: consume(key, policy)
    CB->>Store: Lua script
    Store-->>CB: timeout / error
    CB-->>RL: open or fallback
    Note over RL: Policy: fail-open for general API
    RL->>RL: allow(request), emit metric
```

Fail-open vs fail-closed is **per policy or per endpoint** (e.g. fail-closed for login).

---

## 5. Data Model & Key Design

### 5.1 Limit Key

The **limit key** identifies the entity being rate-limited. It is **opaque** to the store; the store only uses it as the Redis key (or key prefix).

| Strategy | Example key | Use case |
|----------|-------------|----------|
| By IP | `rl:ip:203.0.113.42` | Anonymous / DDoS mitigation |
| By API key | `rl:key:ak_abc123` | Partner / API consumers |
| By user ID | `rl:user:user_456` | Authenticated users |
| By tenant | `rl:tenant:acme_corp` | Multi-tenant SaaS |
| Composite | `rl:user:user_456:endpoint:/api/v1/search` | Per-user per-endpoint |

Key resolver is **pluggable**; default = API key header, then user principal, then IP.

### 5.2 Policy Identifier

A **policy** is named and carries: algorithm, limit(s), window(s), and optional quota unit.

| Policy name | Algorithm | Limit | Window | Notes |
|-------------|-----------|-------|--------|-------|
| `default` | Sliding window counter | 100 | 60 s | General API |
| `burst` | Token bucket | 100 | 60 s, refill 10/s | Allow burst |
| `auth` | Fixed window | 5 | 60 s | Login / sensitive |
| `daily` | Fixed window | 10_000 | 86400 s | Quota |

Policy is resolved **per request** (e.g. by endpoint pattern or tier from config).

### 5.3 Store Key Layout (Redis)

- **Counter / window:** `rl:{key}:{policy}:c` — e.g. `rl:user:u1:default:c`
- **Reset at (stored explicitly):** `rl:{key}:{policy}:exp` — e.g. `rl:user:u1:default:exp`

Both keys get **expireat(next_reset + 1)** so Redis cleans up; “reset at” is read from `exp` for response headers (no TTL math in app, avoids wobble and replica lag issues).

### 5.4 Multi-Policy (Multiple Windows)

One request can be checked against **multiple policies** (e.g. 10/s and 100/min). Engine evaluates all; if **any** would be exceeded, the request is denied and the **first violated** policy is used for Retry-After and headers. All policies are updated atomically where possible (e.g. one Lua script per policy, or batched).

---

## 6. Algorithm & Storage Design

### 6.1 Chosen Default: Sliding Window Counter

- **Accuracy:** Good (no 2× burst at boundary like fixed window).
- **Memory:** O(1) per key (current count + previous window fraction).
- **Burst:** Controlled by window; for burst-friendly behavior, add a token-bucket policy (e.g. 2 req/s + 100/min).

Sliding window counter (hybrid):

- Maintain `current_count` and `window_start` (or previous window count).
- On request: if now > window_end, slide window (reset or carry partial count); then increment; allow iff count ≤ limit.
- Reset at = window_end; stored in Redis and returned in headers.

### 6.2 Token Bucket (Optional Policy)

- Store: `tokens` (float), `last_refill_ts`.
- Lua: compute refill since last_refill_ts; cap at capacity; if tokens ≥ 1, deduct 1 and return allowed + remaining + reset_in; else return denied + reset_in.
- Reset at = last_refill_ts + (capacity - tokens) / refill_rate; use delay-seconds for header.

### 6.3 Atomic Lua Contract (Redis)

Single script per “consume” call:

1. Read counter and expires_at key.
2. If no key or expires_at < now: initialize window (set counter, set expires_at, set TTLs to expireat(expires_at + 1)).
3. Increment counter.
4. If counter > limit: return { allowed=false, current=count, limit=limit, reset_at=expires_at }.
5. Else: return { allowed=true, remaining=limit-count, limit=limit, reset_at=expires_at }.

All in one script so that “check” and “update” are atomic; no race that allows over-limit.

---

## 7. Distributed Architecture

### 7.1 Sharding

- **Unit of sharding:** Limit key (e.g. hash(key) mod N or consistent hash).
- **Placement:** Client-side sharding: application chooses Redis cluster/slot from key hash. No single Redis instance holds all keys.
- **Scaling:** Add Redis clusters and update shard map; consistent hashing minimizes key movement.

```mermaid
flowchart LR
    subgraph App["Application Layer"]
        A1[Instance 1]
        A2[Instance 2]
        A3[Instance N]
    end

    subgraph Shards["Redis Shards"]
        R1[(Shard 1)]
        R2[(Shard 2)]
        R3[(Shard K)]
    end

    A1 & A2 & A3 -->|hash(key)| R1 & R2 & R3
```

### 7.2 Replication (Read Path)

- **Writes:** Always to primary. Rate limit “consume” is a write (increment), so always primary.
- **Reads:** If a “check only” path exists (no consume), it can use replicas with caveat: replica may not have expired keys yet. Prefer **single atomic consume** and no separate read for response headers (use consume result for both allow/deny and headers).

### 7.3 Multi-Region (Optional)

- **Option A:** One global Redis (or multi-primary) — consistent globally, higher latency for remote regions.
- **Option B:** Per-region Redis — low latency, but limit is per-region (user can get N × limit across regions). Acceptable for many use cases; document behavior.
- **Option C:** Per-region + sync or central quota for “global” cap — more complex; for later phase.

---

## 8. Interfaces

### 8.1 HTTP Contract (Client-Facing)

| Scenario | Status | Headers | Body (optional) |
|----------|--------|---------|------------------|
| Allowed | 2xx | RateLimit: "policy";r=remaining;t=reset_seconds | — |
| | | X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset (legacy) | |
| Throttled | 429 | Retry-After: delay-seconds (or HTTP-date) | application/problem+json |
| | | RateLimit: "policy";r=0;t=reset_seconds | type: quota-exceeded, violated-policies |
| Server overload | 503 | Retry-After | type: temporary-reduced-capacity |

- **Reset:** Prefer **delay-seconds** (t in RateLimit, Retry-After in seconds) to avoid clock skew and thundering herd; add jitter (e.g. ±2s) to Retry-After when appropriate.
- **Legacy:** Support X-RateLimit-* for compatibility; map from internal state.

### 8.2 Internal: Rate Limit Store

```text
consume(limitKey, policy) → Result
  Result = { allowed: boolean, remaining?: number, limit: number, resetAt: number (epoch), resetInSeconds?: number }
```

- **allowed:** true iff request is within quota.
- **remaining:** optional (e.g. for sliding window); if absent, client still gets reset time.
- **resetAt** / **resetInSeconds:** used for Retry-After and RateLimit `t`; stored in store, not derived from TTL.

### 8.3 Internal: Policy Config

```text
getPolicy(policyName) → Policy
  Policy = { name, algorithm, limit, windowSeconds, refillRate? (token bucket), ... }
```

Source: config file, DB, or config server; hot-reload without restart.

---

## 9. Deployment & Scaling

### 9.1 Topology

```mermaid
flowchart TB
    subgraph LB["Load Balancer"]
        LB1[LB]
    end

    subgraph App["Application Tier"]
        I1[Rate Limiter Instance 1]
        I2[Rate Limiter Instance 2]
        I3[Rate Limiter Instance N]
    end

    subgraph Redis["Redis Tier"]
        M1[Redis Primary 1]
        M2[Redis Primary 2]
        R1[Replica 1a]
        R2[Replica 2a]
    end

    LB --> I1 & I2 & I3
    I1 & I2 & I3 --> M1 & M2
    M1 --> R1
    M2 --> R2
```

- **Application:** Stateless; scale horizontally behind LB. Each instance uses the same Key Resolver and Policy Resolver; store calls are sharded by key.
- **Redis:** Sharded primaries; replicas for HA. Sentinel or managed service for failover.

### 9.2 Capacity

- **Throughput:** Dominated by Redis (single round-trip per request). Target ~10k–50k checks/s per Redis primary; scale by adding shards and app instances.
- **Keys:** Millions of distinct keys; memory = keys × (counter + expires_at + overhead). TTL ensures bounded growth.

---

## 10. Failure Modes & Fault Tolerance

| Failure | Detection | Behavior | Configurable |
|---------|-----------|----------|--------------|
| Redis timeout | Per-call timeout (e.g. 50ms) | Fail-open or fail-closed | Per policy/endpoint |
| Redis down | Connection failure / circuit breaker | Fail-open (default) or fail-closed | Global or per policy |
| Redis primary failover | Sentinel / managed failover | Brief window of errors; retry with backoff | — |
| Misconfiguration (e.g. wrong limit) | Config validation on load | Reject invalid config; keep previous | — |
| Thundering herd | N/A (mitigation) | Retry-After with jitter | Jitter max ±N seconds |

- **Circuit breaker:** After N failures or error rate, open circuit; periodically half-open and retry. When open, use fail-open or fail-closed.
- **Graceful degradation:** Optional local (in-memory) limiter when global store is unavailable; document that it is per-instance and not accurate across nodes.

### 10.1 Local Fast-Reject Layer (DDoS Mitigation) — Optional “10/10” Enhancement

Under massive DDoS, every request would otherwise hit Redis, driving cost and risk of overload. A **local in-memory layer at the gateway** can reject a large fraction of flood traffic **before** calling Redis, cutting database load and cost during an attack.

| Mechanism | What it does | Use case | Caveat |
|-----------|--------------|----------|--------|
| **“Recently rejected” cache (LRU + TTL)** | After Redis returns “deny,” store key in a small local cache (e.g. 10k–50k entries) with TTL = reset window. Subsequent requests for that key are rejected locally with 429 + Retry-After **without** calling Redis. | Same key hammering (typical DDoS). Can drop 90%+ of repeat hits from already-limited keys. | Conservative: you may reject a few requests that would have been allowed after global reset; acceptable during attack. |
| **Bloom filter (blocklist)** | “Is this key/IP in the blocklist?” — reject if yes. Blocklist populated from Redis, abuse feed, or manual. | Known-bad IPs / keys; blocklist updates are rare. | Bloom filter answers **set membership**, not “over limit?” — so it’s for **blocklist**, not rate-limit counts. |
| **Local per-key counter (attack mode)** | Each node maintains a tiny LRU of (key → count). If local count ≥ limit, reject without Redis. | Optional “defense mode” when attack is detected. | Violates global consistency (each node has its own count); use only when attack is declared and shedding load is the goal. |

**Recommendation:**

- **Normal operation:** No local cache for “allow” decisions (Redis remains source of truth). Optional: **recently-rejected cache** only — once Redis says deny, cache that key locally for the reset window and reject subsequent requests from that key without Redis. Simple, conservative, and very effective for floods where the same key is hammering.
- **Blocklist:** Optional Bloom filter (or small set) for known-bad IPs/keys; reject before Redis. Feed from Redis or external abuse system.
- **Attack mode:** Optional local counter cache (reject when local count ≥ limit) only when “under attack” is signaled; document that limits are per-node in this mode.

**Design constraints:**

- Do **not** use local cache to **allow** requests without Redis in normal operation — that breaks global consistency (each node would allow up to limit, so N nodes ⇒ N× limit).
- Fast-reject layer is **additive**: Redis still defines the real limit; the local layer only avoids redundant Redis calls for keys we already know are over limit or blocked.

```mermaid
flowchart LR
    subgraph Gateway["Gateway (per node)"]
        REQ[Request]
        LRU["Recently rejected cache\n(LRU + TTL)"]
        BLOCK["Blocklist\n(Bloom or set)"]
        RL[Rate Limiter]
    end
    Redis[(Redis)]

    REQ --> BLOCK
    BLOCK -->|in list| REJECT[429 local]
    BLOCK -->|not in list| LRU
    LRU -->|cached deny| REJECT
    LRU -->|miss| RL
    RL --> Redis
    RL -->|deny| UPDATE[update LRU]
    UPDATE --> REJECT
```

---

## 11. Security Boundaries

- **Trust:** Key Resolver and Policy Resolver run in the same trust domain as the gateway; they see headers and (optionally) auth context. No sensitive PII in partition key sent to clients; use hashed or opaque identifiers in RateLimit headers if needed.
- **Information disclosure:** Cap or normalize very large “remaining” or “reset” values so they don’t leak internal capacity.
- **DoS:** Rate limit hints (Retry-After) should use jitter so clients don’t all retry at once. Clients should cap retry delay and rate locally.

---

## 12. Observability

| Concern | Implementation |
|---------|----------------|
| **Metrics** | Allowed count, rejected (429) count (by policy/endpoint); rate limit check latency (p50, p99); store errors/timeouts; circuit breaker state. |
| **Tracing** | Span for “rate_limit.check” with key (hashed), policy, result (allow/deny). |
| **Logging** | Rejections: key (redacted/hashed), policy, endpoint, timestamp. No PII in logs by default. |
| **Alerts** | Store error rate, latency degradation, spike in 429s. |
| **Dashboards** | Request rate, allow vs deny, latency, active keys (if available from store). |

---

## 13. Design Decisions Summary

| Decision | Choice | Rationale |
|----------|--------|-----------|
| Algorithm (default) | Sliding window counter | Good accuracy, bounded memory, no boundary burst. |
| Store | Redis + Lua | Atomicity, TTL, sharding, industry-proven (GitHub, Stripe). |
| Reset time | Stored in store (exp key) | Avoids TTL wobble and replica expiry lag. |
| Reject response | Same atomic result for allow/deny + headers | Prevents inconsistent “remaining” on 429. |
| Fail when store down | Fail-open (default) | Availability over strict limiting; override for auth endpoints. |
| Sharding | Client-side by limit key | Even load; no single bottleneck. |
| HTTP reset | Delay-seconds + jitter | Clock-safe; reduces thundering herd. |
| Local fast-reject (DDoS) | Optional: recently-rejected LRU + TTL; optional blocklist (Bloom). | Cuts Redis load during floods; keep Redis as source of truth for “allow.” |

---

## 14. References

- [RATE_LIMITER_REQUIREMENTS.md](./RATE_LIMITER_REQUIREMENTS.md) — Requirements and edge cases.
- IETF draft: [RateLimit header fields for HTTP](https://datatracker.ietf.org/doc/html/draft-ietf-httpapi-ratelimit-headers).
- [GitHub: Sharded, replicated rate limiter in Redis](https://github.blog/engineering/infrastructure/how-we-scaled-github-api-sharded-replicated-rate-limiter-redis/).

---

*This HLD is the single source of truth for the rate limiter’s high-level architecture and can be refined with detailed component specs (e.g. Lua script API, Key Resolver SPI) and deployment runbooks.*
