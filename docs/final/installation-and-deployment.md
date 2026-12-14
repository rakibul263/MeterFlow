# Installation, Configuration, and Deployment Guide

This guide documents reproducible local build, test, and single-command Docker Compose deployment instructions verified against [`compose.yaml`](../../compose.yaml), [`.env.example`](../../.env.example), and [`pom.xml`](../../pom.xml).

---

## 1. Prerequisites

| Tool | Required Version | Verification Command |
|---|---|---|
| Java JDK | **21 LTS** | `java -version` |
| Maven | Maven 3.9+ (or `./mvnw` wrapper) | `mvn -version` |
| Docker Engine & Compose | Docker Desktop / Compose v2 (`>= 3.3 GiB` free container RAM recommended) | `docker version && docker compose version` |
| PostgreSQL / Redis (optional non-Docker local run) | PostgreSQL 17, Redis 7 | Only needed if running `local` profile outside Docker |

---

## 2. Environment Variables & Spring Profiles (`C2`)

Configuration is strongly typed across `@Validated` `@ConfigurationProperties` classes (`MeterFlowSecurityProperties`, `MeterFlowPricingProperties`, `MeterFlowBillingProperties`, etc.) and externalized cleanly via [`.env.example`](../../.env.example).

1. Create a local untracked environment file:
   ```bash
   cp .env.example .env
   ```
2. Standard development defaults in `.env.example`:
   - `SPRING_PROFILES_ACTIVE=dev`
   - `SERVER_PORT=8080`
   - `DB_HOST=postgres`, `DB_PORT=5432`, `DB_NAME=meterflow`, `DB_USERNAME=meterflow`, `DB_PASSWORD=meterflow`
   - `DB_POOL_MAX_SIZE=30`, `DB_POOL_MIN_IDLE=5`
   - `REDIS_HOST=redis`, `REDIS_PORT=6379`, `REDIS_TIMEOUT=2s`, `METERFLOW_REDIS_ENABLED=true`
   - `JAVA_OPTS=-Xms256m -Xmx1280m -Duser.timezone=UTC`
3. Production profile overrides (`application-prod.yml`):
   - `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`
   - `REDIS_PASSWORD`
   - `METERFLOW_CORS_ALLOWED_ORIGINS` (strict allowlist)
   - `METERFLOW_JWT_SECRET` (minimum 256-bit HMAC secret; **must be overridden in prod**)
   - `METERFLOW_WEBHOOK_ENCRYPTION_KEY` (32-byte AES-256-GCM key for webhook secrets)

> [!CAUTION]
> Never commit `.env` or plaintext production secrets. `ProdSecurityProfileIT` verifies fail-closed startup behavior when mandatory production secrets or secure cookie/CORS rules are misconfigured.

---

## 3. Single-Command Docker Compose Startup (`C1`)

[`compose.yaml`](../../compose.yaml) orchestrates all runtime services within an **8 GB RAM laptop envelope** (`~3.3 GiB` total container limit):

| Container | Image | Memory Cap | Health Check / Exposed Port |
|---|---|---|---|
| `meterflow-postgres` | `postgres:17-alpine` | `1024m` | `pg_isready` (`5432`) |
| `meterflow-redis` | `redis:7-alpine` | `256m` (`192mb` maxmemory, `allkeys-lru`) | `redis-cli ping` (`6379`) |
| `meterflow-app` | Local multi-stage `Dockerfile` build (Eclipse Temurin 21 JRE) | `2048m` | `/actuator/health/readiness` (`8080`) |

Start the complete stack:
```bash
docker compose up --build -d
```

Verify container readiness & schema migrations (`V1`–`V12` applied automatically by Flyway on boot):
```bash
docker compose ps
curl -fsS http://localhost:8080/actuator/health/readiness
```

Stop and clean up containers (add `-v` only if wiping persistent volumes):
```bash
docker compose down
```

---

## 4. Local Maven Build & Test Execution

Run all fast unit, slice, Spring Modulith, and ArchUnit checks (no external Docker containers required):
```bash
./mvnw -B test
```

Run an individual Testcontainers integration suite (requires running Docker daemon):
```bash
./mvnw -B -Dtest=Phase12UiAndReportingIT test
```

Run full Maven verification lifecycle (same pipeline as [`.github/workflows/ci.yml`](../../.github/workflows/ci.yml), compiling, unit testing, packaging, and verifying integration tests when Docker resources permit):
```bash
./mvnw -B verify
```

---

## 5. Accessed URLs After Startup

| Surface | URL |
|---|---|
| Web Login & Portal Entry | `http://localhost:8080/login` |
| Admin Dashboard | `http://localhost:8080/admin` |
| Customer Portal | `http://localhost:8080/portal` |
| Swagger UI (`dev` / `local` profiles) | `http://localhost:8080/swagger-ui.html` |
| OpenAPI 3 JSON Specification (`dev`/`local`) | `http://localhost:8080/v3/api-docs` |
| Health & Prometheus Metrics | `http://localhost:8080/actuator/health/readiness` · `/actuator/prometheus` |
