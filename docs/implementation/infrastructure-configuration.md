# Phase 1 Infrastructure Configuration

This document describes MeterFlow's PostgreSQL, Flyway, Redis, Spring Profiles, and typed configuration setup established in Phase 1.

---

## 1. PostgreSQL & JPA/Hibernate Foundation
- **Primary Store**: PostgreSQL (`org.postgresql:postgresql`, managed by Spring Boot 4.0.10).
- **Pooling**: HikariCP (`maximum-pool-size: 30` default, `minimum-idle: 5`, `connection-timeout: 5000 ms`, `test` overrides max to `10`).
- **JPA Safety Settings** (`application.yml`):
  - `spring.jpa.open-in-view: false` (prevents controller-layer lazy-loading connection leaks).
  - `spring.jpa.hibernate.ddl-auto: validate` (blocks silent Hibernate schema creation; Flyway owns all DDL).
  - `spring.jpa.properties.hibernate.jdbc.time_zone: UTC` paired with `JpaUtcConfig` setting `TimeZone.setDefault(TimeZone.getTimeZone("UTC"))`.

## 2. Flyway Migration Setup
- Enabled cleanly across all profiles (`spring.flyway.locations: classpath:db/migration`).
- Spring Modulith's automatic JDBC schema initializer is explicitly disabled (`spring.modulith.events.jdbc.schema-initialization.enabled=false`) so **Flyway owns 100% of DDL**.
- Phase 1 includes strictly one infrastructure migration: `src/main/resources/db/migration/V1__init_infrastructure.sql`, creating the `event_publication` table required by `spring-modulith-starter-jpa` during Hibernate schema validation. No business domain tables exist in Phase 1.

## 3. Redis Cache Infrastructure
- **Client**: Lettuce via `spring-boot-starter-data-redis` + `spring-boot-starter-cache`.
- **Configuration** (`RedisCacheConfig`):
  - Conditional activation via `meterflow.redis.enabled` (`true` by default).
  - Default TTL: `PT120S` (`120 seconds`), key prefix `meterflow:`, null values disabled, JSON serialization via `RedisSerializer.json()`.
  - Docker Compose runs Redis with `--save "" --appendonly no --maxmemory 192mb --maxmemory-policy allkeys-lru` because PostgreSQL remains the sole financial source of truth (`ADR-002`, `ADR-006`).
- **Startup Behavior**: Readiness health checks (`readinessState,db,redis`) report `DOWN` if Redis is unreachable when `meterflow.redis.enabled=true`, allowing orchestrators to gate traffic cleanly.

## 4. Profile Architecture (`local`, `dev`, `test`, `prod`)

| Profile | Purpose | Database / Redis Defaults | Docs & Logging |
|---|---|---|---|
| `local` | Host-based developer run (`localhost`) | `localhost:5432` / `localhost:6379` | Readable console logs w/ `corr`/`trace`, Swagger UI enabled |
| `dev` | Docker Compose local stack | `DB_HOST` / `REDIS_HOST` via env | Readable console logs, Swagger UI enabled, `show-details: when-authorized` |
| `test` | Testcontainers JUnit/Failsafe ITs | Injected dynamically (`@ServiceConnection` & `@DynamicPropertySource`) | OpenAPI JSON enabled, Swagger UI disabled |
| `prod` | Production deployment posture | Mandatory env vars (`SPRING_DATASOURCE_*`, `REDIS_*`, `METERFLOW_CORS_ALLOWED_ORIGINS`) with zero fallbacks | Native Spring Boot 4 `logstash` JSON console logging, OpenAPI & Swagger disabled |

## 5. Typed `@ConfigurationProperties` Classes
All custom settings live in immutable Java `record`s annotated with `@Validated` (`@ConfigurationPropertiesScan` on `MeterFlowApplication`):
- `MeterFlowDatabaseProperties` (`meterflow.database`): `timezone`, `statementTimeoutMs`
- `MeterFlowRedisProperties` (`meterflow.redis`): `enabled`, `defaultTtl`, `keyPrefix`
- `MeterFlowObservabilityProperties` (`meterflow.observability`): `correlationHeader`, `includeErrorDetails`
- `MeterFlowSecurityProperties` (`meterflow.security`): `apiRealm`, `swaggerEnabled`, `allowedCorsOrigins`
