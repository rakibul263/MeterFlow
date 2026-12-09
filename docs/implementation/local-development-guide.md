# Phase 1 Local Development Guide

This guide explains how to configure environment variables, start MeterFlow locally or via Docker Compose on an 8 GB RAM laptop, and run verification checks.

---

## 1. Prerequisites
- **Java**: Java 21 LTS (or JDK 21–25 compiling with `--release 21`; Docker builds with `eclipse-temurin:21-jdk-alpine` / `eclipse-temurin:21-jre-alpine`).
- **Maven**: Apache Maven `3.9+` or the bundled `./mvnw` wrapper (ensure `JAVA_HOME` is exported on macOS when invoking `./mvnw`).
- **Docker**: Docker Engine / Docker Desktop with `docker compose` (or `docker-compose` v2/v5+) for containerized PostgreSQL, Redis, and Testcontainers integration tests.

---

## 2. Environment Setup
1. Copy the template environment file:
   ```bash
   cp .env.example .env
   ```
2. Review `.env` values (`SPRING_PROFILES_ACTIVE=dev`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `JAVA_OPTS`).
   - `.env` is ignored by `.gitignore` and must never be committed with production secrets.

---

## 3. Running with Docker Compose (Recommended Full Stack)
Start PostgreSQL 17, Redis 7, and the MeterFlow Spring Boot container with one command:
```bash
docker compose up --build
```
*(If your workstation uses standalone Compose binary: `docker-compose up --build`.)*

### Approximate Laptop Resource Allocation (8 GB Host Budget)
| Container | Memory Cap | Key Settings |
|---|---|---|
| `meterflow-app` | `2048m` | `-Xms256m -Xmx1280m -Duser.timezone=UTC` |
| `meterflow-postgres` | `1024m` | `max_connections=100`, `shared_buffers=256MB`, UTC |
| `meterflow-redis` | `256m` | `maxmemory 192mb`, `allkeys-lru`, non-persistent cache |
| **Total Stack Cap** | **~3.3 GB** | Leaves ~4.7 GB for OS, IDE, and Testcontainers/k6 |

---

## 4. Running Locally Against Host / Compose Dependencies
1. Start only infrastructure dependencies:
   ```bash
   docker compose up -d postgres redis
   ```
2. Run MeterFlow directly with the `local` profile:
   ```bash
   ./mvnw spring-boot:run
   ```
   Or using system Maven:
   ```bash
   mvn spring-boot:run
   ```

---

## 5. Verification Endpoints
- **Health**: `http://localhost:8080/actuator/health`
- **Readiness (DB + Redis)**: `http://localhost:8080/actuator/health/readiness`
- **Liveness**: `http://localhost:8080/actuator/health/liveness`
- **OpenAPI JSON (`local`/`dev`)**: `http://localhost:8080/v3/api-docs`
- **Swagger UI (`local`/`dev`)**: `http://localhost:8080/swagger-ui.html`
- **Prometheus Metrics (auth required)**: `http://localhost:8080/actuator/prometheus`

---

## 6. Running Automated Tests
- **Unit, Slice, Spring Modulith & ArchUnit Tests**:
  ```bash
  ./mvnw test
  ```
- **Full Verification (Unit + Testcontainers PostgreSQL/Redis Integration Tests + Packaging)**:
  ```bash
  ./mvnw verify
  ```
  *(Or `./scripts/verify-all.sh`.)*

---

## 7. Troubleshooting
- **`Unable to locate a Java Runtime` when running `./mvnw` on macOS**: Export `JAVA_HOME` pointing to your JDK 21+ installation (e.g., `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` or Homebrew OpenJDK path), or invoke `mvn` directly.
- **Testcontainers cannot connect to Docker daemon**: Ensure Docker Desktop / daemon is running (`docker info`) before running `./mvnw verify`.
- **`Flyway` / `ddl-auto=validate` startup failure**: Ensure `postgres` container is healthy and `V1__init_infrastructure.sql` has not been altered retroactively; do not switch `ddl-auto` to `create-drop`.
- **Production profile startup fails immediately (`BindValidationException`)**: `application-prod.yml` intentionally has no fallback values for `SPRING_DATASOURCE_*`, `REDIS_*`, or `METERFLOW_CORS_ALLOWED_ORIGINS` — set all required environment variables explicitly.
