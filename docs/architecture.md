# Shortly — Architecture (MVP)

Version: 0.1 | Date: 2026-11-12 | Status: Approved draft

## 1. Overall Style: Modular Monolith

A single deployable application, logically divided into modules with explicit boundaries.
Dependency rules between modules:

```
redirect ──▶ link (read-only: LinkQueryService from link.domain)
   ▲
   └── shared (base62, error) ◀── both modules
link ──X── redirect   (no reverse dependency)
```

- The `link` module owns link management (create, read, delete) and owns the table.
- The `redirect` module only redirects; it depends on the link module's domain-layer port
  (`LinkQueryService`), not on its persistence internals.
- The `shared` module depends on nothing domain-specific.
- Business logic lives in services, never in controllers or repositories.
- Harder module isolation (separate port interfaces) is an evolution step, not MVP.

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
│   │   ├── LinkQueryService.java    // read-only port for other modules (find active by id)
│   │   ├── LinkNotFoundException.java
│   │   └── InvalidUrlException.java
│   └── persistence/
│       ├── Link.java                // JPA entity, Lombok @Getter (never leaves the module)
│       └── LinkRepository.java      // Spring Data JPA
├── redirect/                    // redirection (read-only)
│   ├── api/
│   │   └── RedirectController.java  // GET /{code}
│   └── domain/
│       └── RedirectService.java     // decode, lookup via LinkQueryService, expiry check
└── shared/
    ├── base62/
    │   └── Base62Codec.java         // pure encode/decode functions
    └── error/
        └── GlobalExceptionHandler.java  // uniform problem+json responses
```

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
| `RedirectService` | Base62 decode (malformed or non-canonical code → NOT_FOUND), lookup, expiry check; returns FOUND(url) / NOT_FOUND / EXPIRED. Read-only, `@Transactional(readOnly = true)` |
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
    RS->>+LQS: findActiveById(id)  (deleted rows invisible)
    LQS-->>-RS: Link | null
    RS->>RS: check expiresAt
    RS-->>-RC: FOUND(url) | NOT_FOUND | EXPIRED
    RC-->>-C: 302 Location | 404 | 410
```

## 10. Deliberate MVP Limitations

- No cache (Caffeine/Redis), no analytics (Kafka), no metrics (Prometheus/Grafana),
  no k6 — stages 2–3 of the development plan.
- No authentication, no custom codes, no web UI.
- A short code derived from a sequence may collide with a framework-reserved path
  (`/error`, `/actuator`); accepted as a documented limitation, no blocklist in MVP.
- Time is accessed only through an injectable `java.time.Clock` (service layer), keeping
  expiry logic unit-testable.
- Redirects are served from the root path; a code cannot be prefixed, so the application
  context path must stay empty.
