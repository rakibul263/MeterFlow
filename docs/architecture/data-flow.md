# End-to-End Behavioral Data Flows & State Machines

This document consolidates MeterFlow's cross-module runtime workflows: event ingestion, late-event adjustment handling, subscription lifecycle and proration, Spring Batch billing execution, Redis live spend refresh, dunning recovery, and reliable webhook delivery.

---

## 1. Event Ingestion & Asynchronous Aggregation Workflow (Section 10)

### Workflow Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    participant Client as External Usage App
    participant API as Metering API Controller
    participant Svc as BatchIngestionService
    participant PG as PostgreSQL (usage_events + outbox_events)
    participant Worker as OutboxUsageProcessor
    participant Agg as Aggregation & Late Classifier
    participant Inv as Invoicing (LiveSpendListener)
    participant Redis as Redis Cache

    Client->>API: POST /api/v1/usage-events/batch (<= 1,000 events)
    API->>Svc: Validate envelope, customer existence & schema
    Svc->>Svc: Compute canonical SHA-256 payload_hash per event
    Svc->>PG: BEGIN TX: INSERT usage_events ON CONFLICT (customer_id, idempotency_key) DO NOTHING RETURNING id
    PG-->>Svc: Inserted row IDs (new events only)
    alt Conflicted keys exist
        Svc->>PG: SELECT id, payload_hash WHERE (customer_id, idempotency_key) IN (...)
        Svc->>Svc: Same hash -> DUPLICATE_IGNORED, Different hash -> IDEMPOTENCY_CONFLICT
    end
    Svc->>PG: INSERT chunked outbox_events (only for newly inserted IDs)
    Svc->>PG: COMMIT TX
    API-->>Client: 202 Accepted (or 207 Multi-Status if partial rejections)

    loop Async Poll (Bounded Workers)
        Worker->>PG: SELECT ... FROM outbox_events WHERE status = 'PENDING' FOR UPDATE SKIP LOCKED LIMIT 250
        Worker->>PG: Load raw usage_events & cached MetricDefinitions/Filters
        Worker->>Agg: Evaluate MetricFilters & resolve SubscriptionPeriod
        alt Event within OPEN period or before billing cutoff
            Agg->>PG: Upsert usage_aggregations (+ distinct_values if UNIQUE_COUNT)
            Agg->>PG: UPDATE usage_events SET processing_status = 'PROCESSED'
        else Event <= period_end + 72h after period finalized
            Agg->>PG: Insert usage_adjustments (status = 'PENDING_INVOICE', original_period_id)
            Agg->>PG: UPDATE usage_events SET processing_status = 'LATE_ADJUSTMENT', is_late = true
        else Event > period_end + 72h
            Agg->>PG: UPDATE usage_events SET processing_status = 'EXPIRED_BEYOND_GRACE', is_late = true
        end
        Agg->>PG: Mark outbox_events PUBLISHED & emit UsageAggregatedEvent
        Inv->>PG: Read current aggregations + subscription + PricingPlanVersion
        Inv->>Redis: SET meterflow:live-spend:{customerId}:{subId}:{periodId} (TTL 120s)
    end
```

### Detailed Mechanics

1. **Idempotency Scope & Conflict Handling**:
   - Database scope: `UNIQUE (customer_id, idempotency_key)` on `usage_events`.
   - **Same key + same payload (`payload_hash` matches)**: Safely ignored (`DUPLICATE_IGNORED`), zero outbox write, zero billing impact.
   - **Same key + different payload (`payload_hash` differs)**: Flagged as `REJECTED` with `errorCode = IDEMPOTENCY_CONFLICT` in the batch response item without failing valid sibling items.
   - **Concurrent duplicate requests**: PostgreSQL's unique index serializes concurrent inserts on the conflicting key; the winning transaction inserts and emits `outbox_events`, while the losing transaction receives zero returned rows from `ON CONFLICT DO NOTHING` and resolves duplicate vs conflict via readback.
   - **Database retry / Worker restart**: If a transient DB error occurs before commit, the client retries safely with the same key. If the worker crashes mid-batch, uncommitted aggregation rolls back and `outbox_events` remains `PENDING`; consumer operations (`usage_aggregation_distinct_values` uniqueness, `usage_events.processing_status` conditional transition `WHERE processing_status = 'PENDING'`, and monotonic `LATEST_VALUE` checks) are strictly idempotent under at-least-once delivery!

2. **Outbox Retry & Dead-Letter Policy**:
   - Failed outbox batches increment `retry_count` with exponential backoff (`5s, 30s, 2m, 10m, 30m`). After 5 retries, `outbox_events.status` transitions to `DEAD_LETTER`, alerting via Micrometer (`meterflow.outbox.dead_letter.total`) for operator triage and manual replay without dropping usage events.

3. **Event Ordering**:
   - Ingestion does **not** require global arrival ordering.
   - `SUM` and `COUNT` are commutative.
   - `MAXIMUM` uses `GREATEST(existing, incoming)`.
   - `UNIQUE_COUNT` uses set-membership insertion (`ON CONFLICT DO NOTHING`).
   - `LATEST_VALUE` uses deterministic `(event_timestamp, event_id)` tie-breaking so late out-of-order arrivals never regress a newer value.

4. **Late-Arriving Event Policy & 72-Hour Grace Window**:
   - Every `SubscriptionPeriod` spans `[period_start, period_end)` in UTC.
   - **Grace Window**: `[period_end, period_end + 72 hours]`.
   - **Within 72 hours**: Finalized invoices are **immutable** and never modified. The event is linked to its `original_period_id` in `usage_adjustments`, rated against the original period's `PricingPlanVersion` (computing exact marginal tier delta for `SUM`/`COUNT`, or recomputed period charge delta minus previously billed charge for `MAXIMUM`/`UNIQUE_COUNT`/`LATEST_VALUE`), and injected as a transparent `LATE_USAGE_ADJUSTMENT` line on the customer's **next periodic invoice** (or a standalone adjustment invoice if the subscription has since cancelled).
   - **Beyond 72 hours**: Recorded as `EXPIRED_BEYOND_GRACE` in `usage_events` for audit/idempotency; **excluded from automated billing**; surfaced in operator exception reporting for optional manual `InvoiceAdjustment`.

---

## 2. Subscription Lifecycle & Proration Model (Section 12)

### Subscription State Transition Diagram

```mermaid
stateDiagram-v2
    [*] --> TRIALING : Create with Trial
    [*] --> ACTIVE : Create without Trial

    TRIALING --> ACTIVE : Trial Converted (Auto/Manual)
    TRIALING --> EXPIRED : Trial Period Ended Unconverted
    TRIALING --> CANCELLED : Cancel During Trial

    ACTIVE --> PAUSED : Pause Subscription
    ACTIVE --> PAST_DUE : Payment Failed (Dunning Day 0)
    ACTIVE --> CANCELLED : Cancel (Immediate or EOP)

    PAUSED --> ACTIVE : Resume Subscription
    PAUSED --> CANCELLED : Cancel While Paused

    PAST_DUE --> ACTIVE : Payment Succeeded (Dunning Recovered)
    PAST_DUE --> SUSPENDED : Dunning Day 7 Exhausted
    PAST_DUE --> CANCELLED : Cancel While Past Due

    SUSPENDED --> ACTIVE : Payment Settled (Reactivation)
    SUSPENDED --> CANCELLED : Cancel While Suspended

    CANCELLED --> [*]
    EXPIRED --> [*]
```

- **Invalid Transitions (Rejected with `409 Conflict` / RFC 9457 `INVALID_STATE_TRANSITION`)**:
  - Transitions out of terminal states (`CANCELLED`, `EXPIRED`).
  - `PAUSED -> PAST_DUE` (paused subscriptions do not generate recurring charges while paused).
  - Direct `TRIALING -> SUSPENDED` or `TRIALING -> PAUSED` (not permitted; trial converts or cancels/expires).
- **Dunning Interaction**: When `payments` emits `DunningEscalatedEvent(PAST_DUE)`, `subscription` moves `ACTIVE -> PAST_DUE` (usage continues recording during dunning grace days 1–7). When Day 7 fails, `DunningEscalatedEvent(SUSPENDED)` transitions `PAST_DUE -> SUSPENDED`. Any successful payment before cancellation emits `PaymentSucceededEvent`, transitioning `PAST_DUE` or `SUSPENDED` back to `ACTIVE`.

### Proration Calculation Model
Applied for **immediate** mid-period plan upgrades/downgrades or seat count changes on `proratable = true` charges (`FLAT_FEE`, `PER_SEAT`; pure consumption usage charges are rated on actual accrued usage rather than time-prorated):
1. Let $T_{\text{total}} = \text{secondsBetween}(\text{period\_start}, \text{period\_end})$.
2. Let $T_{\text{remaining}} = \text{secondsBetween}(\text{effective\_at}, \text{period\_end})$.
3. Remaining period fraction (computed at `MathContext.DECIMAL128`, **no premature rounding**):
   $$f_{\text{rem}} = \frac{T_{\text{remaining}}}{T_{\text{total}}}$$
4. **Old Plan Credit** (negative adjustment / credit line):
   $$\text{Credit}_{\text{old}} = \text{roundHalfEven}\left(\text{OldRecurringCharge} \times f_{\text{rem}},\ \text{scale}=2\right)$$
5. **New Plan Charge**:
   $$\text{Charge}_{\text{new}} = \text{roundHalfEven}\left(\text{NewRecurringCharge} \times f_{\text{rem}},\ \text{scale}=2\right)$$
6. **Upgrade vs Downgrade Policy**:
   - **Immediate Upgrade/Downgrade**: Creates `SubscriptionChange (APPLIED)` storing exact `proration_credit_amount` and `proration_charge_amount`; lines appear explicitly on the next invoice (or immediate proration invoice if configured). If net proration yields a credit exceeding the new period charge, the excess remains transparently on the invoice/credit ledger per contract rules.
   - **End-of-Period (EOP) Change**: Stored as `SubscriptionChange (PENDING, effective_at = period_end)` with zero proration; `PeriodRolloverScheduler` swaps `pricing_plan_version_id` atomically when the new period starts.

---

## 3. Spring Batch Billing Run Architecture (Section 12)

### Billing Workflow Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    participant Op as Billing Operator / Scheduler
    participant Orch as BillingRunOrchestrator
    participant Prep as Step 1: PrepareBillingRunTasklet
    participant Part as Step 2: CustomerRangePartitioner
    participant Worker as Partition Workers (4-8 Threads)
    participant Proc as InvoiceGenerationProcessor
    participant Cat as PricingEngine (catalogue)
    participant Pay as CreditApplicationApi (payments)
    participant DB as PostgreSQL (BATCH_* + invoices)

    Op->>Orch: Start Billing Run (periodKey, mode=FINALIZE/DRAFT)
    Orch->>DB: Create/Resume Spring Batch JobInstance + JobExecution
    Orch->>Prep: Execute Step 1 (Single TX)
    Prep->>DB: Snapshot cutoff_timestamp & INSERT billing_run_customers (partition_id = 0..N-1) ON CONFLICT DO NOTHING
    Prep-->>Orch: Eligible count staged

    Orch->>Part: Partition Step 2 across gridSize (e.g. 8 partitions)
    Part-->>Worker: Launch bounded TaskExecutor workers with ExecutionContext(partitionId)

    loop Each Chunk (initial assumption: 50 customers/chunk)
        Worker->>DB: Read next chunk of PENDING/FAILED billing_run_customers for partitionId
        Worker->>Proc: Process customer subscription period
        Proc->>DB: Load UsageAggregations + pending UsageAdjustments + SubscriptionChanges
        Proc->>Cat: Evaluate PricingPlanVersion + TaxRule (pure DECIMAL128 math)
        Proc-->>Worker: Built Draft Invoice + InvoiceLines + EventRefs
        Worker->>DB: BEGIN Chunk TX
        Worker->>DB: INSERT/UPSERT Invoice (UNIQUE subscription_id, billing_period_id)
        Worker->>Pay: applyAvailableCredits(customerId, invoiceId, grossTotal, idempotencyKey)
        Pay->>DB: Optimistic lock Debit CreditAccount + INSERT CreditTransaction
        Worker->>DB: Finalize Invoice (status='FINALIZED'), mark adjustments 'BILLED', mark billing_run_customer 'SUCCEEDED'
        Worker->>DB: Write InvoiceFinalizedEvent to Spring Modulith event_publication
        Worker->>DB: COMMIT Chunk TX + update BATCH_STEP_EXECUTION
    end

    Note over Worker,DB: If 1 customer fails in chunk: FaultTolerantStep rolls back chunk, retries item-by-item, marks ONLY failing customer FAILED, and continues rest.
    Note over Orch,DB: On JVM crash & restart: Spring Batch skips SUCCEEDED chunks/rows - UNIQUE constraints guarantee zero duplicate invoices.
```

### Tunable Initial Concurrency & Chunk Parameters
> **Important Phase 0 Disclosure**: The parameters below are **tunable starting assumptions**, NOT proven benchmarks. They will be systematically benchmarked and tuned in Phase 13 under the 8 GB RAM Docker Compose envelope (`2 GB` app, `1 GB` PostgreSQL).

| Parameter | Initial Starting Assumption | Rationale | Phase 13 Tuning Methodology |
|---|---|---|---|
| `gridSize` (partitions) | `8` | Splits 10,000 customers into ~1,250 customers per partition for balanced work distribution. | Test `4, 8, 12` partitions; measure CPU utilization and lock contention. |
| Worker `core/max` threads | `4–6` | Caps concurrent batch DB transactions well below HikariCP `max-pool-size = 30` so live API ingestion keeps `>= 20` connections. | Measure ingestion `p95` during active billing run while stepping workers `4 -> 6 -> 8`. |
| `chunkSize` | `50` customers | Balances commit overhead (200 commits for 10k customers) against rollback blast radius & JVM heap footprint (`< 50 MB`). | Sweep `25, 50, 100, 200`; plot total job duration vs p95 ingestion latency. |

---

## 4. Redis & Live Spend Refresh Workflow (Section 13)

```mermaid
sequenceDiagram
    autonumber
    participant Agg as Metering Outbox Processor
    participant InvL as LiveSpendListener (invoicing)
    participant PG as PostgreSQL
    participant Cat as PricingEngine (catalogue)
    participant Redis as Redis Cache
    participant Alert as BudgetAlertService (PG Dedup)
    participant Portal as Customer Portal / API

    Agg->>InvL: UsageAggregatedEvent (customerId, subscriptionId, periodId)
    InvL->>PG: Read current UsageAggregations + Subscription + PricingPlanVersion + CustomerBudget
    InvL->>Cat: Evaluate pure estimate (same engine as Billing Run, zero DB Invoice mutation)
    InvL->>Redis: SET meterflow:live-spend:{customerId}:{subId}:{periodId} JSON (TTL=120s)

    alt CustomerBudget configured
        InvL->>InvL: Compute spendRatio = estimatedGross / monthlyLimit
        loop Threshold in [50%, 80%, 100%]
            alt spendRatio >= Threshold
                InvL->>Alert: INSERT budget_threshold_alerts ON CONFLICT DO NOTHING
                alt Row actually inserted (first crossing this period)
                    Alert->>PG: Emit UsageThresholdReachedEvent (event_publication)
                end
            end
        end
    end

    Portal->>Redis: GET meterflow:live-spend:{customerId}:{subId}:{periodId}
    alt Cache Hit (and age <= 60s)
        Redis-->>Portal: Cached LiveSpendSnapshot (< 5 ms)
    else Cache Miss
        Portal->>PG: Read UsageAggregations + Subscription + PlanVersion
        Portal->>Cat: Compute LiveSpendSnapshot
        Portal->>Redis: Populate cache (TTL=120s)
        Portal-->>Portal: Return computed LiveSpendSnapshot
    end
```

- **Consistent Pricing Without Shared Mutable State**: `LiveSpendService` constructs an immutable read-only `PricingContext` from `usage_aggregations` and runs `PricingEngine.evaluate()` without touching `invoices`, `billing_runs`, or `credit_transactions`.
- **1-Minute Freshness Guarantee**: Driven event-first within seconds of aggregation (`< 5 s` typical), reinforced by a lightweight 45-second periodic refresh check for active high-velocity customers or cache misses falling back synchronously to PostgreSQL.

---

## 5. Payment Dunning & Webhook Delivery Flows (Section 14)

### Dunning State Machine

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : Invoice Finalized (amountDue == 0 or Attempt 1 OK)
    [*] --> PAST_DUE : Attempt 1 Failed (Schedule Day 1, 3, 7 retries)

    PAST_DUE --> RETRYING : Poller claims due PaymentRetry (Day 1 / 3 / 7)
    RETRYING --> RECOVERED : MockPaymentProvider SUCCEEDED
    RETRYING --> PAST_DUE : Day 1 or Day 3 Failed (Wait next retry)
    RETRYING --> SUSPENDED : Day 7 Retry Failed (Suspend Subscription & Customer)

    PAST_DUE --> RECOVERED : Customer Manual Payment SUCCEEDED
    SUSPENDED --> RECOVERED : Customer Manual Payment SUCCEEDED (Reactivate)

    RECOVERED --> [*]
```

### Reliable Webhook Delivery Sequence

```mermaid
sequenceDiagram
    autonumber
    participant Domain as Invoicing / Payments / LiveSpend
    participant WHL as WebhookEventListeners
    participant PG as PostgreSQL (webhook_*)
    participant Worker as SingleWebhookDeliveryExecutor
    participant Sec as WebhookUrlValidator & HmacSigner
    participant Target as Customer Webhook Endpoint

    Domain->>WHL: InvoiceFinalized / PaymentFailed / BudgetThresholdReached
    WHL->>PG: INSERT webhook_events ON CONFLICT (organization_id, source_event_id, event_type) DO NOTHING
    WHL->>PG: For matching active endpoints: INSERT webhook_deliveries ON CONFLICT (webhook_event_id, webhook_endpoint_id) DO NOTHING

    loop Scheduled / On-Demand Delivery Poll
        Worker->>PG: TX1: Claim due PENDING/RETRY_SCHEDULED row (FOR UPDATE SKIP LOCKED) -> mark PROCESSING (2m lease)
        Worker->>Sec: Decrypt active/grace secret (AES-256-GCM), build HMAC-SHA256 t=ts,v1=hex, release DB lock
        Worker->>Sec: JIT DNS resolve & SSRF validation (anti-rebinding)
        Worker->>Target: HTTPS POST (X-MeterFlow-*, Redirect.NEVER, connect 3s, read 5s)
        alt HTTP 2xx Response
            Worker->>PG: TX2: INSERT webhook_delivery_attempts (SUCCEEDED) & UPDATE delivery -> SUCCEEDED
        else HTTP 5xx, 429, Timeout, Connection Error (< 7 attempts)
            Worker->>PG: TX2: INSERT attempt & UPDATE delivery -> RETRY_SCHEDULED (60s..86400s or Retry-After)
        else HTTP 4xx, 3xx, SSRF_BLOCKED, or attempt 7 exhausted
            Worker->>PG: TX2: INSERT attempt & UPDATE delivery -> FAILED_PERMANENTLY
        end
    end
```

- **Manual Replay**: Calling `POST /api/v1/customer/webhook-deliveries/{deliveryId}/replay` with an `Idempotency-Key` and mandatory `reason` re-dispatches the **existing** `WebhookDelivery` (`eventId` & `rawPayload` unchanged) signed with the endpoint's current `ACTIVE` secret, and appends immutable `webhook_delivery_attempts` (`MANUAL_REPLAY`), `webhook_replay_records`, and `audit_logs` records.
