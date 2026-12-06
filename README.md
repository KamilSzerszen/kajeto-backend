# Kajeto backend

Backend for a mobile app for tradespeople (jobs, customers, payments, receipts, offline-first sync). It is built as a production-style microservice system and doubles as a portfolio project: every decision is recorded as an [ADR](docs/adr).

> Kajeto (from "kajet", a tradesperson's job notebook) is the product name since 2026-11-15; earlier commits and ADR history use the working name "Fachowcy".

> Status: **stage 0**, the production skeleton (build, infrastructure, auth, gateway, first service, tests, CI). No business features yet.

## Architecture (C4, container level)

```mermaid
flowchart LR
  app["Mobile app / client"] -->|HTTPS, JWT| gw["api-gateway<br/>Spring Cloud Gateway"]
  gw -->|/api/v1/jobs/**| jobs["jobs-service<br/>Spring Boot"]
  gw -. rate limit .-> redis[("Redis")]
  gw -. JWKS .-> kc["Keycloak<br/>OAuth2 / OIDC"]
  jobs -. JWKS .-> kc
  jobs --> pg[("PostgreSQL<br/>db per service")]
  jobs -. later: events .-> kafka[["Kafka (KRaft)"]]
  docs["documents-service (stage 2)"] -.-> minio[("MinIO / S3")]
  docs -.-> kafka
  notif["notification-service (stage 2)"] -.-> kafka
```

Dashed elements are present in `docker-compose` or planned, but not used by code yet.

A thin web client (PWA) lives in a separate repo: [KamilSzerszen/kajeto-web](https://github.com/KamilSzerszen/kajeto-web) (Keycloak client `kajeto-web`, calls the gateway through a Vite proxy).

## Tech stack

Java 21, Spring Boot 3.5, Spring Cloud Gateway, Spring Security (OAuth2 resource server), Spring Data JPA, Flyway, springdoc OpenAPI, PostgreSQL 16, Redis 7, Kafka (KRaft), MinIO (S3), Keycloak 26, Maven (multi-module), Jib, JUnit 5, AssertJ, Mockito, Testcontainers, ArchUnit, JaCoCo (80% line coverage enforced), Spotless (google-java-format), GitHub Actions.

## Modules

| Module | Purpose |
|---|---|
| `api-gateway` | single entry point: JWT validation, rate limiting (Redis), correlation id, routing |
| `jobs-service` | tradesperson's data: clients and jobs (stage 1, see [Features](#features)); payments and shopping lists follow. Also `GET /api/v1/jobs/ping` (role `OWNER`) |
| `common-events` | event contracts shared by services (empty for now) |

## Features

**Stage 1 is complete:** clients, jobs, payments and shopping lists. Next come documents and notifications (stage 2).

**Clients** (`/api/v1/clients`, role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/clients` | add a client (optional client-generated `id` for offline apps) |
| `GET` | `/api/v1/clients/{id}` | read one |
| `PUT` | `/api/v1/clients/{id}` | replace; must carry the `version` you last saw |
| `DELETE` | `/api/v1/clients/{id}` | soft delete |
| `GET` | `/api/v1/clients?q=&page=&size=&sort=` | search by name or phone, paged (`size` ≤ 100), sort by `name`, `createdAt`, `updatedAt` |

Rules worth knowing:
- **Data isolation.** Every row has an `owner_id` (the `sub` of the token). A tradesperson sees, changes and deletes only their own clients; someone else's client answers **404**, the same as a missing one, so the API never reveals that an id exists. See [ADR-0008](docs/adr/0008-multi-tenancy.md).
- **409 on a stale `version`** (optimistic locking): two devices editing the same client cannot silently overwrite each other.
- **Soft delete:** a deleted client disappears from the API (404, not in lists) but the row stays, which offline synchronization needs.
- Phone numbers: 9 digits with an optional `+48`, spaces and hyphens allowed, stored as `+48XXXXXXXXX`.
- Errors are RFC 7807 Problem Details; validation errors (400) list the failing fields.

**Jobs** (`/api/v1/jobs`, role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/jobs` | add a job for one of your clients (starts as `PLANNED`; optional client-generated `id`) |
| `GET` | `/api/v1/jobs/{id}` | read one, with `clientName`, `paidTotal`, `toPay` and `overpaid` |
| `PUT` | `/api/v1/jobs/{id}` | replace the editable fields (not the status); must carry the `version` you last saw |
| `POST` | `/api/v1/jobs/{id}/status` | change the status (`{"status": "...", "version": n}`) |
| `DELETE` | `/api/v1/jobs/{id}` | soft delete |
| `GET` | `/api/v1/jobs?status=&q=&page=&size=&sort=` | filter by status, search by job title or client name, paged (`size` ≤ 100), sort by `createdAt` (default, newest first), `title`, `status`, `plannedStart`, `plannedEnd`, `updatedAt` |

Status transitions (anything else is a **409**):

| From | To |
|---|---|
| `PLANNED` | `IN_PROGRESS`, `CANCELLED` |
| `IN_PROGRESS` | `DONE`, `CANCELLED`, `PLANNED` (put on hold) |
| `DONE` | `IN_PROGRESS` (fixes after hand-over) |
| `CANCELLED` | `PLANNED` (restored) |

Rules worth knowing:
- The client of a job must be one of **your** clients; someone else's client answers 404, like everywhere. A client that still has jobs cannot be deleted (409).
- Amounts are PLN with two decimals: `agreedPrice` (default `0.00`) and `deposit` (default `0.00`, never above the price). The deposit counts as a payment: `paidTotal = deposit + payments`, `toPay = max(0, agreedPrice - paidTotal)`; an overpayment shows `toPay = 0.00` and the surplus in `overpaid` (never a negative amount). See [ADR-0012](docs/adr/0012-payments-and-overpayment.md).
- **Deleting a job deletes its payments and shopping items too** (all soft, in one transaction), so nothing is left orphaned: the "in the shop" list and "To collect" never show leftovers of a deleted job. There is no undo in the API.
- An empty `address` is filled from the client's address **at that moment** (a copy: changing the client's address later does not rewrite old jobs). `plannedStart` must not be after `plannedEnd`.

**Payments** (role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/jobs/{jobId}/payments` | add a payment (`amount` > 0, optional `paidOn` = today by default, not in the future, `kind` `ADVANCE`/`PAYMENT`, optional client-generated `id`) |
| `GET` | `/api/v1/jobs/{jobId}/payments` | the job's payments, oldest first |
| `GET` | `/api/v1/payments/{id}` | read one |
| `PUT` | `/api/v1/payments/{id}` | replace; must carry the `version` you last saw (the job cannot change) |
| `DELETE` | `/api/v1/payments/{id}` | soft delete |
| `GET` | `/api/v1/payments/summary` | **"To collect"**: `toCollect` (what is still owed on jobs that are not cancelled) and `clientsCount` |

Payments follow the same rules as everything else: a payment of someone else, or one for someone else's job, answers **404**; a stale `version` answers **409**; deleting is soft. Every payment row carries its own `owner_id`, so no query needs a join to know whose money it is. The sums are computed by the database, not in a Java loop.

**Shopping lists** (role `OWNER`, through the gateway):

| Method | Path | What |
|---|---|---|
| `POST` | `/api/v1/shopping-items` | add an item (`name`; optional `quantity` > 0, `unit`, `store` as plain text, `jobId`, client-generated `id`); a new item is never bought |
| `GET` | `/api/v1/jobs/{jobId}/shopping-items` | the list of one job, not bought first |
| `GET` | `/api/v1/shopping-items?store=&page=&size=&sort=` | **"in the shop"**: everything not bought yet over all jobs, optional store filter (whole name, any case), paged (`size` ≤ 100), sort by `store`+`name` (default), `name`, `store`, `createdAt`, `updatedAt` |
| `GET` | `/api/v1/shopping-items/{id}` | read one |
| `PUT` | `/api/v1/shopping-items/{id}` | replace the fields (and the job, or detach it); must carry the `version` |
| `PATCH` | `/api/v1/shopping-items/{id}` | tick off or put back: `{"bought": true, "version": n}` |
| `DELETE` | `/api/v1/shopping-items/{id}` | **soft** delete (offline synchronization must learn what disappeared) |

The job is optional, but if given it must be yours (someone else's job answers 404). The store is just text; suggestions of known stores are the app's job. Same rules as everywhere: 404 for other people's data, 409 on a stale `version`.

Try it: run the stack (below), open [`http/etap1.http`](http/etap1.http) in IntelliJ (clients, jobs, payments, shopping lists and the isolation checks with a second user `dev-owner-2`; steps 1 to 44 are the whole stage 1 scenario, run them in order), or use Swagger UI.

## Run locally

Requirements: JDK 21+, Docker (Docker Desktop), no other tools (Maven Wrapper is included).

```bash
# 1. dev-only configuration (all values are throw-away dev credentials)
cp .env.example .env

# 2. build the code, run all tests, build Docker images
./mvnw verify
./mvnw -pl jobs-service,api-gateway -am -DskipTests package jib:dockerBuild

# 3. start infrastructure and the apps
docker compose --profile apps up -d
docker compose --profile apps ps        # wait until everything is "healthy"

# optional: Kafka UI on http://localhost:8085
docker compose --profile tools up -d kafka-ui
```

Infrastructure only (run services from the IDE): `docker compose up -d`.

| What | URL |
|---|---|
| API gateway | http://localhost:8080 |
| jobs-service (direct) | http://localhost:8081 |
| Swagger UI | http://localhost:8081/swagger-ui/index.html |
| Keycloak admin | http://localhost:8180 (admin credentials in `.env`) |
| MinIO console | http://localhost:9001 |
| Kafka UI (profile `tools`) | http://localhost:8085 |

If Maven fails with a certificate error (`PKIX path building failed`) behind a corporate proxy or antivirus on Windows, run it with `MAVEN_OPTS="-Djavax.net.ssl.trustStoreType=Windows-ROOT"`.

## Get a test token and call the API

The realm `kajeto` (dev only) has three users, all with password `dev-only-password`: `dev-owner` and `dev-owner-2` (role `OWNER`, two separate tradespeople for isolation checks) and `dev-worker` (role `WORKER`). A realm import only happens on the first start of Keycloak; after any change to the realm file run `docker compose down -v` (recreates the volumes) to pick it up. The dev realm keeps SSO sessions for 7 days and has "Remember me" on.

```bash
TOKEN=$(curl -s -d grant_type=password -d client_id=kajeto-app \
  -d username=dev-owner -d password=dev-only-password \
  http://localhost:8180/realms/kajeto/protocol/openid-connect/token | jq -r .access_token)

curl -i http://localhost:8080/api/v1/jobs/ping                                   # 401
curl -i -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/jobs/ping  # 200 {"status":"ok",...}
```

With the `dev-worker` token the same call returns `403`.

## Quality gates

`./mvnw verify` runs unit tests (Surefire), integration tests with Testcontainers (Failsafe, needs Docker), ArchUnit architecture rules, JaCoCo (fails below 80% line coverage per module) and Spotless (formatting check; fix with `./mvnw spotless:apply`). The same command runs in CI.

## Decisions

See [docs/adr](docs/adr): 0001 architecture style, 0002 message broker, 0003 authentication, 0004 deployment, 0005 versions, 0006 data stores, 0007 repository layout, 0008 multi-tenancy, 0009 money, 0010 offline-ready data model, 0011 job status transitions, 0012 payments and overpayment.

## Roadmap

0 skeleton (this) · 1 jobs domain · 2 documents and notifications, outbox · 3 offline sync, Redis, resilience · 4 observability and Kubernetes · 5 workforce and reporting.
