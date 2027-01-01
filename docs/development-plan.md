# Shortly — Development Plan

Version: 0.2 | Date: 2026-12-02 | Status: Approved

Changelog:

- 0.1 (2026-11-12): MVP plan — approved draft.
- 0.2 (2026-12-02): Stage 1 verified complete (`mvnw verify`: 78 tests green);
  Stage 2 (Performance & Observability) detailed: task sequence, testing strategy,
  Definition of Done.

## 1. Stages

| Stage | Name | Scope | Status |
|-------|------|-------|--------|
| 0 | Initialization | Spring Boot skeleton, docker-compose (`postgres:17`), Testcontainers configuration | ✅ done |
| 1 | **MVP** | FR-01..FR-04: create, redirect, info, soft delete; URL validation; expiration; error handling; Base62 | ✅ done (verified 2026-12-02: `mvnw verify` — 78 tests, 0 failures) |
| 2 | **Performance & observability (Phase 1.0)** | k6 load tests + measured baseline, Prometheus + Grafana, Caffeine cache for redirect lookups (gated on baseline evidence), DB access-path review | 📋 detailed in §2a |
| 3 | Analytics & lifecycle | Click events (Kafka), counters, background cleanup of expired links | draft |
| 4 | Extensions | Redis, custom codes, auth, etc. — only on explicit request | not started |

New dependencies are added only with explicit approval (AGENTS.md rule). No future stage
is implemented prematurely.

Separate frontend client (2027-01-01): the browser UI is developed in its own project
`shortly-front` (React + TypeScript + Vite), consuming the existing API. Backend work is
limited to CORS for `/api/**` (docs/requirements.md §3.6, docs/architecture.md §6c);
no endpoints or business functionality were added.

## 2. Stage 1 — MVP: Task Sequence

| # | Task | Artifact | Depends on |
|---|------|----------|-----------|
| T1 | Application configuration: datasource (`jdbc:postgresql://localhost:5432/shortly`), `ddl-auto=validate`, `open-in-view=false`, Flyway enabled, base-url property, actuator health endpoint exposure (NFR-05) | application.properties | — |
| T2 | Migration V1: `CREATE SEQUENCE short_link_id_seq INCREMENT 1` + `short_link` table (incl. `deleted_at` and the `expires_at > created_at` CHECK) with `OWNED BY` binding | `V1__create_short_link_table.sql` | — |
| T3 | `Base62Codec`: encode/decode with edge cases | `shared/base62` | — |
| T4 | Base62 unit tests (round-trip, 0, Long.MAX_VALUE, invalid symbols, overflow) | test class | T3 |
| T5 | `link` persistence: `Link` entity (`@SequenceGenerator`, `allocationSize = 1`, `deleted_at` field, `@SQLRestriction("deleted_at IS NULL")`) + `LinkRepository` (no delete methods) | `link/persistence` | T2 |
| T6 | `link` domain + api: `LinkService` (URL validation; create/get/soft-delete; ACTIVE/EXPIRED status; `expiresAt` rules: future, ≤ 1 calendar year; injectable `Clock` for testability), `LinkQueryService` (read-only port), DTO records, `LinkController` | `link/domain`, `link/api` | T3, T5 |
| T7 | `redirect` module: `RedirectService` (decode with canonical-form check, lookup via `LinkQueryService`, expiry check; deleted links → NOT_FOUND), `RedirectController` (302/404/410, `Cache-Control: no-cache`) | `redirect` | T6 |
| T8 | Error handling: `LinkNotFoundException`, `InvalidUrlException` in `link/domain`; `GlobalExceptionHandler` in `shared/error` → RFC 7807, covering also framework rejections (405/406/415) | `link/domain`, `shared/error` | T6, T7 |
| T9 | Service unit tests (Mockito: mocked repository/codec/Clock; success + failure paths) | test classes | T6, T7 |
| T10 | WebMvc tests for controllers (MockMvc with mocked services; statuses, headers — incl. `Cache-Control` on redirect, error bodies) | test classes | T6–T8 |
| T11 | Integration tests (Testcontainers PostgreSQL): Flyway migrations on a clean DB, repository behavior (incl. soft-delete visibility), end-to-end REST scenarios | test classes | T2, T5–T8 |
| T12 | Manual curl verification + `mvnw verify`, diff review, docs/code consistency check | report | T11 |

Commands: `docker compose up -d` → `mvnw spring-boot:run` → `mvnw verify`
(Windows: `mvnw.cmd`).

Prerequisite: integration tests require a running Docker daemon on the machine running
`mvnw verify` (Testcontainers provisions its own containers; docker-compose is used for
manual runs).

## 2a. Stage 2 — Performance & Observability (Phase 1.0): Task Sequence

Requirements: FR-P1..FR-P4, NFR-09..NFR-11 (docs/requirements.md §6a, §6b).
Architecture: docs/architecture.md §6a (observability), §6b (caching).
Out of scope: see docs/requirements.md §7 — in particular no Redis, no Kafka.

Order and dependencies (each task ends with verification — tests where applicable,
otherwise a run/demo — plus a diff review):

| # | Task | Key artifacts | Depends on |
|---|------|---------------|-----------|
| P0 | Verify green starting point (no code changes) | — | — |
| P1 | Observability: `micrometer-registry-prometheus` (runtime); expose `health, prometheus`; request-metric histograms; explicit HikariCP settings; integration test asserting `/actuator/prometheus` exposes HTTP/JVM/HikariCP metric families | `pom.xml`, `application.properties`, test | P0 |
| P2 | Monitoring infrastructure: docker-compose `prometheus` + `grafana` services, scrape config, provisioned datasource + dashboard JSON (request rate, latency quantiles, error rate, JVM memory, GC, HikariCP) | `prometheus/`, `grafana/`, `docker-compose.yml` | P1 |
| P3 | k6 scenarios: redirect (priority; links pre-created in `setup()`) and create; arrival-rate profiles, env-driven load level/duration, p50/p95/p99 + error rate, JSON summary output; runbook | `perf/k6/*.js`, docs/performance.md | P1 |
| P4 | **Baseline + evidence gate**: run k6 redirect & create scenarios; record measured results (environment documented); inspect Hibernate SQL, per-request query count, `EXPLAIN (ANALYZE, BUFFERS)` of the redirect query, existing indexes, HikariCP behavior. **Decision gate:** implement the cache (P5) only if the baseline shows the lookup is a bottleneck; DB changes only if evidence demands (new Flyway migration, never editing V1) | `docs/performance.md` | P2, P3 |
| P5 | Redirect cache (if P4 justifies): `com.github.ben-manes.caffeine:caffeine`; `CachedLinkQueryService` decorating `LinkQueryPort` in `link/domain`; eviction on soft delete; per-request expiry check on hits; no negative caching; stats → Micrometer; configurable enabled/TTL/max-size; unit tests (TTL via injectable `Ticker`, eviction, expiry-on-hit, disabled mode) + integration test (warm cache → delete → 404) | `link/domain`, `application.properties`, tests | P4 gate |
| P6 | Post-cache k6 run + before/after comparison; docs sync (architecture §6a/§6b target→implemented, defaults recorded); `mvnw verify`; final diff review | `docs/performance.md` | P5 |

Completion status (2026-12-02): P0–P6 **done** — P1 `ded0f96`, P2 `4500346`, P3
`1ab4440`, P4+P5 evidence and cache `22cc1dc`, P6 docs sync + final verification. The
P4 gate measured the lookup as **not** a bottleneck; P5 was implemented on explicit
owner request overriding the gate (recorded in docs/performance.md §4a).

Notes:

- k6 runs are **manual evidence**, not part of `mvnw verify`.
- P4 is the only place where the P5 decision is made; the cache is not added "because it
  is in the phase description" but because the baseline justifies it.
- No Flyway migration is expected in this phase; any deviation must be evidence-backed
  and reviewed before implementation.
- Measurement hygiene (AGENTS.md): every recorded number carries a date, environment
  description and configuration; baseline vs target clearly labeled.

## 3. Testing Strategy

| Level | Tools | Covers |
|-------|-------|--------|
| Unit | JUnit 5 + Mockito, no Spring context | `Base62Codec` (mandatory per AGENTS.md), `LinkService`, `RedirectService` |
| Web layer | MockMvc with mocked services | HTTP mapping: statuses, headers, bodies; RFC 7807 errors |
| Integration | Testcontainers PostgreSQL (real DB + Flyway; H2 is forbidden) | Schema/migrations, repository behavior, end-to-end REST scenarios |

Required negative scenarios: invalid URL (400), missing/blank `url` (400), non-ASCII URL
(400), URL with userinfo (400), `expiresAt` in the past (400), `expiresAt` more than
1 calendar year ahead (400), malformed JSON (400), unknown code (404), malformed Base62
code (404), non-canonical code (404), expired link on redirect (410), delete twice →
second call 404, redirect/info after delete → 404, PUT on `/api/v1/links` (405),
`Accept: application/xml` (406), unsupported Content-Type (415).

Required positive scenarios: full cycle create → 302 redirect → info → soft delete →
subsequent reads 404; link without `expiresAt` never expires; duplicate URLs produce
independent links.

### Stage 2 additions (Phase 1.0)

| Level | Tools | Covers |
|-------|-------|--------|
| Observability integration | Testcontainers + MockMvc | `/actuator/prometheus` returns 200 and contains HTTP, JVM and HikariCP metric families; only `health` + `prometheus` exposed |
| Cache unit | JUnit 5 + Mockito + Caffeine `Ticker` (injectable for deterministic TTL) | hit/miss, TTL expiry, eviction on delete, expiry-on-hit → 410 semantics, no negative caching, disabled mode passes through |
| Cache integration | Testcontainers | warm cache → delete → redirect 404; expired link → 410 with warm cache |
| Load tests (manual) | k6 | throughput, p50/p95/p99, error rate for redirect and create scenarios; results recorded in docs/performance.md with environment description |

Load tests are never executed or asserted by `mvnw verify`.

## 4. Definition of Done

### Stage 1 — MVP

- [x] FR-01..FR-04 implemented per requirements.md (validation rules, soft delete, error format, API contracts).
- [x] `mvnw verify` is green: unit + WebMvc + Testcontainers integration tests (Docker daemon available). Verified 2026-12-02: 78 tests, 0 failures.
- [x] Base62 unit tests cover encoding/decoding and edge cases.
- [x] Tests cover all positive and negative scenarios from §3.
- [x] A clean database comes up using Flyway migrations only; `ddl-auto=validate` passes.
- [x] Soft delete verified: deleted links invisible on info and redirect; no physical DELETE issued by the application.
- [x] Errors use a single `application/problem+json` format — including 405/406/415; stack traces and entities are never exposed.
- [x] AGENTS.md rules respected: logic outside controllers/repositories, constructor injection, explicit transactions, DTOs instead of entities, no unnecessary abstractions or dependencies.
- [x] Manual curl smoke test performed; diff reviewed; docs consistent with the code.

### Stage 2 — Performance & Observability (Phase 1.0)

- [x] k6 scenarios for redirect and create are committed and reproducible (documented environment, commands, configuration).
- [x] Performance baseline is measured and documented **before** optimizations; every recorded number has a date + environment description; measured values and targets are never mixed.
- [x] Prometheus metrics are available at `/actuator/prometheus`; only `health` and `prometheus` endpoints are exposed.
- [x] Grafana dashboard is provisioned from the repository (no manual UI setup) and covers: HTTP request rate, latency p50/p95/p99, HTTP error rate, JVM memory, GC, HikariCP pool.
- [x] If caching is introduced: correct expiration (410 on expiry, even on cache hits), correct deletion (404 after eviction), no negative caching, invalidation tested at unit and integration level, multi-instance TTL staleness documented; stats visible via Micrometer.
- [x] If no caching is introduced: the baseline evidence for that decision is documented.
- [x] Database changes (if any) are justified by recorded measurements or documented technical reasons and ship as new Flyway migrations; no applied migration was modified.
- [x] Unit, WebMvc and integration tests pass (`mvnw verify` green, Docker daemon available).
- [x] Documentation matches the actual implementation; final diff reviewed.
- [x] No out-of-scope functionality introduced (requirements §7 respected).

Stage 2 verification record: `mvnw verify` green with 91 tests (2026-12-02, commit
`22cc1dc` build). Baseline and post-cache measurements with environment documented in
docs/performance.md §1–§5.
