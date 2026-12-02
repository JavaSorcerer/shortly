# Shortly — Performance Report & Runbook (Phase 1.0)

Version: 0.2 | Date: 2026-12-02 | Status: Baseline measured; cache implemented (P6)

This document is the single place for performance evidence for Phase 1.0
(docs/requirements.md FR-P1, FR-P4; docs/development-plan.md §2a tasks P3–P6).

Rules (AGENTS.md, NFR-11):

- No number is written here without an actual measurement.
- Every result block records: date, environment, application configuration, scenario
  parameters.
- Values are labeled `measured baseline`, `measured after <change>`, or `target`.
  Targets are never presented as achievements.

## 1. Test environment

Recorded with the 2026-12-02 baseline runs:

| Item | Value |
|------|-------|
| Date / time | 2026-12-02, 20:03–20:50 (UTC+3) |
| Host hardware | AMD Ryzen 7 5700X (8 cores / 16 threads), 15.9 GB RAM |
| OS | Windows 11 (build 26300) |
| Docker / containers | Docker 29.9.3; PostgreSQL 17.11 via docker-compose |
| JDK / JVM options | Java 21.0.13, defaults (no explicit JVM flags) |
| Application build | `mvnw verify`-verified commits `1ab4440` (baseline runs) and `22cc1dc` (post-cache runs) |
| App configuration | defaults from `application.properties`; HikariCP max-pool 10 / min-idle 2 / pool `shortly-pool`; cache (post-cache runs): enabled, ttl 5m, max-size 10000 |
| Framework | Spring Boot 4.1.2, Tomcat 11.0.27, Hibernate ORM 7.4.13 |
| k6 version | v2.4.0 (`grafana/k6` Docker image, `--quiet --no-usage-report`) |
| k6 → app network | Docker container → `host.docker.internal:8080` (Docker Desktop NAT); app on host, DB in Docker on localhost:5432 |

Known limitation: results are measured on developer hardware against a local
PostgreSQL. They are valid for **relative** comparisons (before/after a change) and
order-of-magnitude sanity checks, not as absolute production capacity figures.

## 2. k6 scenarios

Artifacts (implemented in P3):

| File | Scenario | Notes |
|------|----------|-------|
| `perf/k6/redirect.js` | `GET /{code}` — priority workload | `setup()` pre-creates links via `POST /api/v1/links` and passes their short codes to the test; VUs iterate the prepared code set |
| `perf/k6/create.js` | `POST /api/v1/links` | unique URL per request; each iteration is a real INSERT, so the dataset grows — keep runs short or clean the DB between runs |
Configuration contract:

- Load level and duration come from environment variables (`BASE_URL`, `RATE`,
  `DURATION`, `PRE_ALLOCATED_VUS`, `PROFILE`, `RAMP_STAGES`, `SETUP_LINKS`,
  `K6_RESULTS_DIR`) with safe defaults, so different concurrency levels can be
  tested without editing the scripts.
- Redirect scenario supports constant-arrival-rate (default) and
  `PROFILE=ramping` profiles; arrival-rate executor is preferred over open-loop
  VU count so client saturation does not distort latency measurements. With
  `PROFILE=ramping`, stages are `RAMP_STAGES="15s:100,30s:200"` (duration:target).
- Measured output: `http_reqs` (throughput), `http_req_duration` percentiles
  p50/p95/p99 (`summaryTrendStats`), `http_req_failed` plus non-2xx/3xx checks
  (error rate), `dropped_iterations` (capacity signal), per-scenario custom
  counters where useful.
- Both scripts expose a `checks` threshold `rate>0.99`: a run with more than 1%
  failed requests exits non-zero so a broken run cannot be mistaken for a result.
- `handleSummary` writes a JSON summary into `perf/results/` (gitignored) and a
  human-readable summary to stdout.

Execution (P4 baseline commands; run from the repo root, app + PostgreSQL up):

```bash
# via Docker (no local k6 install needed); mount the repo so summaries
# land in perf/results/. PowerShell uses ${PWD} instead of %cd%.
docker run --rm -i -v "%cd%:/scripts" -w /scripts \
  grafana/k6 run perf/k6/redirect.js
docker run --rm -i -v "%cd%:/scripts" -w /scripts \
  grafana/k6 run perf/k6/create.js

# or a local k6 installation
k6 run perf/k6/redirect.js
k6 run perf/k6/create.js

# example: different load level and ramping profile
RATE=400 DURATION=1m PROFILE=ramping k6 run perf/k6/redirect.js
```

The application under test must be running against docker-compose PostgreSQL
(`docker compose up -d postgres`, `mvnw spring-boot:run`). Load tests are never
part of `mvnw verify`.

## 3. Measured baseline (pre-optimization)

Status: **measured 2026-12-02** (commit `1ab4440`, environment in section 1; cache not
present in the build). Database held ≈165–315 rows during the redirect runs and grew to
≈9.3k rows during the create runs; every redirect run was preceded by a 20 s warm-up run
at 300 req/s. All runs used 50 pre-created links (redirect) and the
constant-arrival-rate profile; `dropped iterations = 0` in every run, i.e. the offered
rate was fully delivered.

### 3.1 Redirect scenario — measured baseline

| Target rate | Delivered | p50 | p95 | p99 | Checks pass rate |
|-------------|-----------|-----|-----|-----|------------------|
| 200 req/s, 60 s | 12051 req | 2.36 ms | 2.91 ms | 3.66 ms | 99.98 % (3 transport-level failures) |
| 500 req/s, 60 s | 30051 req | 2.13 ms | 2.53 ms | 3.17 ms | 99.99 % |
| 1000 req/s, 60 s | 60051 req | 2.19 ms | 2.60 ms | 3.70 ms | 100 % |

- VUs: 40 (200/s), 80 (500/s), 150 (1000/s). Error rate ≈ 0 (the 3 failures in the
  200/s run occurred in the Docker Desktop NAT, not the application; no 4xx/5xx was
  returned — the application under load returned only 302s).
- Draft reference target (NFR-01, never verified before): p95 ≤ 50 ms.
  **Measured baseline p95 = 2.60 ms at 1000 req/s — the target is met with a large
  margin** (≈19×).

### 3.2 Create scenario — measured baseline

| Target rate | Delivered | p50 | p95 | p99 | Checks pass rate |
|-------------|-----------|-----|-----|-----|------------------|
| 50 req/s, 60 s | 3001 req | 4.97 ms | 6.13 ms | 8.25 ms | 100 % |
| 200 req/s, 30 s | 6001 req | 4.12 ms | 5.39 ms | 7.52 ms | 100 % |

- VUs: 20 (50/s), 40 (200/s). The 200/s run delivered all 6001 offered iterations
  inside the 30 s load window (0 dropped).

## 4. Database access-path review (FR-P4)

Status: **reviewed 2026-12-02** (commit `1ab4440` build, PostgreSQL 17.11).

| Check | Method | Result (measured/observed) |
|-------|--------|----------------------------|
| Redirect SQL | Hibernate SQL logging (`org.hibernate.SQL=DEBUG`) | exactly `select … from short_link l1_0 where l1_0.id=? and (l1_0.deleted_at IS NULL)`; create = `select nextval('short_link_id_seq')` + 1 INSERT |
| Queries per redirect request | delta of logged SELECTs over 3 redirects | exactly **1** per request (create: 1 sequence + 1 insert) |
| Execution plan | `EXPLAIN (ANALYZE, BUFFERS)` on the redirect query | at 145 rows / 3 pages: **seq scan** (correct planner choice at that size; index-only alternatives cost more). At 9317 rows: **Index Scan using short_link_pkey** (`Index Cond: id=171; Filter: deleted_at IS NULL`), 0.169 ms, 6 buffer hits. Forcing `enable_seqscan=off` at 145 rows also yields the PK index scan (0.062 ms) |
| Indexes | `pg_indexes` | `short_link_pkey` (UNIQUE, btree on id) is the only index; sufficient — the only hot query filters by PK |
| HikariCP | Prometheus `hikaricp_*` during the baseline matrix | max 2 of 10 connections active, 0 pending, 0 timeouts — pool effectively idle |

Findings and resulting changes:

- **No schema or query change was made.** The PK-backed access path is optimal; the
  seq-scan-at-145-rows observation is expected planner behavior, not a defect (evidence:
  index scan at 9317 rows). No Flyway migration was needed; V1 remains untouched.
- The database is not the bottleneck at any tested rate: DB execution time ~0.1–0.2 ms
  per lookup vs ~2–3 ms total request latency (rest: HTTP + Tomcat + serialization).

## 4a. Decision gate outcome (P4 → P5)

Per the development plan, P5 was to start **only if** the baseline showed the redirect
lookup as a bottleneck. Measured outcome: the lookup is **not** a bottleneck (p95 2.6 ms
vs 50 ms target; 1000 req/s with 0 dropped iterations; pool and DB idle-ish).
**Gate outcome: not justified.**

The project owner explicitly chose to implement P5 regardless of the gate outcome
(recorded here per NFR-11). The cache is therefore implemented and validated in P5/P6
with its own before/after evidence below, and can be disabled via
`shortly.cache.redirect.enabled=false` to reproduce the baseline behavior.

## 5. Measured after Phase 1.0 changes (cache enabled)

Status: **measured 2026-12-02** (commit `22cc1dc`; same machine, same scenario
parameters as section 3; app restarted with the cache build; same warm-up procedure).
Cache configuration: enabled, ttl = 5m, max-size = 10000.

### 5.1 Redirect scenario — baseline vs cache enabled

| Target rate | Baseline p50/p95/p99 | Cache-enabled p50/p95/p99 | Δ p50 | Δ p95 | Δ p99 |
|-------------|----------------------|---------------------------|-------|-------|-------|
| 200 req/s | 2.36 / 2.91 / 3.66 ms | 1.37 / 1.83 / 3.09 ms | −42 % | −37 % | −16 % |
| 500 req/s | 2.13 / 2.53 / 3.17 ms | 1.19 / 1.40 / 1.82 ms | −44 % | −45 % | −43 % |
| 1000 req/s | 2.19 / 2.60 / 3.70 ms | 1.13 / 1.31 / 1.74 ms | −48 % | −50 % | −53 % |

- All cache-enabled runs: checks 100 % (one transport-level failure at 1000/s,
  `http_req_failed` rate 0.002 %), dropped iterations 0.
- Cache evidence from Prometheus during the post-cache window: `cache_gets_total`
  **107817 hits / 173 misses (99.8 % hit rate)**, `cache_evictions_total` 0, HikariCP
  max active connections 1 (baseline: 2) — consistent with 0 queries on a hit
  (docs/architecture.md §10).

### 5.2 Create scenario

Not re-run with the cache: the create path is intentionally uncached (FR-P3); the
baseline in section 3.2 remains the current reference.

Comparison runs repeated the same scenario parameters and environment as the baseline;
the cache configuration is recorded above. Raw k6 JSON summaries for every run are
written to `perf/results/` (gitignored).
