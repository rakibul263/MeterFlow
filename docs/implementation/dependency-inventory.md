# Phase 1 Dependency Inventory & Justification

All dependencies are managed via `spring-boot-starter-parent:4.0.10` and `spring-modulith-bom:2.0.8` unless noted otherwise. Every version listed below was resolved and verified by Maven Central resolution in Phase 1.

---

## Dependency Inventory Table

| Artifact (`groupId:artifactId`) | Resolved Version | Scope | Purpose | Justification / Phase 0 Alignment |
|---|---|---|---|---|
| `org.springframework.boot:spring-boot-starter-webmvc` | `4.0.10` | `compile` | Servlet REST API framework (Spring MVC) | Baseline web layer in Spring Boot 4 (`starter-web` modularized to `starter-webmvc`) |
| `org.springframework.boot:spring-boot-starter-validation` | `4.0.10` | `compile` | Jakarta Bean Validation (`@Validated`, `@NotBlank`, `@Positive`) | Enforces fail-fast typed `@ConfigurationProperties` (`C2`) and future DTO validation (`C3`) |
| `org.springframework.boot:spring-boot-starter-security` | `4.0.10` | `compile` | Spring Security 7 (`7.0.9`) baseline filter chain | Enforces secure-by-default authentication on APIs and non-health Actuator paths (`C3`) |
| `org.springframework.boot:spring-boot-starter-actuator` | `4.0.10` | `compile` | Liveness, readiness, health probes, and metrics endpoints | Required for Docker healthchecks and `C4` observability |
| `org.springframework.boot:spring-boot-starter-cache` | `4.0.10` | `compile` | Spring Cache abstraction (`@EnableCaching`, `CacheManager`) | Foundation for Phase 9 live spend caching (`ADR-006`) |
| `org.springframework.boot:spring-boot-starter-data-jpa` | `4.0.10` | `compile` | Spring Data JPA + Hibernate `7.2.25.Final` | Authoritative relational ORM layer (`ADR-002`) |
| `org.springframework.boot:spring-boot-starter-flyway` | `4.0.10` | `compile` | Spring Boot 4 Flyway starter (`flyway-core:11.14.1`) | Mandatory in Boot 4 to trigger Flyway auto-configuration cleanly |
| `org.flywaydb:flyway-database-postgresql` | `11.14.1` | `compile` | Flyway PostgreSQL dialect plugin | Required by Flyway 11 for PostgreSQL migration support |
| `org.postgresql:postgresql` | `42.7.14` | `runtime` | PostgreSQL JDBC driver | Primary database connectivity (`ADR-002`) |
| `org.springframework.boot:spring-boot-starter-data-redis` | `4.0.10` | `compile` | Spring Data Redis `4.0.9` + Lettuce `6.8.2.RELEASE` | Redis connectivity and `RedisCacheConfiguration` (`ADR-006`) |
| `org.springframework.modulith:spring-modulith-starter-jpa` | `2.0.8` | `compile` | Modular boundaries + transactional `event_publication` registry | Core Spring Modulith runtime (`ADR-001`, `ADR-003`) |
| `org.springframework.modulith:spring-modulith-actuator` | `2.0.8` | `runtime` | Modulith structure introspection under `/actuator/modulith` | Supports module diagnostics in `local` profile |
| `org.springdoc:springdoc-openapi-starter-webmvc-ui` | `3.0.2` | `compile` | OpenAPI 3.1 + Swagger UI compatible with Spring Boot 4 / Jackson 3 | Required for `C3` OpenAPI specification (disabled in `prod`) |
| `io.micrometer:micrometer-registry-prometheus` | `1.16.9` | `compile` | Prometheus scrape endpoint (`/actuator/prometheus`) | Provides zero-cost local metrics exposition (`C4`) |
| `io.micrometer:micrometer-tracing-bridge-otel` | `1.6.9` (tracing) | `compile` | Local in-memory `traceId` / `spanId` MDC correlation | Enables traceable logs and ProblemDetail `traceId` without paid APM (`C4`) |
| `io.micrometer:context-propagation` | `1.1.x` (BOM) | `compile` | `ContextSnapshotFactory` for thread-boundary propagation | Preserves `traceId` and `correlationId` across future async/batch threads (`C4`) |
| `org.springframework.boot:spring-boot-starter-*-test` (`webmvc`, `security`, `data-jpa`, `data-redis`, `flyway`, `actuator`) | `4.0.10` | `test` | Spring Boot 4 modular slice & test framework starters | Unit, `@WebMvcTest`, and full `@SpringBootTest` verification (`C5`) |
| `org.springframework.modulith:spring-modulith-starter-test` | `2.0.8` | `test` | `ApplicationModules.verify()` + ArchUnit `1.4.2` | Enforces Phase 0 acyclic module boundaries in CI (`C6`) |
| `org.springframework.boot:spring-boot-testcontainers` | `4.0.10` | `test` | `@ServiceConnection` Testcontainers integration | Real PostgreSQL and Redis container tests without H2 mocks (`C5`) |
| `org.testcontainers:testcontainers-junit-jupiter` | `2.0.5` | `test` | Testcontainers 2.0 JUnit 5 extension | Container lifecycle management in `*IT` suites |
| `org.testcontainers:testcontainers-postgresql` | `2.0.5` | `test` | Testcontainers 2.0 PostgreSQL module | Ephemeral PostgreSQL 17 integration testing |

---

## Intentional Omissions in Phase 1
- **Lombok**: Excluded to keep immutable records and explicit constructors transparent without IDE/JDK-25 annotation-processor fragility.
- **Kafka / Spring Batch**: Deferred until their respective phases (`ADR-003` excludes Kafka unless measured load requires it; Spring Batch enters in Phase 7).
- **Logstash Logback Encoder**: Excluded because Spring Boot 4 natively supplies `logging.structured.format.console=logstash`.
