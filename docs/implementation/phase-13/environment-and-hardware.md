# Phase 13 — Environment and Hardware Report

All Phase 13 verification runs were executed on the following environment unless a report states otherwise.

## Hardware

| Item | Value |
|---|---|
| Machine | Apple MacBook (arm64) |
| CPU | Apple M1, 8 logical cores (host) |
| RAM | 8 GB (host) |
| Docker Desktop VM allocation | 3 CPUs, ~1.7 GiB RAM |
| Disk | Internal SSD (constrained; `/tmp` near capacity during the phase) |

## Operating System

macOS 26.2 (Build 25C56), Darwin arm64.

## Runtimes and versions

| Component | Version |
|---|---|
| JDK (host) | Oracle JDK 22.0.1 (compiles with `--release 21`) |
| Spring Boot | 4.0.10 |
| Spring Modulith | 2.0.8 |
| Spring Security | 7.x (managed by Boot 4.0.10) |
| PostgreSQL (compose + Testcontainers) | 17-alpine |
| Redis (compose + Testcontainers) | 7-alpine |
| Docker | 29.6.2, Compose v5.3.1 |
| Maven | via `mvnw` wrapper |

## Known environmental limitations

1. **Docker Desktop instability.** The Docker daemon wedged twice during the phase
   (documented in `logs/`); the daemon had to be force-restarted. Any benchmark
   interrupted by a daemon crash is marked accordingly in its report.
2. **Docker VM memory ceiling (~1.7 GiB).** This is materially below the 8 GB
   "practical operation" target of C1, which refers to the host. The JVM in the
   app container is bounded at `-Xmx1280m`; PostgreSQL at 1 GiB. The 1,000,000-event
   QA1 workload and the 10,000-customer QA3 end-to-end workload are constrained by
   this ceiling; see the individual QA reports for the largest reproducible
   workload actually achieved.
3. **No prior Git history.** The repository contained no `.git` directory at the
   start of Phase 13. A fresh repository was initialized (`fe274aa` import commit);
   all prior phase history is absent (see `c11-git-and-ai-evidence.md`).

## Resource recording for each benchmark

Every benchmark report records: date/time, git commit, dataset size, exact command,
raw result path, and PASS/PARTIAL/FAIL/NOT RUN classification.
