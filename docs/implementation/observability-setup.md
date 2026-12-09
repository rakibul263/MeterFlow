# Phase 1 Observability & Structured Logging Setup

This document details MeterFlow's Actuator probes, Micrometer metrics, OpenTelemetry-backed trace IDs, correlation ID filter, and environment-aware logging format.

---

## 1. Actuator Health & Probe Endpoints
- **`/actuator/health`**: Overall application health (`UP` / `DOWN`).
- **`/actuator/health/liveness`**: Kubernetes/Docker liveness probe (`livenessState`).
- **`/actuator/health/readiness`**: Readiness probe (`readinessState,db,redis`), ensuring traffic gates until both PostgreSQL and Redis are healthy.
- **`/actuator/prometheus`**: Exposes Prometheus-formatted Micrometer metrics (protected behind authentication).
- **Detail Exposure**: `always` in `local` and `test`; `when-authorized` in `dev` and `prod`.

## 2. Metrics Infrastructure (Micrometer)
- Enabled via `spring-boot-starter-actuator` + `io.micrometer:micrometer-registry-prometheus` (`1.16.9`).
- Standard registered metrics include:
  - JVM memory & GC (`jvm_memory_used_bytes`, `jvm_gc_pause_seconds`)
  - HTTP server request counts & latency (`http_server_requests_seconds_*`)
  - HikariCP JDBC connection pool gauges (`hikaricp_connections*`)
  - Application tag `application=meterflow` applied uniformly.
- Custom business metrics (`ingestion`, `outbox`, `billing`, `webhooks`) will be added cleanly in their respective implementation phases (Phases 3–11).

## 3. Distributed Trace ID & Correlation ID Propagation
- **Trace IDs**: `io.micrometer:micrometer-tracing-bridge-otel` populates `traceId` and `spanId` into SLF4J MDC automatically per HTTP observation without exporting to any paid external SaaS APM.
- **Correlation IDs (`CorrelationIdFilter`)**:
  - Ordered at `Ordered.HIGHEST_PRECEDENCE + 20` (after observation scope initialization, before Spring Security).
  - Accepts sanitized `X-Correlation-Id` (`^[A-Za-z0-9._-]{1,64}$`) or generates a fresh UUID.
  - Populates SLF4J `MDC` (`correlationId`), sets the `X-Correlation-Id` HTTP response header, and feeds `ProblemDetailFactory` RFC 9457 error responses.
- **Async Boundary Propagation (`ObservabilityConfig`)**:
  - Provides a Spring `TaskDecorator` (`contextPropagatingTaskDecorator`) combining Micrometer `ContextSnapshotFactory` (`io.micrometer:context-propagation`) and SLF4J `MDC` snapshot restoration so future async/batch workers retain `traceId` and `correlationId`.

## 4. Logging Format
- **`local`, `dev`, `test` profiles**: Readable console format:
  `%d{yyyy-MM-dd'T'HH:mm:ss.SSSXXX} %-5level [%thread] %logger{36} [corr=%X{correlationId:-none} trace=%X{traceId:-none}] - %msg%n`
- **`prod` profile**: Native Spring Boot 4 structured JSON console output (`logging.structured.format.console: logstash`), automatically emitting timestamp, level, logger name, thread, message, exception stack trace, `correlationId`, `traceId`, and `spanId` as JSON fields.
- **Credential Hygiene**: Neither `CorrelationIdFilter` nor `GlobalExceptionHandler` logs authorization headers, request bodies, or internal database credentials.
