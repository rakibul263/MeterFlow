# MeterFlow

Enterprise-grade **Usage-Based Billing Platform** for SaaS and API products, implemented as a **Spring Modulith Modular Monolith** on **Java 21**, **Spring Boot 4.0.10**, **PostgreSQL**, **Flyway**, and **Redis**.

---

## Architecture & Technology Stack
- **Architecture**: Spring Modulith `2.0.8` Modular Monolith (12 acyclic modules under `com.meterflow.*`), verified via `ApplicationModules.verify()` and ArchUnit `1.4.2`.
- **Backend**: Java 21 LTS (`maven.compiler.release=21`), Spring Boot `4.0.10` (`spring-boot-starter-webmvc`, `spring-boot-starter-security`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `spring-boot-starter-cache`, `spring-boot-starter-data-redis`).
- **Database**: PostgreSQL + Flyway `11.14.1` (`ddl-auto=validate`, UTC `TIMESTAMPTZ`).
- **API & Observability**: Springdoc OpenAPI `3.0.2`, RFC 9457 Problem Details, Micrometer Prometheus registry, structured JSON logging (`logstash`) in `prod`.

---

## Prerequisites
- Java 21 LTS (or JDK 21–25 compiling `--release 21`)
- Apache Maven `3.9+` or `./mvnw` (with `JAVA_HOME` exported on macOS)
- Docker Engine / Docker Compose (`>= 2–3 GB` free host disk space)

---

## Environment & Local Startup
1. Copy `.env.example` to `.env`:
   ```bash
   cp .env.example .env
   ```
2. Validate Compose configuration:
   ```bash
   docker compose config
   ```
3. Start the full stack (`8 GB` laptop resource limits in `compose.yaml`):
   ```bash
   docker compose up --build
   ```
4. Or run locally with the `local` profile against PostgreSQL & Redis:
   ```bash
   docker compose up -d postgres redis
   mvn spring-boot:run
   ```

---

## Verification & Endpoints
- **Tests**: `mvn test` (unit, slice, Modulith, ArchUnit) and `mvn verify` (includes Testcontainers integration tests).
- **OpenAPI (`local`/`dev`)**: `/v3/api-docs` and `/swagger-ui.html`
- **Health Probes**: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`
- **Metrics (authenticated)**: `/actuator/prometheus`

---

## Documentation
- Phase 0 Architecture & Planning: [docs/README.md](./docs/README.md)
- Phase 1 Implementation Reports: [docs/implementation/phase-1-implementation-report.md](./docs/implementation/phase-1-implementation-report.md)
