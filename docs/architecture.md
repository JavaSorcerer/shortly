# Shortly — Architecture (MVP + Phase 1.0)

Version: 0.3 | Date: 2027-01-01 | Status: Approved

Changelog:

- 0.1 (2026-11-12): MVP architecture — approved draft.
- 0.2 (2026-12-02): Corrected §1/§7/§8 to match the implemented `LinkQueryPort`
  port/adapter structure; added §6a (Observability) and §6b (Redirect caching) for
  Phase 1.0; §10 limitations updated. Sections §2–§9 keep their numbering; Phase 1.0
  additions are marked "(Phase 1.0, target)" until implemented.
- 0.3 (2027-01-01): Added §6c (CORS for the separate `shortly-front` client), package
  structure entry and a §10 note. No changes to the API, redirect or caching design.

## 1. Overall Style: Modular Monolith

A single deployable application, logically divided into modules with explicit boundaries.
Dependency rules between modules:

```
redirect ──▶ link (read-only: redirect depends on the LinkQueryPort interface;
                   LinkQueryService is the adapter backed by LinkRepository)
   ▲
   └── shared (base62, error, config) ◀── both modules
link ──X── redirect   (no reverse dependency)
```

- The `link` module owns link management (create, read, delete) and owns the table.
- The `redirect` module only redirects; it depends on the link module's domain-layer
  port **`LinkQueryPort`** (implemented by `LinkQueryService`), not on its persistence
  internals. The port indirection is what allows Phase 1.0 to decorate the lookup with
  caching inside the `link` module without any redirect-module change.
- The `shared` module depends on nothing domain-specific.
- Business logic lives in services, never in controllers or repositories.
- The port/adapter split (`LinkQueryPort` in `link/domain`, adapter in the same package)
  is implemented; harder isolation (separate Gradle/Maven modules) remains an evolution
  step.

## 2. Technology Stack

| Layer | Technology |
|-------|-----------|
| Language / runtime | Java 21 |
| Platform | Spring Boot — **4.1.2** per `pom.xml` |
| Web | Spring MVC (not WebFlux) |
| Data access | Spring Data JPA (Hibernate) |
| Database | PostgreSQL 17 — the single source of truth |
| Migrations | Flyway |
| Build | Maven (wrapper) |
| Code generation | Lombok — entity accessors only (`@Getter`, `@NoArgsConstructor`); DTOs are Java records |
| Testing | JUnit 5, Mockito, Testcontainers (PostgreSQL) |
| Environment | Docker Compose (`postgres:17`) |
| Metrics | Micrometer + `micrometer-registry-prometheus` — Phase 1.0 (target) |
| Dashboards | Grafana (provisioned) — Phase 1.0 (target) |
| Cache | Caffeine — Phase 1.0 (target, conditional on baseline evidence) |
| Load testing | k6 — Phase 1.0 (target) |

## 3. Data Model

A single table `short_link`. The short code is **not stored** — it is computed from `id`.

```mermaid
erDiagram
    SHORT_LINK {
        bigint id PK "from sequence short_link_id_seq"
        varchar url "NOT NULL, http/https, max 2048 chars"
        timestamptz created_at "NOT NULL, default now(), UTC"
        timestamptz expires_at "NULL = never expires"
        timestamptz deleted_at "NULL = active (soft delete)"
    }
```

## 4. SQL Schema (Flyway: `db/migration/V1__create_short_link_table.sql`)

```sql
CREATE SEQUENCE short_link_id_seq INCREMENT 1;

CREATE TABLE short_link (
    id         BIGINT        PRIMARY KEY DEFAULT nextval('short_link_id_seq'),
    url        VARCHAR(2048) NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ   NULL,
    deleted_at TIMESTAMPTZ   NULL,
    CONSTRAINT chk_short_link_expires_after_creation
        CHECK (expires_at IS NULL OR expires_at > created_at)
);

ALTER SEQUENCE short_link_id_seq OWNED BY short_link.id;

-- Optional, for future background cleanup of expired links (may be added later):
-- CREATE INDEX idx_short_link_expires_at ON short_link (expires_at) WHERE expires_at IS NOT NULL;
```

Notes:

- The sequence is explicitly `INCREMENT 1` to match the JPA `@SequenceGenerator`
  `allocationSize = 1`; a mismatch would produce duplicate IDs.
- `OWNED BY short_link.id` ties the sequence to the column, so it is dropped together with
  the table instead of being left behind as an orphan.
- The `expires_at > created_at` CHECK mirrors the service rule at the database level; it
  protects against manual rows and non-API writes. The "≤ 1 year" rule stays in the
  service layer only (a CHECK cannot reference "now" reliably).
- Code lookup becomes a primary-key lookup → no index on the code is needed or possible.
- `url` has no unique constraint: duplicate URLs are allowed and produce independent links.
- Soft delete keeps the row and stamps `deleted_at`; all read paths filter
  `deleted_at IS NULL` (mechanism described in §8). No extra index is required for MVP
  (lookups are by PK).
- Sequence ID gaps are acceptable and do not affect correctness (the code is a function
  of the ID).
- The `DEFAULT nextval(...)` on `id` serves non-JPA writes (manual rows, future tools);
  Hibernate always supplies the ID explicitly, so the default is not used by the app.
- Hibernate runs with `ddl-auto=validate`: Flyway is the only owner of the schema.

## 5. ID Generation

- PostgreSQL sequence `short_link_id_seq` is the monotonic source of unique IDs; no
  coordination between application instances is required.
- JPA maps it with `@SequenceGenerator` and `allocationSize = 1` (the ID is read from the
  database at insert time).
- ID gaps (no gapless guarantee) have no behavioral impact: the short code is a pure
  function of the ID.

## 6. ID ↔ Base62 Conversion

- Alphabet: `0-9`, `A-Z`, `a-z` (62 symbols), unsigned positional encoding.
- `encode(long id)` → string; `decode(String code)` → long, or an error (invalid symbol
  or overflow → treated as "link not found", 404).
- A pure, stateless function with no database access. Edge cases: `0 → "0"`,
  `Long.MAX_VALUE` (up to 11 characters); negative IDs cannot occur (the sequence starts
  at 1).
- Capacity: 62^7 ≈ 3.5 × 10^12 codes of length ≤ 7.
- Example: id 125 → `"21"`; decoding is deterministic and lossless.

## 6a. Observability Architecture (Phase 1.0, target)

**Status: approved, not yet implemented.** This section describes the target state.

### 6a.1 Components

- **Actuator + Micrometer** (actuator starter already present): auto-configures JVM
  memory/GC, `http_server_requests` (with percentiles/histograms), HikariCP and Caffeine
  (once present) instrumentation. No custom meters are required by this phase.
- **Prometheus registry** (`io.micrometer:micrometer-registry-prometheus`, runtime
  scope): serves `GET /actuator/prometheus` in Prometheus text format.
- **Exposed endpoints: `health` and `prometheus` only** (NFR-09). Sensitive endpoints
  (env, heapdump, loggers, threaddump, …) stay unexposed. There is no security layer in
  the MVP, so "not publicly reachable" is achieved by not exposing them at all; a
  separate management port or network-level restriction is a future hardening step.
- **Prometheus** (Docker Compose service, `prometheus/prometheus.yml`): scrapes
  `host.docker.internal:8080/actuator/prometheus`.
- **Grafana** (Docker Compose service) with **provisioned** datasource and dashboard —
  no manual UI setup. Committed files:
  - `prometheus/prometheus.yml` — scrape config
  - `grafana/provisioning/datasources/prometheus.yml` — Prometheus datasource
  - `grafana/provisioning/dashboards/dashboards.yml` + `grafana/dashboards/shortly.json`

### 6a.2 Dashboard panels

| Panel | Source metrics (Prometheus) |
|-------|------------------------------|
| HTTP request rate | `rate(http_server_requests_seconds_count[1m])` by `uri`, `status` |
| HTTP latency p50/p95/p99 | `histogram_quantile(0.x, rate(http_server_requests_seconds_bucket[1m]))` |
| HTTP error rate (4xx/5xx) | error share of `http_server_requests_seconds_count` by `status` class |
| JVM memory | `jvm_memory_used_bytes` / `jvm_memory_max_bytes` by `area` |
| GC pause | `jvm_gc_pause_seconds_*` (sum/rate of pauses) |
| HikariCP | `hikaricp_connections_active/idle/pending/max` |
| Cache (Phase 1.0 §6b) | Caffeine stats via Micrometer: hits/misses/evictions, hit rate |

### 6a.3 Metric semantics notes

- Latency quantiles are computed **in Prometheus** from bucket histograms
  (`histogram_quantile`), not precomputed in the app — this keeps client-overhead low
  and allows aggregation across instances.
- A short code may legitimately produce 404/410 (unknown, expired). Error-rate panels
  therefore break down by `status` so operational errors (5xx) are distinguishable from
  expected domain responses (404/410).

## 6b. Redirect Caching Architecture (Phase 1.0)

**Status: implemented (P5, 2026-12-02).** The P4 decision gate measured the baseline and
found the redirect lookup **not** to be a bottleneck (docs/performance.md §4a); the
project owner explicitly chose to implement the cache regardless. The cache can be
disabled via configuration for baseline/comparison runs. Design constraints and the
correctness argument were reviewed and approved with the requirements (FR-P3).

### 6b.1 Placement: link module decorator

The cache decorates the **link module's read port**, not the redirect module:

```mermaid
flowchart LR
    RS[redirect.RedirectService] -- LinkQueryPort --> CLQS[link.domain.CachedLinkQueryService]
    CLQS --> C[(Caffeine cache id → LinkView)]
    CLQS -- on miss --> LQS[link.domain.LinkQueryService]
    LQS --> DB[(PostgreSQL)]
    LS[link.LinkService.deleteByCode] -- "evict(id)" --> CLQS
```

Rationale: the only link mutation is soft delete, which lives in `link`. A cache inside
`redirect` could not be invalidated on delete without creating the forbidden
`link → redirect` dependency (§1). As a `LinkQueryPort` decorator it is invisible to
`RedirectService` and can be disabled per configuration for A/B baseline runs.

### 6b.2 Configuration

| Property | Meaning | Default (implemented) |
|----------|---------|--------------------|
| `shortly.cache.redirect.enabled` | master switch (off → direct port, baseline behavior) | `true` |
| `shortly.cache.redirect.ttl` | entry TTL (`expireAfterWrite`) | `5m` |
| `shortly.cache.redirect.max-size` | maximum entries (`maximumSize`) | `10000` |

These defaults are set in `application.properties` and implemented in
`RedirectCacheConfig` (with the same values as in-code fallbacks).

### 6b.3 Correctness rules (mirrors FR-P3)

| Case | Behavior |
|------|----------|
| Active link | positive entry `id → LinkView` (immutable record) |
| Expiry | `expiresAt` checked **per request** against `Clock` even on cache hits → 410 |
| Soft delete | `LinkService.deleteByCode` evicts by id → 404 |
| Unknown / not-yet-created ID | DB miss → 404, **not cached** (negative caching would wrongly 404 future IDs: IDs are never reused, but any client can probe a not-yet-assigned ID today) |
| Lost eviction (safety net) | empty results are never cached; a lost eviction degrades to a cache miss, never to a stale redirect |
| Disabled cache | decorator passes through to `LinkQueryService` |

### 6b.4 Consistency limitations

- **Single instance:** correct by construction (eviction on delete + per-request expiry
  check + no negative caching).
- **Multi-instance:** instance A's delete evicts only A's cache; instances B…N serve the
  deleted link for up to the **TTL** (bounded staleness). Documented as a limitation;
  a shared cache (Redis) or invalidation bus is a future-stage remedy.
- Expiry semantics differ subtly from the uncached path: an entry cached at T with
  `expiresAt` still resolves to 410 at expiry because the expiry check uses the current
  `Clock` reading per request — TTL staleness only affects the URL/deleted state, never
  the expiry decision.

## 6c. CORS for the Separate Frontend (shortly-front)

**Status: implemented (2027-01-01).** The browser UI lives in the separate project
`shortly-front` (React + Vite, dev server `http://localhost:5173`), so the management API
must be reachable cross-origin (docs/requirements.md §3.6).

### 6c.1 Components

| Component | Responsibility |
|-----------|----------------|
| `shared.config.CorsProperties` | `@ConfigurationProperties(prefix = "shortly.cors")` record: `List<String> allowedOrigins` |
| `shared.config.CorsConfig` | `WebMvcConfigurer#addCorsMappings` on `/api/**`: methods `GET, POST, DELETE`, headers `Content-Type, Accept`, `maxAge 3600`, no credentials; falls back to `http://localhost:5173` when the property is unset |

### 6c.2 Configuration

| Property | Meaning | Default |
|----------|---------|---------|
| `shortly.cors.allowed-origins` | comma-separated list of origins allowed to call `/api/**` | `http://localhost:5173` |

### 6c.3 Rules

- Only `/api/**` is CORS-enabled. `GET /{code}` is reached by browser navigation (no CORS
  involved) and `/actuator/**` stays same-origin.
- The origin allow-list is explicit; wildcards and credentials are never used.
- CORS is a browser mechanism, not an access control: it adds no authentication.
- The configuration lives in `shared/config`, which keeps it independent of the `link`
  and `redirect` modules (they are unaware of the frontend).

## 7. Java Package Structure

```
com.shortly
├── ShortlyApplication.java
├── link/                        // link management (owns the table)
│   ├── api/                     // REST layer — immutable DTO records
│   │   ├── LinkController.java      // POST /api/v1/links, GET/DELETE /api/v1/links/{code}
│   │   ├── CreateLinkRequest.java   // DTO with Bean Validation
│   │   └── LinkResponse.java        // DTO
│   ├── domain/
│   │   ├── LinkService.java         // business logic, transaction boundaries
│   │   ├── LinkQueryPort.java       // read-only port interface for other modules
│   │   ├── LinkQueryService.java    // adapter: port → LinkRepository
│   │   ├── LinkInfo.java            // read model for the API layer
│   │   ├── LinkView.java            // read-only view for other modules
│   │   ├── LinkStatus.java          // ACTIVE | EXPIRED
│   │   ├── LinkNotFoundException.java
│   │   ├── LinkExpiredException.java
│   │   └── InvalidUrlException.java
│   └── persistence/
│       ├── Link.java                // JPA entity, Lombok @Getter (never leaves the module)
│       └── LinkRepository.java      // Spring Data JPA
├── redirect/                    // redirection (read-only)
│   ├── api/
│   │   └── RedirectController.java  // GET /{code}
│   └── domain/
│       ├── RedirectService.java     // decode, lookup via LinkQueryPort, expiry check
│       ├── ResolveResult.java       // FOUND(url) | NOT_FOUND | EXPIRED
│       └── ResolveResultType.java
├── shared/
│   ├── base62/
│   │   └── Base62Codec.java         // pure encode/decode functions
│   ├── config/
│   │   ├── ClockConfig.java         // UTC Clock bean (testable expiry logic)
│   │   ├── CorsConfig.java          // CORS for shortly-front on /api/** (§6c)
│   │   └── CorsProperties.java      // shortly.cors.allowed-origins
│   └── error/
│       └── GlobalExceptionHandler.java  // uniform problem+json responses
```

Phase 1.0 (implemented) adds to this structure: `CachedLinkQueryService` (the
`LinkQueryPort` decorator with the Caffeine cache), `RedirectCacheConfig` and
`RedirectCacheProperties` — all in `link/domain`, see §6b. No changes to the redirect
module. Eviction is wired into `LinkService.deleteByCode` (after-commit, so a rollback
never evicts and a concurrent read cannot re-cache the still-active row).

JPA entities never reach the REST layer: controllers work exclusively with DTOs (records).
Domain exceptions live in the owning module (`link/domain`); `shared/error` holds only the
generic handler, keeping `shared` free of domain-specific knowledge.

## 8. Component Responsibilities

Soft delete mechanism (fixed choice): the `Link` entity carries
`@SQLRestriction("deleted_at IS NULL")`, which makes soft-deleted rows invisible to every
Hibernate query including `findById`. Deletion is performed by `LinkService` setting
`deleted_at = now()` and saving; a physical `DELETE` is never issued. This makes the
filtering implicit and prevents accidental physical deletes via repository methods.

| Component | Responsibility |
|-----------|----------------|
| `LinkController` | HTTP in/out, delegation to the service, DTO mapping. No business logic |
| `LinkService` | Semantic URL validation, create (with ≤ 1 year expiry rule), read, soft delete (stamps `deleted_at`), ACTIVE/EXPIRED status computation. `@Transactional` on explicit boundaries; read paths use `@Transactional(readOnly = true)` |
| `LinkRepository` | Spring Data JPA: save, findById (soft-deleted rows invisible via `@SQLRestriction`). No delete methods exposed |
| `Link` | Mapping to `short_link`; sequence-based ID; `@SQLRestriction("deleted_at IS NULL")`. Lombok `@Getter` for accessors; `@EqualsAndHashCode`/`@ToString` deliberately omitted (ID-based equality on JPA entities is an anti-pattern) |
| `RedirectController` | `GET /{code}`: maps the service result to 302/404/410 and the `Location` header |
| `RedirectService` | Base62 decode (malformed or non-canonical code → NOT_FOUND), lookup via `LinkQueryPort`, expiry check; returns FOUND(url) / NOT_FOUND / EXPIRED. Read-only, `@Transactional(readOnly = true)` |
| `LinkQueryPort` | Read-only port interface consumed by the redirect module; contract: active (non-deleted) link by ID, empty if absent or soft-deleted |
| `LinkQueryService` | Adapter for `LinkQueryPort` backed by `LinkRepository`; soft-deleted rows filtered by `@SQLRestriction` |
| `Base62Codec` | Encoding/decoding, stateless; exposes a canonical-form check used by redirect |
| `GlobalExceptionHandler` | Exceptions → uniform RFC 7807 responses, including framework rejections (405/406/415) |
| Flyway | Versioned database schema |
| `TestcontainersConfiguration` | PostgreSQL container for integration tests |

## 9. Key Flows

Create:

```mermaid
sequenceDiagram
    C->>+LC: POST /api/v1/links
    LC->>+LS: create(request)
    LS->>LS: validate URL + expiresAt (future, ≤ 1 calendar year)
    LS->>+LR: save(Link)
    Note over LR: id = nextval(short_link_id_seq)
    LR-->>-LS: Link(id)
    LS->>LS: shortCode = Base62.encode(id)
    LS-->>-LC: LinkResponse
    LC-->>-C: 201 Created + Location
```

Redirect:

```mermaid
sequenceDiagram
    C->>+RC: GET /{code}
    RC->>+RS: resolve(code)
    RS->>RS: id = Base62.decode(code)  (malformed or non-canonical → NOT_FOUND)
    RS->>+LQS: findActiveById(id)  (via LinkQueryPort; deleted rows invisible)
    LQS-->>-RS: Link | null
    RS->>RS: check expiresAt
    RS-->>-RC: FOUND(url) | NOT_FOUND | EXPIRED
    RC-->>-C: 302 Location | 404 | 410
```

## 10. Deliberate Limitations

MVP limitations (unchanged):

- No authentication, no custom codes, no web UI.
- A short code derived from a sequence may collide with a framework-reserved path
  (`/error`, `/actuator`); accepted as a documented limitation, no blocklist in MVP.
- Time is accessed only through an injectable `java.time.Clock` (service layer), keeping
  expiry logic unit-testable.
- Redirects are served from the root path; a code cannot be prefixed, so the application
  context path must stay empty.

Phase 1.0 changes and additions:

- The Actuator starter is already present; Phase 1.0 widens exposure from `health` to
  `health, prometheus` (NFR-09). All other endpoints stay unexposed.
- **Caching (implemented, P5):** a cached redirect may be served after deletion on other
  instances for up to the cache TTL (single-instance deletion stays correct via
  after-commit eviction, see §6b.4); Redis is deliberately deferred.
- With the cache enabled, a redirect performs **0 queries on a hit, 1 query on a miss**;
  without it, always exactly 1. **Measured (2026-12-02, docs/performance.md §5):**
  99.8 % hit rate under a 1000 req/s run, p50/p95/p99 dropped ≈42–53 % across the
  200–1000 req/s matrix, HikariCP max active connections 2 → 1.
- Management endpoints are on the same HTTP port as the API (no security layer exists
  yet); isolating them on a separate port is future hardening.
- k6 load tests run manually on developer hardware; baseline numbers are indicative for
  relative comparisons (before/after), not absolute capacity figures.

Frontend support (2027-01-01):

- The browser UI is the separate `shortly-front` project; the backend only adds CORS for
  `/api/**` (§6c). Any additional origin (for example a deployed frontend) must be added
  to `shortly.cors.allowed-origins`; a cross-origin deployment is not configured out of
  the box.
- Short URLs are still served by the backend from the root path (`shortly.base-url`), so
  the frontend origin can be hosted independently without affecting redirects.
