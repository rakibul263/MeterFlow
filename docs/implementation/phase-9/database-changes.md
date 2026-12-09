# Phase 9 Database Schema & Migration Changes

Migration [V9__init_live_spend_and_budgets.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V9__init_live_spend_and_budgets.sql) introduces `4` tables without duplicating raw `usage_events` or mutating finalized `invoices`.

```mermaid
erDiagram
    CUSTOMER_BUDGETS ||--o{ BUDGET_THRESHOLD_ALERTS : generates
    BUDGET_THRESHOLD_ALERTS ||--o| NOTIFICATIONS : notifies
    CUSTOMER_BUDGETS {
        uuid id PK
        uuid organization_id
        uuid customer_id
        uuid subscription_id
        uuid metric_id
        varchar scope
        numeric budget_amount
        varchar currency
        varchar status
        bigint version
    }
    SPEND_ESTIMATES {
        uuid id PK
        uuid organization_id
        uuid customer_id
        uuid subscription_id
        uuid subscription_period_id
        numeric estimated_pre_tax_amount
        numeric estimated_tax_amount
        numeric estimated_amount_due
        boolean needs_refresh
        timestamptz last_calculated_at
        bigint version
    }
    BUDGET_THRESHOLD_ALERTS {
        uuid id PK
        uuid budget_id FK
        varchar billing_period_key
        int threshold_percent
        numeric consumed_amount
        numeric consumption_percent
        timestamptz triggered_at
    }
    NOTIFICATIONS {
        uuid id PK
        uuid organization_id
        uuid source_event_id
        varchar channel
        varchar status
        timestamptz read_at
    }
```

## Key Constraints & Indexes
- `customer_budgets`: `chk_cb_amount_pos (budget_amount > 0)`, `chk_cb_currency ('BDT','USD')`, `uq_cb_org_idem`, `idx_cb_org_cust_active`, `idx_cb_org_sub`.
- `spend_estimates`: `uq_se_sub_period (subscription_id, subscription_period_id)`, `chk_se_window (billing_period_end > billing_period_start)`, `idx_se_org_cust_ts`, `idx_se_due_refresh`. All monetary fields stored as `NUMERIC(19,4)` with `UTC TIMESTAMPTZ`.
- `budget_threshold_alerts`: Durable deduplication `uq_bta_dedup UNIQUE (budget_id, billing_period_key, threshold_percent)`, positive threshold/amount guards, and FK `fk_bta_budget`.
- `notifications`: Idempotent Spring Modulith listener deduplication `uq_notif_org_src_channel UNIQUE (organization_id, source_event_id, channel)`.
