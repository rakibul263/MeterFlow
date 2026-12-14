# Academic Defence Readiness Checklist (`C12`)

---

## 1. Environment & Stack Readiness
- [ ] Docker Desktop / Engine running with `>= 4 CPUs` & `>= 4 GiB` container memory allocated for smooth live demo execution.
- [ ] `.env` created locally from `.env.example` (never committed; `git status` confirms clean tracking).
- [ ] `docker compose up --build -d` booted cleanly; `/actuator/health/readiness` returns `{"status":"UP"}`.
- [ ] Demo environment variable `DEMO_PASS` exported in shell (not typed inline into repo files).
- [ ] Browser tabs pre-loaded for Swagger (`/swagger-ui.html`), Admin Dashboard (`/admin/overview`), and Customer Portal (`/portal/overview`).

## 2. Automated Verification Readiness
- [ ] `mvn -B -o test` passes all unit, WebMvc/JPA slice, Spring Modulith (`ModularityTests`), ArchUnit (`ArchitectureRulesTest` 24/24), and benchmark tests cleanly with `0` failures.
- [ ] Ready to run `mvn -B -o -Dtest=PricingExtensionAndContractTest test` live if asked to prove `QA4` Open/Closed extensibility.
- [ ] Ready to run `mvn -B -o -Dtest=Phase12UiAndReportingIT test` live if asked to prove Testcontainers PG 17 + Redis 7 execution.

## 3. Code & Documentation Accuracy Audit
- [ ] All 14 module names verified cleanly (`shared`, `identity`, `customer`, `metering`, `catalogue`, `subscription`, `invoicing`, `credits`, `livespend`, `payments`, `notification`, `webhook`, `simulation`, `reporting`).
- [ ] All Flyway migrations (`V1`–`V12`, `87` tables) intact; no historical migration altered after application.
- [ ] Honest disclosure prepared: in-JVM QA3 (`0.6853 s`) & QA5 (`0.0000%` variance) passed, while full live PG/k6 runs (`QA1 1M`, `QA2 2,000 EPS`, `QA3 10k live PG`), `C10` checkpoint, and pre-import Git history are candidly disclosed as pending/partial.

## 4. Oral Presentation Delivery Checks
- [ ] Speaker timer rehearsed to finish slides in **~10m 30s**, leaving **4m 30s** for live walkthrough.
- [ ] Prepared crisp answers to deep financial, concurrency, Spring Batch, SSRF, and trade-off questions (`viva-question-bank.md`).
- [ ] Ready to accept and implement an unseen `C10` instructor charge-type / metric-filter extension cleanly during review.
