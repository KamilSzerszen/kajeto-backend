# Kajeto backend

[![CI](https://github.com/KamilSzerszen/kajeto-backend/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/KamilSzerszen/kajeto-backend/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6db33f)
![Line coverage 98%](https://img.shields.io/badge/line%20coverage-98%25-brightgreen)

Backend for a mobile app for tradespeople: clients, jobs, payments and shopping lists. It is built as a production-style microservice system and doubles as a portfolio project: every decision is recorded as an [ADR](docs/adr).

> Kajeto (from "kajet", a tradesperson's job notebook) is the product name since 2026-11-15; earlier commits and ADR history use the working name "Fachowcy".

**Works today (stage 1 done):** clients, jobs with a status workflow, payments with "To collect", shopping lists with an "in the shop" view, a thin web client. **Planned:** receipts and photos, notifications, offline sync (see [Roadmap](#roadmap)).

## In 60 seconds

- **Microservices behind a gateway, real auth.** Spring Cloud Gateway in front of `jobs-service`; Keycloak (OAuth2/OIDC, JWT) validated at the gateway and again in the service. See [ADR-0001](docs/adr/0001-architecture-style.md), [ADR-0003](docs/adr/0003-authentication.md).
- **Tenant isolation you can't forget.** Every row has an `owner_id` taken from the token's `sub`; other people's data answers **404, not 403**; every resource has an isolation test ([`PaymentIsolationIT`](jobs-service/src/test/java/pl/kajeto/jobs/web/PaymentIsolationIT.java)); an ArchUnit rule bans repository calls without an owner, and the rule itself is tested against deliberately bad code ([`TenantIsolationRulesTest`](jobs-service/src/test/java/pl/kajeto/jobs/architecture/TenantIsolationRulesTest.java)). See [ADR-0008](docs/adr/0008-multi-tenancy.md).
- **Data model ready for offline.** Client-generated UUIDs, `version` with **409** on a stale write (optimistic locking), soft delete that cascades from a job to its payments and shopping items. See [ADR-0010](docs/adr/0010-offline-ready-data-model.md), [`JobDeleteCascadeIT`](jobs-service/src/test/java/pl/kajeto/jobs/web/JobDeleteCascadeIT.java).
- **Money done properly.** `BigDecimal` / `NUMERIC(12,2)`, "to pay" never negative with the overpayment as its own field, and "To collect" computed by the database in one query. See [ADR-0009](docs/adr/0009-money.md), [ADR-0012](docs/adr/0012-payments-and-overpayment.md).
- **Job statuses as an explicit rule table.** Allowed transitions live in one place ([`JobStatus`](jobs-service/src/main/java/pl/kajeto/jobs/domain/JobStatus.java)), anything else is a 409. See [ADR-0011](docs/adr/0011-job-status-transitions.md).
- **Numbers from the actual build** (`./mvnw verify`, 2026-12-06): jobs-service 187 unit + 71 integration tests (Testcontainers/PostgreSQL), gateway 2 + 5, line coverage 98.0% in jobs-service (853 of 870 lines) and 87.5% in the gateway, 12 ADRs. CI runs the same command.

<p>
  <img src="https://raw.githubusercontent.com/KamilSzerszen/kajeto-web/main/docs/screens/1-start.png" width="220" alt="Start screen">
  <img src="https://raw.githubusercontent.com/KamilSzerszen/kajeto-web/main/docs/screens/3-zlecenie.png" width="220" alt="Job with payments">
  <img src="https://raw.githubusercontent.com/KamilSzerszen/kajeto-web/main/docs/screens/4-zakupy.png" width="220" alt="Shopping list, in the shop">
</p>

Screens of the thin PWA client: start, a job, the shopping list. Code and tests in [kajeto-web](https://github.com/KamilSzerszen/kajeto-web).

## How this project is built

I design and build Kajeto with AI pair programming (Claude Code). I own the product scope, the architecture and every decision (recorded as ADRs); each change starts as a written plan I approve and ends as a PR I review. AI speeds up the implementation; the guardrails keep it honest: ArchUnit rules (tested against deliberately bad code), a JaCoCo gate that fails the build below 80% line coverage, and tenant isolation tests on every resource. Once, in PR #17, we deliberately removed the owner_id filter from the queries to check the isolation tests: 6 tests failed on the single lookup and 4 on the list (https://github.com/KamilSzerszen/kajeto-backend/pull/17).

## Architecture (C4, container level)

```mermaid
flowchart LR
  app["kajeto-web<br/>React PWA, Keycloak PKCE"] -->|HTTPS, JWT| gw["api-gateway<br/>Spring Cloud Gateway"]
  gw -->|/api/v1/**| jobs["jobs-service<br/>Spring Boot"]
  gw -. rate limit .-> redis[("Redis")]
  gw -. JWKS .-> kc["Keycloak<br/>OAuth2 / OIDC"]
  jobs -. JWKS .-> kc
  jobs --> pg[("PostgreSQL<br/>db per service")]
  jobs -. later: events .-> kafka[["Kafka (KRaft)"]]
  docs["documents-service (stage 2)"] -.-> minio[("MinIO / S3")]
  docs -.-> kafka
  notif["notification-service (stage 2)"] -.-> kafka
```

Dashed elements are present in `docker-compose` or planned, but not used by code yet. The web client is in [KamilSzerszen/kajeto-web](https://github.com/KamilSzerszen/kajeto-web) (Keycloak client `kajeto-web`, calls the gateway through a Vite proxy).


## Tech stack

Java 21, Spring Boot 3.5, Spring Cloud Gateway, Spring Security (OAuth2 resource server), Spring Data JPA, Flyway, springdoc OpenAPI, PostgreSQL 16, Redis 7, Kafka (KRaft), MinIO (S3), Keycloak 26, Maven (multi-module), Jib, JUnit 5, AssertJ, Mockito, Testcontainers, ArchUnit, JaCoCo (80% line coverage enforced), Spotless (google-java-format), GitHub Actions.

## Modules

| Module | Purpose |
|---|---|
| `api-gateway` | single entry point: JWT validation, rate limiting (Redis), correlation id, routing |
| `jobs-service` | tradesperson's data: clients, jobs, payments, shopping lists. Also `GET /api/v1/jobs/ping` (role `OWNER`) |
| `common-events` | event contracts shared by services (empty for now) |

## Features

Full endpoint tables, rules and status transitions: **[docs/api.md](docs/api.md)**.

- **Clients:** add, search by name or phone, edit with `version`, soft delete; phone numbers normalized.
- **Jobs:** for one of your clients, with a status workflow, price, deposit, `paidTotal`, `toPay` and `overpaid`; deleting a job deletes its payments and shopping items too.
- **Payments:** per job, plus the **"To collect"** summary (what is still owed on non-cancelled jobs, and from how many clients).
- **Shopping lists:** items per job or loose, an **"in the shop"** list over all jobs with a store filter, one-call tick-off.

Try it: run the stack (below), open [`http/etap1.http`](http/etap1.http) in IntelliJ (steps 1 to 44 are the whole stage 1 scenario, including isolation checks with a second user), or use Swagger UI.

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

- ✅ 0 skeleton (build, infrastructure, auth, gateway, CI)
- ✅ 1 domain: clients, jobs, payments, shopping lists
- ✅ thin web client (PWA) in [kajeto-web](https://github.com/KamilSzerszen/kajeto-web)
- 2 receipts and photos (MinIO), notifications, outbox + Kafka
- 3 offline sync, Redis, resilience · 4 observability and Kubernetes · 5 workforce and reporting
