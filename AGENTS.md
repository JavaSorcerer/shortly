# AGENTS.md — Shortly

## Project Overview

Shortly is a high-performance URL shortener built with Java and Spring Boot.

The project is developed as a modular monolith. Its primary performance-critical operation is URL redirection.

In the docs folder we have documentation of project. You should rely on these and update docs accordingly to changes that you're doing.

## Technology Stack

- Java 21
- Spring Boot 4.x
- Spring MVC
- Spring Data JPA
- PostgreSQL
- Flyway
- Maven
- JUnit 5
- Mockito
- Testcontainers
- Docker Compose

Caffeine, Micrometer/Prometheus, Grafana and k6 are approved for the current
Performance & Observability phase (docs/requirements.md, Phase 1.0). Redis and Kafka
remain future development stages. Do not introduce any dependency that is not listed
here or explicitly requested.

## Performance Reporting Rules

- Never record, claim or publish performance numbers without an actual measurement.
- Always label performance values explicitly as "measured baseline" or "target".
- Record the test environment (hardware, OS, database setup) with every baseline.

## Architecture Decisions

1. Use Spring MVC, not WebFlux.
2. Use a modular monolith architecture.
3. PostgreSQL is the primary source of truth.
4. Generate IDs using PostgreSQL Sequence.
5. Encode numeric IDs using Base62.
6. Do not store short codes in the database. They must be derived from database IDs.
7. Use Spring Data JPA for persistence.
8. Use Flyway for database migrations.
9. Separate link management and redirect responsibilities.
10. Keep business logic out of controllers and repositories.

## Code Quality Rules

- Follow standard Java naming conventions.
- Prefer constructor injection.
- Keep classes focused on a single responsibility.
- Prefer immutable DTOs where appropriate.
- Use Bean Validation for request validation.
- Avoid unnecessary abstractions and premature optimization.
- Do not introduce dependencies without a clear reason.
- Do not use field injection.
- Do not suppress compiler warnings without justification.
- Do not catch exceptions without handling or translating them appropriately.
- Use explicit transaction boundaries.
- Avoid exposing JPA entities through REST controllers.

## Testing Rules

- Write unit tests for business logic.
- Write unit tests for Base62 encoding and decoding.
- Use Testcontainers for PostgreSQL integration tests.
- Do not use H2 as a substitute for PostgreSQL integration tests.
- Test both successful and failure scenarios.
- Run the relevant Maven tests after implementation.
- Never claim tests passed unless they were actually executed successfully.

## Database Rules

- All schema changes must be implemented through Flyway migrations.
- Never modify an already applied migration.
- Use appropriate database constraints.
- Use PostgreSQL-compatible SQL.
- Do not rely on sequential IDs being gapless.

## Development Workflow

For every non-trivial task:

1. Inspect the existing project.
2. Identify relevant files and dependencies.
3. Explain the proposed implementation plan.
4. Wait for approval before making changes when planning is requested.
5. Implement only the requested scope.
6. Run relevant tests.
7. Review the final diff.
8. Report modified files, design decisions and test results.

## Important Constraints

- Do not implement future development stages prematurely.
- Do not introduce microservices.
- Do not add authentication. The frontend lives in the separate `shortly-front` project;
  in this backend only CORS for `/api/**` (`shortly.cors.allowed-origins`,
  docs/architecture.md §6c) is allowed for it.
- Do not change architectural decisions without explicit approval.
- If a requirement is ambiguous, ask before making significant assumptions.

## Current Project Scope

The initial MVP includes:

- Creating short links.
- Redirecting using short codes.
- Retrieving link information.
- Deleting short links.
- URL validation.
- Expiration support.
- Base62 ID encoding and decoding.
- Consistent error responses.

The current phase (Phase 1.0 — Performance & Observability) adds:

- k6 load testing (redirect + create scenarios) and a measured performance baseline.
- Actuator + Micrometer metrics with a Prometheus endpoint and a Grafana dashboard.
- Caffeine caching of redirect lookups, justified by baseline measurements.
- Database access-path inspection (SQL, query plans, indexes, HikariCP), changes only
  when justified by evidence.

Out of scope: Kafka/click analytics, Redis, custom short codes, authentication, web UI
served by the backend, rate limiting, batch API, QR codes, microservices, Kubernetes,
distributed tracing, background cleanup, and any new business functionality.

The browser UI is developed separately in `shortly-front`. The only backend support for
it is the CORS configuration for `/api/**` (docs/requirements.md §3.6).