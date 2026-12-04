# spring-service-blueprint

[![CI](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)

A production-shaped Spring Boot service I use as the starting point for backend projects. It isn't a "hello world".
It already has the parts a real service needs on day one: a migrated Postgres schema, a Redis read-through cache,
a distributed rate limiter, request tracing, consistent errors, metrics with a Grafana dashboard, integration tests
against real containers, and a load test that runs in CI.

**Stack:** Java 17 · Spring Boot 4 · PostgreSQL 17 · Redis 7 · Flyway · Micrometer/Prometheus · Grafana · Testcontainers · k6 · Docker · GitHub Actions

---

## Problem

<!-- TEMPLATE: in a project built on this base, replace this with 3-4 sentences: what problem, for whom, and why it is hard. -->

Every backend service ends up rebuilding the same foundation, and the shortcuts taken there (no migrations, a
cache that takes the API down with it, rate limits that only work on one instance, no numbers on how fast it is)
are the ones that hurt in production. This repo gets that foundation right once, and keeps the sample domain
(`items`) small enough to swap out.

## Architecture

```mermaid
flowchart LR
    client([Client / k6]) -->|HTTP| filter[RequestIdFilter<br/>X-Request-Id → MDC]
    filter --> rl{RateLimitInterceptor}
    rl -->|INCR+EXPIRE, Lua| redis[(Redis 7)]
    rl -->|429 + Retry-After| client
    rl --> ctrl[ItemController]
    ctrl --> svc[ItemService<br/>@Cacheable / @CachePut / @CacheEvict]
    svc -->|cache| redis
    svc -->|JPA, Flyway-managed schema| pg[(PostgreSQL 17)]
    app[[/actuator/prometheus]] --> prom[Prometheus] --> graf[Grafana]
```

| Endpoint | What it does |
|---|---|
| `POST /api/v1/items` | Create, returns `201` + `Location` |
| `GET /api/v1/items/{id}` | Read-through cached in Redis (60s TTL) |
| `GET /api/v1/items?page=&size=` | Paged list, `size` capped at 100 |
| `PUT /api/v1/items/{id}` | Update with optimistic locking (`409` on concurrent write) |
| `DELETE /api/v1/items/{id}` | Delete and evict from cache |
| `GET /actuator/health`, `/actuator/prometheus` | Probes and metrics (never rate-limited) |

## Design decisions and trade-offs

| Decision | Why | Cost / what I'd change at scale |
|---|---|---|
| **Rate limiter in Redis, INCR+EXPIRE in one Lua script** | Works across many app instances. The script is atomic, so a key can never be left without a TTL. | Fixed window allows up to 2× the limit across a window boundary. A sliding-window log or token bucket fixes that at more Redis cost. |
| **Rate limiter fails open** if Redis is down | Losing rate limiting for a few minutes is better than a full outage of a read API. Counted in `ratelimit_fail_open_total`. | A payments or login endpoint should **fail closed** instead. |
| **Cache errors fall back to Postgres** (`CacheErrorHandler`) | The cache is an optimisation, not the source of truth. Redis down → slower, still correct. | A failed evict can serve stale data for up to the 60s TTL. The TTL bounds it. |
| **Limit by socket address, not `X-Forwarded-For`** | Clients can forge that header. | Behind a load balancer, set `server.forward-headers-strategy` so the real client IP is used. |
| **Optimistic locking (`@Version`)** | No lost updates without holding row locks. | Under heavy contention on one row, clients see more `409`s and must retry. |
| **Flyway + `ddl-auto: validate`** | The schema is versioned and reviewed. Hibernate never changes it, it only checks it. | Every schema change needs a migration file. |
| **RFC 9457 problem+json for all errors** | Clients parse one error shape. Internals never leak. | None worth noting. |
| **Untrusted `X-Request-Id` is replaced** unless it matches `[A-Za-z0-9._-]{1,64}` | Stops log-line injection through a header. | None worth noting. |

## Failure modes

| What breaks | What happens | Where you see it |
|---|---|---|
| Redis down | Reads go to Postgres. Rate limiting is off (fail-open). API stays up. | `cache_errors_total`, `ratelimit_fail_open_total`, Grafana "Degraded mode" panel |
| Postgres down | Requests fail with `500` problem+json after a 2s pool timeout. Readiness probe goes `DOWN`. | `/actuator/health/readiness`, error-rate panel |
| Traffic spike from one client | That client gets `429` + `Retry-After`. Other clients are unaffected. | "Rate-limited (429)" panel |
| Two writers update one row | The second gets `409 Conflict`. Nothing is silently overwritten. | Response status |

## Performance

<!-- TEMPLATE: fill in from the "Load test (k6)" job summary in GitHub Actions, or from a local run. Never estimate. -->

Load test: `loadtest/items.js` sends 70% single reads, 10% list reads and 20% writes, at a target arrival rate of 300 req/s
(an open model, so a slow server can't hide latency by receiving fewer requests).

| Setup | Load | Requests | p50 | p95 | p99 | Errors |
|---|---|---|---|---|---|---|
| 1 app container (2 CPU / 1 GB), GitHub-hosted runner, CI run on 2026-12-04 | held at 300 req/s for 1 min (242 req/s averaged over the whole run, including ramp-up and ramp-down) | 24,499 | 0.54 ms | 1.98 ms | 3.41 ms | 0% |

By request type: read p95 **1.73 ms** (mostly served from the Redis cache), write p95 **2.24 ms** (Postgres insert).

What these numbers do and don't show: at 300 req/s the service is far from its limit. Latency stays in single-digit
milliseconds, so this is a baseline, not a maximum. k6 runs on the same machine as the app, so there is no network
latency in these numbers. Every CI run re-measures and fails if the error rate reaches 1%, read p95 reaches 100 ms, or write p95 reaches 200 ms.

## Run it

You need Docker. Java is only needed to run tests outside Docker.

```bash
docker compose up -d --build          # app :8080, Grafana :3000, Prometheus :9090
curl -X POST localhost:8080/api/v1/items -H 'Content-Type: application/json' \
     -d '{"name":"notebook","priceCents":24900}'
curl localhost:8080/api/v1/items/1
```

Grafana's **Service overview** dashboard (http://localhost:3000) opens without a login.

```bash
./mvnw verify                         # unit + Testcontainers integration tests (needs Docker for the latter)
docker run --rm -i --network host grafana/k6 run - < loadtest/items.js   # load test (Linux; on Mac/Windows use BASE_URL=http://host.docker.internal:8080)
RATE_LIMIT_PER_MINUTE=5 docker compose up -d app                         # see 429s in action
```

## Project layout

```
src/main/java/.../blueprint
├── item/                 # sample domain: entity, repository, service (caching), controller, DTOs
└── common/
    ├── cache/            # @EnableCaching + fail-safe CacheErrorHandler
    ├── error/            # problem+json exception handling
    ├── ratelimit/        # Redis Lua rate limiter + MVC interceptor
    └── web/              # request-id filter, MVC config
src/main/resources/db/migration   # Flyway migrations
ops/                      # Prometheus scrape config, Grafana datasource + dashboard
loadtest/                 # k6 scripts
.github/workflows/ci.yml  # build + integration tests, then k6 load test with results in the job summary
```

## Using this as a base for a new project

1. Copy the repo, then rename the package and `artifactId`.
2. Replace `item/` with the new domain, and add `V2__...sql` migrations.
3. Update the k6 mix in `loadtest/` to match the new hot paths.
4. Rewrite **Problem**, **Architecture**, **Design decisions** and **Performance** above. Keep the sections, and keep the numbers real.

## License

MIT
