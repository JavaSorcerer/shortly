# Shortly — Performance Report & Runbook (Phase 1.0)

Version: 0.1 | Date: 2026-12-02 | Status: In progress (baseline pending)

This document is the single place for performance evidence for Phase 1.0
(docs/requirements.md FR-P1, FR-P4; docs/development-plan.md §2a tasks P3–P6).

Rules (AGENTS.md, NFR-11):

- No number is written here without an actual measurement.
- Every result block records: date, environment, application configuration, scenario
  parameters.
- Values are labeled `measured baseline`, `measured after <change>`, or `target`.
  Targets are never presented as achievements.

## 1. Test environment

To be recorded with the first baseline run. Template:

| Item | Value |
|------|-------|
| Date / time | — |
| Host hardware (CPU, cores, RAM) | — |
| OS | Windows (dev machine) |
| Docker / containers | PostgreSQL 17 via docker-compose (dev) or Testcontainers (tests) |
| JDK / JVM options | Java 21, defaults |
| Application build | `mvnw verify`-verified commit `<hash>` |
| App configuration | defaults from `application.properties` (+ any phase changes, listed) |
| k6 version | — |
| k6 → app network | localhost |

Known limitation: results are measured on developer hardware against a local
PostgreSQL. They are valid for **relative** comparisons (before/after a change) and
order-of-magnitude sanity checks, not as absolute production capacity figures.

## 2. k6 scenarios

Planned artifacts (created in task P3, run in P4):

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

Status: **pending** — to be filled by task P4. Nothing has been measured yet; the
values below are empty placeholders, not claims.

### 3.1 Redirect scenario

| Metric | Value |
|--------|-------|
| Throughput (req/s) | — |
| p50 | — |
| p95 | — |
| p99 | — |
| Error rate | — |
| Scenario parameters (rate, duration, VUs) | — |

Draft reference target only (NFR-01, never verified): p95 ≤ 50 ms. This target is
evaluated **against** the measured baseline, not assumed.

### 3.2 Create scenario

| Metric | Value |
|--------|-------|
| Throughput (req/s) | — |
| p50 | — |
| p95 | — |
| p99 | — |
| Error rate | — |
| Scenario parameters | — |

## 4. Database access-path review (FR-P4)

Status: pending (task P4). Planned checks and expected outcomes — to be confirmed with
actual evidence, not assumed:

| Check | Method | Expected (to verify) |
|-------|--------|----------------------|
| Redirect SQL | Hibernate SQL logging or datasource-proxy | single `SELECT … FROM short_link … WHERE id=? AND deleted_at IS NULL` |
| Queries per redirect request | query count logging | exactly 1 |
| Execution plan | `EXPLAIN (ANALYZE, BUFFERS)` on the redirect query | PK index scan (+ filter), no seq scan |
| Indexes | `\di` / `pg_indexes` | PK only; sufficient for the only hot query |
| HikariCP | actuator metrics + baseline run behavior | default pool (10); adequate for local baseline or first tuning candidate |

Findings and any resulting changes are recorded here when made. Schema changes require
a new Flyway migration and are expected to be unnecessary in this phase.

## 5. Measured after Phase 1.0 changes

To be filled by task P6 (post-cache comparison, if the P4 gate approves the cache):

| Metric | Baseline | After change | Delta |
|--------|----------|--------------|-------|
| redirect p50 | — | — | — |
| redirect p95 | — | — | — |
| redirect p99 | — | — | — |
| throughput | — | — | — |
| error rate | — | — | — |

Comparison runs must repeat the same scenario parameters and environment section as
the baseline; the cache configuration used is recorded alongside the numbers.
