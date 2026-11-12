# Shortly — Development Plan

Version: 0.1 | Date: 2026-11-12 | Status: Approved draft

## 1. Stages

| Stage | Name | Scope | Status |
|-------|------|-------|--------|
| 0 | Initialization | Spring Boot skeleton, docker-compose (`postgres:17`), Testcontainers configuration | ✅ done |
| 1 | **MVP** | FR-01..FR-04: create, redirect, info, soft delete; URL validation; expiration; error handling; Base62 | 📋 detailed in §2 |
| 2 | Performance & observability | Caffeine cache for hot codes (code → URL), Prometheus + Grafana, k6 load tests, connection pool tuning | draft |
| 3 | Analytics & lifecycle | Click events (Kafka), counters, background cleanup of expired links | draft |
| 4 | Extensions | Redis, custom codes, auth, etc. — only on explicit request | not started |

New dependencies are added only with explicit approval (AGENTS.md rule). No future stage
is implemented prematurely.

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

## 4. Definition of Done

### Stage 1 — MVP

- [ ] FR-01..FR-04 implemented per requirements.md (validation rules, soft delete, error format, API contracts).
- [ ] `mvnw verify` is green: unit + WebMvc + Testcontainers integration tests (Docker daemon available).
- [ ] Base62 unit tests cover encoding/decoding and edge cases.
- [ ] Tests cover all positive and negative scenarios from §3.
- [ ] A clean database comes up using Flyway migrations only; `ddl-auto=validate` passes.
- [ ] Soft delete verified: deleted links invisible on info and redirect; no physical DELETE issued by the application.
- [ ] Errors use a single `application/problem+json` format — including 405/406/415; stack traces and entities are never exposed.
- [ ] AGENTS.md rules respected: logic outside controllers/repositories, constructor injection, explicit transactions, DTOs instead of entities, no unnecessary abstractions or dependencies.
- [ ] Manual curl smoke test performed; diff reviewed; docs consistent with the code.

### Stages 2–4 (baseline DoD, detailed before each stage starts)

- [ ] Stage scope agreed in advance (no premature implementation).
- [ ] New dependencies and architectural decisions explicitly approved.
- [ ] Tests added for all new functionality; `mvnw verify` is green.
- [ ] Migrations: new files only; applied migrations are never modified.
- [ ] Documentation updated; final diff reviewed.
