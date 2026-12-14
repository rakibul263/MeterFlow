# 15-Minute Academic Defence Presentation Outline (`C12`)

**Total Time Allocation:** `15:00` Presentation & Live Demo + Dedicated Technical Q&A (`viva-question-bank.md`)  
**Audience:** Academic Evaluation Panel / Technical Jury  
**Format:** 10 Focused Slides (10 min 30 sec) + Live Local System Demo (4 min 30 sec)

---

| Slide # | Duration | Title | Core Message & Visual Aid | Transition Cue |
|---|---|---|---|---|
| **1** | `0:45` | Title & Elevator Pitch | MeterFlow: auditable, multi-tenant, high-integrity BDT/USD usage-based billing engine in a Spring Modulith Modular Monolith. | "Why couldn't we just multiply seats by $29/month?" |
| **2** | `1:15` | Problem Domain: Why Usage-Based Billing Is Hard | Nine hard problems: retry duplicates, 72h late events, tiered rounding drift, mid-cycle proration, immutable finalized invoices, batch crash recovery. Visual: Event-to-Invoice complexity timeline. | "To solve these together reliably, look at the requirements we targeted." |
| **3** | `1:00` | Requirements Overview (FR1–FR10 & QA1–QA5) | Summarized scope of 10 business modules + quantitative targets (`0.01` accuracy, `2,000 EPS`, `10k` batch `<= 10m`, Open/Closed SPI, `< 60s` live spend within `1%`). | "Here is the architecture chosen to satisfy strict ACID integrity under an 8 GB RAM constraint." |
| **4** | `1:30` | System Architecture: Enforced 14-Module Monolith | Mermaid DAG of 14 verified Spring Modulith modules + `ModularityTests` + `24` ArchUnit rules + dual outbox (`outbox_events` & `event_publication`) + PG 17 (`87` tables) + Redis (`PT60S`). | "Let's zoom in on the two hardest technical workflows: ingestion-to-pricing and financial invariants." |
| **5** | `1:30` | Event Pipeline, Late Arrivals & Financial Invariants | `UNNEST ON CONFLICT DO NOTHING` + SHA-256 `payload_hash`, `PT72H` grace window, exact `UNIQUE_COUNT`, `Money` (`DECIMAL128` + single `HALF_EVEN`), DB triggers on `V7`/`V8`, append-only credits. | "Next, how do we keep pricing agile without rewriting core loops?" |
| **6** | `1:15` | Design Patterns in Action (QA4 Open/Closed) | Strategy + Template Method + Spring `ChargeCalculatorRegistry` + Composite + Visitor -> `PricingExtensionAndContractTest` proves new charge type (`PEAK_SURCHARGE`) with zero edits to existing code. | "What happens at month-end when 10,000 customers need invoices simultaneously?" |
| **7** | `1:15` | Restartable Billing, Live Spend, Dunning & Webhooks | Spring Batch (`8` partitions, `4` workers, chunk `50`, `uq_invoice_active_sub_period`), `<60s` Redis/PG `0.0000%` estimate parity, Day `1/3/7` dunning, SSRF-guarded HMAC-SHA256 webhooks & historical plan simulator. | "Now let's review empirical verification—and be strictly transparent about what has and hasn't run yet." |
| **8** | `1:15` | Verification Evidence & Candid Phase 13 Disclosure | `161/161` unit/slice/arch tests + `13` Testcontainers `*IT` suites + `0.6853 s` 10k in-JVM billing + `0.0000%` QA5 parity + real fixed bugs (`V12` overflow, PG17 cast, Sec 7 CSRF). **Explicit disclosure:** live 1M QA1 / k6 2k EPS / 10k PG pending unthrottled Docker host; `C10` pending instructor input. | "Seeing is believing—let's run a live local demonstration across ingestion, billing trace, UI, and plan simulation." |
| **9** | `4:30` | **Live System Demonstration (`live-demo-script.md`)** | Terminal + Swagger/Browser walkthrough: (1) health readiness, (2) batch ingest + replay `DUPLICATE_IGNORED` / `IDEMPOTENCY_CONFLICT`, (3) `/admin/invoices` trace & simulator, (4) `/portal/spend` `ESTIMATE` & budget alerts. | "Let's wrap up with honest limitations, takeaways, and your questions." |
| **10** | `0:45` | Limitations, Roadmap & Conclusion | Summary of architectural strengths vs honest next steps (full PG/k6 run, scoped M2M API keys, monthly table partitioning, live gateway SPI). Invite panel Q&A / C10 checkpoint. | Transition to Q&A panel. |
