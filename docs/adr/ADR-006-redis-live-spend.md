# ADR-006: Redis Caching Strategy for Live Spend

- **Status**: Provisional (Cache key/TTL design finalized; 1-minute refresh SLA & parity validation pending Phase 9/13)
- **Date**: 2026-12-08
- **Related Requirements**: FR7, QA5, C1

## Context
Customers need live visibility into current-period usage, estimated monetary charges, and budget threshold progress (`50%`, `80%`, `100%`) refreshed **within 1 minute** of usage ingestion, with estimated charges matching final invoices within **1%** for equivalent events while Redis runs inside a strict `256 MB` (`maxmemory 192mb`) container budget.

## Problem
Evaluating complex tiered pricing and aggregations synchronously across every customer portal poll or widget refresh would load PostgreSQL unnecessarily; conversely, making Redis authoritative for live spend or budget alerts risks data loss or duplicate alert notifications upon cache eviction or restart.

## Options Considered
1. **Direct PostgreSQL Computation on Every Portal Poll (No Redis)**:
   - *Rejected*: Repeatedly joining subscriptions, plan versions, aggregations, and tax rules increases DB read CPU during billing runs and violates tech stack baseline.
2. **Redis-Only Counters & Alert State**:
   - *Rejected*: Eviction under `allkeys-lru` or container restart would erase spend estimates or cause duplicate `50%`/`80%`/`100%` alerts (`payment`/`webhook` noise).
3. **Write-Through / Event-Refreshed Redis Cache + Pure Shared Pricing Engine + PostgreSQL Alert Dedup**:

## Decision
Use **Redis as a derived, reconstructible read-through/event-refreshed cache** for `LiveSpendSnapshot`s:
- **Key Structure**: `meterflow:live-spend:{customerId}:{subscriptionId}:{periodId}` storing compact JSON (`estimatedSubtotal`, `estimatedTax`, `estimatedTotal`, `budgetLimit`, `budgetUtilizedPct`, `asOfTimestamp`, `metricSummaries[]`).
- **TTL & Invalidation**: `TTL = 120 seconds`. Event-driven `LiveSpendListener` refreshes the key synchronously upon `UsageAggregatedEvent`, `CustomerBudgetUpdatedEvent`, and `SubscriptionChangedEvent` (`< 5 s` typical latency, safely inside the `<= 60 s` requirement), and evicts/refreshes on plan version migration.
- **Cache-Miss Fallback**: On Redis miss or Redis temporary unavailability, `LiveSpendService` recomputes deterministically from PostgreSQL (`usage_aggregations` + `subscriptions` + `catalogue.PricingEngine`) and repopulates Redis asynchronously.
- **Authoritative Budget Alert Dedup**: `budget_threshold_alerts` in PostgreSQL (`UNIQUE(customer_budget_id, billing_period_id, threshold_pct)`) prevents duplicate 50/80/100% notifications even across Redis flushes.

## Reasons
- Achieves `< 5 ms` portal/API read latency while protecting PostgreSQL during peak billing runs.
- Shares **exact immutable `PricingEngine` logic** without sharing mutable `Invoice` rows, delivering `0%` mathematical drift (exceeding the `<= 1%` target).
- Bounded JSON footprint (`~1 KB` per active subscription -> `10,000` active subscriptions consume `~10 MB` RAM, leaving ample room inside Redis's `192 MB` cap).

## Consequences
- **Positive**: Fast portal UX, fault-tolerant degradation if Redis restarts, mathematically consistent estimates vs invoices, zero duplicate threshold alerts.
- **Negative**: Asynchronous `OutboxUsageProcessor` lag directly determines live-spend freshness (requiring outbox monitoring).

## Trade-offs
- **Cache Freshness vs Database Load**: Refreshing Redis on every single raw usage event would overwhelm `PricingEngine`; instead, refreshing per **aggregated outbox batch** (plus 120s TTL fallback) bounds recalculations while meeting the `< 60 s` freshness SLA.

## Risks
- *Stale estimate after budget or subscription change*:
  - *Mitigation*: Explicit `CustomerBudgetUpdatedEvent` and `SubscriptionChangedEvent` listeners immediately invalidate/recompute the affected Redis key.
- *Redis memory exhaustion*:
  - *Mitigation*: Explicit `TTL = 120s` + `maxmemory-policy allkeys-lru` guarantees Redis never OOM-crashes; PostgreSQL fallback handles cold misses seamlessly.

## Validation Plan
- Phase 9 Testcontainers Redis + PostgreSQL IT testing event ingestion -> async refresh -> Redis hit -> simulated Redis flush -> PostgreSQL fallback -> exact alert single-emission.
- Phase 13 QA5 parity test comparing `LiveSpendResponse` against finalized `InvoiceResponse` for identical usage datasets.

## Measured Evidence Required (Future Phases)
- Phase 9 IT logs proving `< 60 s` (expected `< 5 s`) refresh after ingestion and single alert per threshold across cache evictions.
- Phase 13 parity report confirming `|estimate - finalInvoice| / finalInvoice <= 1%` (target `0%`).
