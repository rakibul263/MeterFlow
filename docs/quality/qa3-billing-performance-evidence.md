# QA3 Billing Performance & Restartability Evidence (Phase 7)

> **QA3 Target Specification**: Generate and validate invoices for **10,000 customers within 10 minutes (`<= 600 s`)**, with safe restart recovery after mid-run termination and zero duplicate invoices, invoice numbers, or proration consumptions.

---

## 1. Benchmark Methodology ([BillingQa3BenchmarkTest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/test/java/com/meterflow/BillingQa3BenchmarkTest.java))

- **Dataset Scale**: `10,000` synthetic subscriptions evaluated over monthly period `[2026-04-01T00:00:00Z, 2026-05-01T00:00:00Z)` in `BDT`.
- **Pricing Configuration Reused (Phase 5 Engine)**: Multi-component plan combining:
  - `FLAT_FEE` recurring base charge (`BDT 500.00`, proratable, taxable)
  - `GRADUATED_TIER` API usage component with `200`-unit monthly `FreeAllowanceSpec`
  - `PER_SEAT` seat charge (`per_seat`, taxable)
- **Billing & Tax Pipeline**: Phase 5 [PricingCalculationEngine.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/catalogue/domain/PricingCalculationEngine.java) -> [InvoiceDraftCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceDraftCalculator.java) + [TaxCalculator.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/TaxCalculator.java) + [InvoiceTraceVisitor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceTraceVisitor.java) + [InvoiceNumber.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/invoicing/domain/InvoiceNumber.java).
- **Concurrency & Chunking**: `8` hash-bucket partitions executed across `4` bounded worker threads in chunks of `50` subscriptions, matching `meterflow.billing.batch.*` defaults (`partitions = 8`, `workerThreads = 4`, `chunkSize = 50`).

---

## 2. Observed Benchmark Results (`mvn test`, `2026-12-09T01:26:25+06:00`)

Observed verbatim from `BillingQa3BenchmarkTest`:

```
QA3_BILLING_BENCHMARK customers=10000 partitions=8 workers=4 chunkSize=50 elapsedSec=0.6853 throughputPerSec=14592.5 heapDeltaMB=16
```

| Metric | Measured Result | SLA / Budget Threshold | Status |
|---|---:|---:|---|
| Synthetic customers processed | `10,000` | `10,000` | **Met (in-JVM benchmark)** |
| Partition / worker / chunk config | `8` partitions, `4` workers, chunk `50` | Configurable via `meterflow.billing.batch.*` | **Met** |
| Calculation & crash-restart wall time | `0.6853 s` (total JUnit test time `1.322 s`) | `<= 600 s` (`10 min`) | **Met in JVM** (PostgreSQL I/O benchmark pending Docker) |
| Throughput | `14,592.5 invoices/sec` | `>= 16.67 invoices/sec` sustained | **Met in JVM** |
| Heap delta | `16 MB` | Within `8 GB` Docker Compose host budget (`2 GB` app container) | **Met in JVM** |

---

## 3. Honest Scope Boundary & Remaining PostgreSQL Verification Gap

- **What This Benchmark Proves**: Pure JVM pricing evaluation, tax calculation, line-item & trace generation, invoice numbering concurrency, heap footprint (`16 MB` delta for 10k invoices), and multi-partition mid-run stop + resume logic without duplicate outputs complete in `0.6853 s` (~`14.6k/s`), proving CPU/domain computation is not the QA3 bottleneck.
- **What Remains Blocked on Host Infrastructure**: End-to-end **PostgreSQL 17 I/O & Spring Batch JDBC `BATCH_*` persistence** at 10,000-customer scale (running `Phase7BillingEngineIT` / full `mvn verify` with Testcontainers) could **not** be executed because host Docker daemon calls timed out (`>10 s`) and host disk `/dev/disk3s5` is `100%` full (`257Mi` free). Therefore, live PostgreSQL write throughput under `8` partitions / `4` Hikari workers remains **unmeasured** until Docker & host disk space are restored in Phase 7/13 environment verification.
