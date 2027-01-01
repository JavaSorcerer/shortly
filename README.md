# Shortly ⚡

> Fast and simple URL shortener built with Java & Spring Boot.

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.2-brightgreen)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-blue?logo=postgresql&logoColor=white)
![Status](https://img.shields.io/badge/stage-MVP-yellow)

> [!WARNING]
> **MVP stage** — core features are done and tested; caching, analytics, and auth are
> planned (see [docs/development-plan.md](docs/development-plan.md)).

## How it works

Short codes are never stored: each link gets a numeric ID from a PostgreSQL sequence,
and the code is that ID encoded in Base62. A redirect is a single primary-key lookup.

## API

| Method | Path                   | Purpose             | Success |
|--------|------------------------|---------------------|---------|
| POST   | `/api/v1/links`        | Create a short link | `201` + `Location` |
| GET    | `/api/v1/links/{code}` | Link info           | `200` |
| DELETE | `/api/v1/links/{code}` | Soft delete         | `204` |
| GET    | `/{code}`              | Redirect            | `302` + `Location` |

## Usage

```bash
# create
curl -X POST http://localhost:8080/api/v1/links \
  -H "Content-Type: application/json" \
  -d '{"url": "https://example.com/articles/java-21"}'
# → 201 {"id":125, "shortCode":"21", "shortUrl":"http://localhost:8080/21", "status":"ACTIVE", ...}

# redirect
curl -i http://localhost:8080/21
# → 302 Found, Location: https://example.com/articles/java-21

# info
curl http://localhost:8080/api/v1/links/21

# delete
curl -X DELETE -i http://localhost:8080/api/v1/links/21   # → 204
```

Errors use RFC 7807 (`application/problem+json`): 400 invalid input,
404 unknown/malformed/deleted code, 410 expired link.

## Frontend

The browser client is the separate [`shortly-front`](../shortly-front) project
(React + TypeScript + Vite, dev server `http://localhost:5173`). The backend enables
CORS for `/api/**` from the origins in `shortly.cors.allowed-origins`
(default `http://localhost:5173`); short links themselves stay backend-served.

## Getting started

```bash
docker compose up -d        # PostgreSQL 17
./mvnw spring-boot:run      # serves http://localhost:8080
./mvnw verify               # 78 tests: unit + Web + Testcontainers integration
```

## Tech stack

Java 21 · Spring Boot 4 (MVC, Data JPA, Flyway) · PostgreSQL 17 · Lombok ·
JUnit 5 · Mockito · Testcontainers · Docker Compose

Design documents: [`docs/`](docs/) — requirements, architecture, development plan.
