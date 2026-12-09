# Database Data Dictionary

This document specifies MeterFlow's complete logical PostgreSQL schema across all 10 domain/infrastructure entity groups. Each table documents its purpose, primary key, core attributes, foreign keys, unique constraints, indexes, relationships, and data retention policy.

> **Global Conventions**:
> - Primary Keys (`id`): `UUID` generated at the application layer using **time-ordered UUIDv7** (maximizing B-tree locality on inserts).
> - Timestamps: All temporal columns use PostgreSQL `TIMESTAMPTZ` normalized strictly to **UTC**.
> - Optimistic Locking: Mutable transactional aggregates carry `version BIGINT NOT NULL DEFAULT 0`.

---

## 1. Identity Module (`identity`)

### `users` (Conceptual: `User`)
1. **Purpose**: Stores platform human user accounts across admins, billing operators, and customer portal users.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `email VARCHAR(255) NOT NULL`, `password_hash VARCHAR(255) NOT NULL`, `full_name VARCHAR(150) NOT NULL`, `status VARCHAR(20) NOT NULL` (`ACTIVE | LOCKED | DISABLED`), `last_login_at TIMESTAMPTZ`, `version BIGINT NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_users_email UNIQUE (email)` (case-insensitive functional unique index `LOWER(email)`).
6. **Indexes**: `idx_users_status (status)`.
7. **Relationships**: `1:N` with `user_roles`; `1:N` with `customer_users`.
8. **Data Retention**: Retained for audit attribution (`audit_logs`); deactivated accounts set `status = 'DISABLED'` rather than hard-deleted.

### `roles` (Conceptual: `Role`)
1. **Purpose**: Defines canonical RBAC roles (`SUPER_ADMIN`, `ADMIN`, `BILLING_OPERATOR`, `CUSTOMER`).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `name VARCHAR(50) NOT NULL`, `description VARCHAR(255)`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_roles_name UNIQUE (name)`.
6. **Indexes**: Covered by PK & unique constraint.
7. **Relationships**: `1:N` with `user_roles`.
8. **Data Retention**: Permanent seed reference data managed via Flyway migrations.

### `user_roles` (Conceptual: `UserRole`)
1. **Purpose**: Join mapping between users and RBAC roles.
2. **Primary Key**: Composite `(user_id, role_id)`.
3. **Important Attributes**: `user_id UUID NOT NULL`, `role_id UUID NOT NULL`, `granted_at TIMESTAMPTZ NOT NULL`, `granted_by UUID`.
4. **Foreign Keys**: `fk_user_roles_user -> users(id)`, `fk_user_roles_role -> roles(id)`.
5. **Unique Constraints**: Composite PK `(user_id, role_id)`.
6. **Indexes**: `idx_user_roles_role_id (role_id)`.
7. **Relationships**: `M:N` bridge between `users` and `roles`.
8. **Data Retention**: Retained while user exists; changes recorded in `audit_logs`.

### `customer_users` (Conceptual: `CustomerUser`)
1. **Purpose**: Binds a `CUSTOMER`-role user to a specific tenant `customer_id` for strict IDOR isolation.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `user_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `primary_contact BOOLEAN NOT NULL DEFAULT FALSE`, `created_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: `fk_customer_users_user -> users(id)` (cross-module `customer_id` validated via `customer.api`).
5. **Unique Constraints**: `uq_customer_users_user_customer UNIQUE (user_id, customer_id)`.
6. **Indexes**: `idx_customer_users_customer_id (customer_id)`.
7. **Relationships**: `N:1` to `users`, logical `N:1` to `customers`.
8. **Data Retention**: Retained alongside user and customer audit lifecycle.

### `api_keys` (Machine Auth Extension)
1. **Purpose**: Stores hashed scoped API keys (`X-API-Key`) for external usage-producing applications.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID` (nullable only for global ingestion/system keys if admin-scoped), `key_prefix VARCHAR(24) NOT NULL`, `key_hash CHAR(64) NOT NULL`, `scopes JSONB NOT NULL`, `active BOOLEAN NOT NULL`, `expires_at TIMESTAMPTZ`, `created_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: Logical `customer_id` to `customers(id)`.
5. **Unique Constraints**: `uq_api_keys_prefix UNIQUE (key_prefix)`.
6. **Indexes**: `idx_api_keys_customer_active (customer_id, active)`.
7. **Relationships**: Logical `N:1` to `customers`.
8. **Data Retention**: Revoked keys set `active = FALSE` and retain revocation metadata for 1+ year security audit.

---

## 2. Customer Module (`customer`)

### `customers` (Conceptual: `Customer`)
1. **Purpose**: Master tenant account owning billing currency, status, and subscription relationships.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `external_ref VARCHAR(100) NOT NULL`, `legal_name VARCHAR(200) NOT NULL`, `default_currency CHAR(3) NOT NULL` (`BDT | USD`), `status VARCHAR(20) NOT NULL` (`ACTIVE | SUSPENDED | CLOSED`), `version BIGINT NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_customers_external_ref UNIQUE (external_ref)`.
6. **Indexes**: `idx_customers_status (status)`.
7. **Relationships**: `1:1` with `customer_billing_profiles`, `1:1` with `customer_tax_profiles`, `1:N` with `customer_budgets`, logical `1:N` with `subscriptions`, `invoices`, `credit_accounts`.
8. **Data Retention**: Never hard-deleted if financial documents (`invoices`, `payments`) exist; closed accounts retain immutable financial history `>= 7 years`.

### `customer_billing_profiles` (Conceptual: `CustomerBillingProfile`)
1. **Purpose**: Billing contact, invoicing preferences, anchor day, and mock payment method token.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `billing_email VARCHAR(255) NOT NULL`, `billing_address JSONB`, `mock_payment_token VARCHAR(120)`, `billing_anchor_day SMALLINT NOT NULL` (`1..28`), `payment_terms_days INTEGER NOT NULL DEFAULT 14`.
4. **Foreign Keys**: `fk_billing_profile_customer -> customers(id)`.
5. **Unique Constraints**: `uq_billing_profile_customer UNIQUE (customer_id)`.
6. **Indexes**: Covered by unique `customer_id`.
7. **Relationships**: `1:1` with `customers`.
8. **Data Retention**: Retained with `customers`.

### `customer_tax_profiles` (Conceptual: `CustomerTaxProfile`)
1. **Purpose**: Stores tax jurisdiction, VAT/BIN/TIN identifier, and tax-exemption status.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `tax_region VARCHAR(40) NOT NULL`, `tax_identifier VARCHAR(80)`, `tax_exempt BOOLEAN NOT NULL DEFAULT FALSE`, `exemption_certificate_ref VARCHAR(120)`.
4. **Foreign Keys**: `fk_tax_profile_customer -> customers(id)`.
5. **Unique Constraints**: `uq_tax_profile_customer UNIQUE (customer_id)`.
6. **Indexes**: `idx_tax_profile_region (tax_region)`.
7. **Relationships**: `1:1` with `customers`.
8. **Data Retention**: Retained with `customers` (invoices also snapshot tax fields directly at finalization).

### `customer_budgets` (Conceptual: `CustomerBudget`)
1. **Purpose**: Customer-configured monthly spending cap and 50%/80%/100% alert toggles.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `currency CHAR(3) NOT NULL`, `monthly_limit_amount NUMERIC(19,4) NOT NULL`, `alert_50_enabled BOOLEAN NOT NULL DEFAULT TRUE`, `alert_80_enabled BOOLEAN NOT NULL DEFAULT TRUE`, `alert_100_enabled BOOLEAN NOT NULL DEFAULT TRUE`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `version BIGINT NOT NULL`.
4. **Foreign Keys**: `fk_customer_budgets_customer -> customers(id)`.
5. **Unique Constraints**: Partial unique index `uq_active_budget_per_customer UNIQUE (customer_id) WHERE active = TRUE`.
6. **Indexes**: `idx_customer_budgets_customer (customer_id)`.
7. **Relationships**: `N:1` with `customers`.
8. **Data Retention**: Historical inactive budgets retained for audit or updated in-place with `audit_logs` trace.

---

## 3. Metering Module (`metering`)

### `metric_definitions` (Conceptual: `MetricDefinition`)
1. **Purpose**: Defines billable usage metric metadata, aggregation algorithm, and property extraction paths.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `code VARCHAR(100) NOT NULL`, `source_metric_code VARCHAR(100) NOT NULL` (allows multiple filtered metrics over one raw event code), `name VARCHAR(150) NOT NULL`, `aggregation_type VARCHAR(20) NOT NULL` (`SUM | COUNT | MAXIMUM | UNIQUE_COUNT | LATEST_VALUE`), `value_property VARCHAR(100)`, `unique_key_property VARCHAR(100)`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `version BIGINT NOT NULL`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_metric_definitions_code UNIQUE (code)`.
6. **Indexes**: `idx_metric_definitions_source_active (source_metric_code, active)`.
7. **Relationships**: `1:N` with `metric_filters`, `1:N` with `usage_aggregations`.
8. **Data Retention**: Referenced metrics are deactivated (`active = FALSE`) rather than deleted so historical invoices preserve references.

### `metric_filters` (Conceptual: `MetricFilter`)
1. **Purpose**: Configurable filter predicates (`region`, `api_endpoint`, `properties.*`) evaluated dynamically without modifying aggregation engine code.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `metric_definition_id UUID NOT NULL`, `filter_field VARCHAR(100) NOT NULL`, `operator VARCHAR(20) NOT NULL` (`EQ | NEQ | IN | NOT_IN | PREFIX | EXISTS`), `filter_value JSONB NOT NULL`.
4. **Foreign Keys**: `fk_metric_filters_metric -> metric_definitions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: None (multiple predicates compose with logical `AND`).
6. **Indexes**: `idx_metric_filters_metric_id (metric_definition_id)`.
7. **Relationships**: `N:1` with `metric_definitions`.
8. **Data Retention**: Lifecycle tied to parent `metric_definitions`.

### `usage_events` (Conceptual: `UsageEvent`)
1. **Purpose**: Immutable append-only raw telemetry ledger supporting batch ingestion, idempotency, late-event auditing, and drill-down traceability.
2. **Primary Key**: `id UUID PK` (UUIDv7).
3. **Important Attributes**: `customer_id UUID NOT NULL`, `metric_code VARCHAR(100) NOT NULL`, `quantity NUMERIC(24,6) NOT NULL`, `event_timestamp TIMESTAMPTZ NOT NULL`, `received_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `idempotency_key VARCHAR(128) NOT NULL`, `payload_hash CHAR(64) NOT NULL`, `properties JSONB NOT NULL DEFAULT '{}'`, `processing_status VARCHAR(30) NOT NULL` (`PENDING | PROCESSED | LATE_ADJUSTMENT | EXPIRED_BEYOND_GRACE | FAILED`), `is_late BOOLEAN NOT NULL DEFAULT FALSE`, `billing_period_id UUID`.
4. **Foreign Keys**: Logical `customer_id`, `billing_period_id`.
5. **Unique Constraints**: **`uq_usage_events_customer_idempotency UNIQUE (customer_id, idempotency_key)`** (Critical Uniqueness Rule #1).
6. **Indexes**:
   - `idx_usage_events_customer_metric_ts (customer_id, metric_code, event_timestamp)` (raw event traceability & audit).
   - Partial `idx_usage_events_pending (received_at) WHERE processing_status = 'PENDING'` (recovery/reconciliation).
7. **Relationships**: `N:1` logical to `customers`; `1:0..1` with `usage_adjustments`.
8. **Data Retention**: Hot operational retention `90–180 days` (monthly time-partitionable in production); cold archive `>= 2–7 years` per financial audit requirements.

### `usage_aggregations` (Conceptual: `UsageAggregation`)
1. **Purpose**: Pre-materialized per-customer, per-metric, per-billing-period rollup enabling O(1) billing reads and sub-minute live spend calculation.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `metric_definition_id UUID NOT NULL`, `subscription_id UUID NOT NULL`, `billing_period_id UUID NOT NULL`, `period_start TIMESTAMPTZ NOT NULL`, `period_end TIMESTAMPTZ NOT NULL`, `aggregated_value NUMERIC(24,6) NOT NULL DEFAULT 0`, `event_count BIGINT NOT NULL DEFAULT 0`, `first_event_timestamp TIMESTAMPTZ`, `last_event_timestamp TIMESTAMPTZ`, `latest_event_timestamp TIMESTAMPTZ`, `latest_event_id UUID`, `version BIGINT NOT NULL DEFAULT 0`.
4. **Foreign Keys**: `fk_usage_agg_metric -> metric_definitions(id)`.
5. **Unique Constraints**: `uq_usage_agg_scope UNIQUE (customer_id, subscription_id, metric_definition_id, billing_period_id)`.
6. **Indexes**: `idx_usage_agg_period_lookup (subscription_id, billing_period_id)`.
7. **Relationships**: `N:1` with `metric_definitions`; `1:N` with `usage_aggregation_distinct_values`.
8. **Data Retention**: Retained permanently (`>= 7 years`) as compact summary supporting finalized invoices and historical plan simulations.

### `usage_aggregation_distinct_values` (Normalization Extension for `UNIQUE_COUNT`)
1. **Purpose**: Guarantees 100% exact `UNIQUE_COUNT` aggregation under at-least-once worker retries and late out-of-order arrivals.
2. **Primary Key**: Composite `(aggregation_id, distinct_key_hash)`.
3. **Important Attributes**: `aggregation_id UUID NOT NULL`, `distinct_key_hash CHAR(64) NOT NULL`, `raw_distinct_value VARCHAR(255) NOT NULL`.
4. **Foreign Keys**: `fk_distinct_agg -> usage_aggregations(id) ON DELETE CASCADE`.
5. **Unique Constraints**: Composite PK `(aggregation_id, distinct_key_hash)`.
6. **Indexes**: Covered by composite PK.
7. **Relationships**: `N:1` with `usage_aggregations`.
8. **Data Retention**: Prunable after `billing_period` grace window closes (`period_end + 90 days`), retaining the exact final count in `usage_aggregations`.

### `usage_adjustments` (Conceptual: `UsageAdjustment`)
1. **Purpose**: Captures usage events arriving within the `72-hour` grace window after period close so they bill transparently on the next invoice.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `usage_event_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `metric_definition_id UUID NOT NULL`, `subscription_id UUID NOT NULL`, `original_period_id UUID NOT NULL`, `delta_quantity NUMERIC(24,6) NOT NULL`, `status VARCHAR(30) NOT NULL` (`PENDING_INVOICE | BILLED | WAIVED`), `target_invoice_id UUID`, `created_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: `fk_usage_adj_event -> usage_events(id)`, `fk_usage_adj_metric -> metric_definitions(id)`.
5. **Unique Constraints**: `uq_usage_adj_event_metric UNIQUE (usage_event_id, metric_definition_id)`.
6. **Indexes**: `idx_usage_adj_pending (customer_id, subscription_id, status) WHERE status = 'PENDING_INVOICE'`.
7. **Relationships**: `N:1` with `usage_events` and `metric_definitions`.
8. **Data Retention**: Permanent financial audit record (`>= 7 years`).

### `idempotency_records` (Conceptual: `IdempotencyRecord`)
1. **Purpose**: Stores HTTP `Idempotency-Key` state for non-telemetry mutating commands (`POST /credits`, `POST /subscriptions`, `POST /payments`) while high-throughput usage telemetry enforces `(customer_id, idempotency_key)` directly on `usage_events` to eliminate double-write overhead.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `scope_type VARCHAR(50) NOT NULL`, `scope_id UUID NOT NULL`, `idempotency_key VARCHAR(128) NOT NULL`, `request_hash CHAR(64) NOT NULL`, `response_status INTEGER NOT NULL`, `response_snapshot JSONB NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `expires_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_idempotency_scope_key UNIQUE (scope_type, scope_id, idempotency_key)`.
6. **Indexes**: `idx_idempotency_expires_at (expires_at)`.
7. **Relationships**: Logical cross-cutting command dedup registry.
8. **Data Retention**: Pruned after `expires_at` (`30 days`) via scheduled cleanup.

---

## 4. Catalogue Module (`catalogue`)

### `pricing_plans` (Conceptual: `PricingPlan`)
1. **Purpose**: Logical commercial product catalog entry owning version series and currency binding.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `code VARCHAR(80) NOT NULL`, `name VARCHAR(150) NOT NULL`, `description TEXT`, `currency CHAR(3) NOT NULL` (`BDT | USD`), `active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_pricing_plans_code UNIQUE (code)`.
6. **Indexes**: `idx_pricing_plans_currency_active (currency, active)`.
7. **Relationships**: `1:N` with `pricing_plan_versions`.
8. **Data Retention**: Never deleted once versions are referenced by subscriptions/invoices.

### `pricing_plan_versions` (Conceptual: `PricingPlanVersion`)
1. **Purpose**: Immutable versioned pricing specification pinned by subscriptions and invoices.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `pricing_plan_id UUID NOT NULL`, `version_number INTEGER NOT NULL`, `status VARCHAR(20) NOT NULL` (`DRAFT | PUBLISHED | DEPRECATED`), `billing_cycle VARCHAR(20) NOT NULL` (`MONTHLY | ANNUAL`), `effective_from TIMESTAMPTZ`, `published_at TIMESTAMPTZ`, `version BIGINT NOT NULL`.
4. **Foreign Keys**: `fk_plan_ver_plan -> pricing_plans(id)`.
5. **Unique Constraints**: `uq_plan_version_num UNIQUE (pricing_plan_id, version_number)`.
6. **Indexes**: `idx_plan_version_status (pricing_plan_id, status)`.
7. **Relationships**: `N:1` with `pricing_plans`, `1:N` with `charge_definitions`, `1:N` with `minimum_commitments`, `1:0..1` with `trial_configurations`.
8. **Data Retention**: Permanent financial definition (`>= 7 years` after last referencing invoice).

### `charge_definitions` (Conceptual: `ChargeDefinition`)
1. **Purpose**: Individual charge component inside a plan version (`FLAT_FEE`, `PER_UNIT`, `GRADUATED_TIER`, `VOLUME_TIER`, `PACKAGE`, `PER_SEAT`, or custom SPI key).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `pricing_plan_version_id UUID NOT NULL`, `charge_type VARCHAR(60) NOT NULL`, `metric_code VARCHAR(100)`, `display_name VARCHAR(150) NOT NULL`, `sort_order INTEGER NOT NULL`, `proratable BOOLEAN NOT NULL DEFAULT FALSE`, `taxable BOOLEAN NOT NULL DEFAULT TRUE`.
4. **Foreign Keys**: `fk_charge_def_plan_ver -> pricing_plan_versions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: `uq_charge_def_order UNIQUE (pricing_plan_version_id, sort_order)`.
6. **Indexes**: `idx_charge_def_plan_ver (pricing_plan_version_id)`.
7. **Relationships**: `N:1` with `pricing_plan_versions`, `1:1` with `charge_configurations`, `1:N` with `pricing_tiers`, `1:0..1` with `free_allowances`.
8. **Data Retention**: Follows parent `pricing_plan_versions` immutability & retention.

### `charge_configurations` (Conceptual: `ChargeConfiguration`)
1. **Purpose**: Stores charge-type-specific scalar parameters and extensible JSONB config for custom calculators.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `charge_definition_id UUID NOT NULL`, `flat_amount NUMERIC(19,4)`, `unit_price NUMERIC(19,6)`, `package_size BIGINT`, `package_price NUMERIC(19,4)`, `seat_price NUMERIC(19,4)`, `config_json JSONB NOT NULL DEFAULT '{}'`.
4. **Foreign Keys**: `fk_charge_cfg_def -> charge_definitions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: `uq_charge_cfg_def UNIQUE (charge_definition_id)`.
6. **Indexes**: Covered by unique FK.
7. **Relationships**: `1:1` with `charge_definitions`.
8. **Data Retention**: Follows parent `pricing_plan_versions`.

### `pricing_tiers` (Conceptual: `PricingTier`)
1. **Purpose**: Ordered tier bands `[lower_bound, upper_bound)` for graduated and volume pricing.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `charge_definition_id UUID NOT NULL`, `tier_index INTEGER NOT NULL`, `lower_bound NUMERIC(24,6) NOT NULL`, `upper_bound NUMERIC(24,6)` (NULL = infinity), `unit_price NUMERIC(19,6) NOT NULL`, `flat_fee NUMERIC(19,4) NOT NULL DEFAULT 0`.
4. **Foreign Keys**: `fk_tiers_charge_def -> charge_definitions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: `uq_pricing_tiers_index UNIQUE (charge_definition_id, tier_index)`.
6. **Indexes**: `idx_pricing_tiers_charge_def (charge_definition_id, tier_index)`.
7. **Relationships**: `N:1` with `charge_definitions`.
8. **Data Retention**: Follows parent `pricing_plan_versions`.

### `free_allowances` (Conceptual: `FreeAllowance`)
1. **Purpose**: Defines included free units deducted prior to billing a usage charge.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `charge_definition_id UUID NOT NULL`, `allowance_units NUMERIC(24,6) NOT NULL`, `rollover_allowed BOOLEAN NOT NULL DEFAULT FALSE`.
4. **Foreign Keys**: `fk_allowance_charge_def -> charge_definitions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: `uq_allowance_charge_def UNIQUE (charge_definition_id)`.
6. **Indexes**: Covered by unique FK.
7. **Relationships**: `1:1` with `charge_definitions`.
8. **Data Retention**: Follows parent `pricing_plan_versions`.

### `minimum_commitments` (Conceptual: `MinimumCommitment`)
1. **Purpose**: Enforces minimum periodic spend at plan or charge level.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `pricing_plan_version_id UUID NOT NULL`, `charge_definition_id UUID` (NULL when `PLAN_LEVEL`), `minimum_amount NUMERIC(19,4) NOT NULL`, `currency CHAR(3) NOT NULL`, `scope VARCHAR(30) NOT NULL` (`PLAN_LEVEL | CHARGE_LEVEL`).
4. **Foreign Keys**: `fk_min_commit_plan_ver -> pricing_plan_versions(id) ON DELETE CASCADE`, `fk_min_commit_charge -> charge_definitions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: Partial unique `uq_min_commit_plan UNIQUE (pricing_plan_version_id) WHERE scope = 'PLAN_LEVEL'`.
6. **Indexes**: `idx_min_commit_plan_ver (pricing_plan_version_id)`.
7. **Relationships**: `N:1` with `pricing_plan_versions`.
8. **Data Retention**: Follows parent `pricing_plan_versions`.

### `tax_rules` (Conceptual: `TaxRule`)
1. **Purpose**: Regional effective-dated VAT/GST/sales tax rates applied when finalizing invoices.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `tax_region VARCHAR(40) NOT NULL`, `name VARCHAR(100) NOT NULL`, `tax_type VARCHAR(30) NOT NULL`, `rate_percent NUMERIC(7,4) NOT NULL`, `effective_from TIMESTAMPTZ NOT NULL`, `effective_to TIMESTAMPTZ`, `active BOOLEAN NOT NULL DEFAULT TRUE`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: None (historically superseded by `effective_from..effective_to` non-overlapping windows).
6. **Indexes**: `idx_tax_rules_region_effective (tax_region, active, effective_from, effective_to)`.
7. **Relationships**: Logical reference from `customer_tax_profiles.tax_region`.
8. **Data Retention**: Permanent regulatory tax history (`>= 7 years`).

---

## 5. Subscription Module (`subscription`)

### `trial_configurations` (Conceptual: `TrialConfiguration`)
1. **Purpose**: Defines free trial length and auto-conversion rules attached to a plan version (owned conceptually by Subscription/Catalogue boundary; housed in `subscription` or `catalogue` with `pricing_plan_version_id` reference — placed in `subscription` or `catalogue` cleanly; here stored with `pricing_plan_version_id` FK in `subscription` so `subscription` owns trial behaviors without circular dependency!).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `pricing_plan_version_id UUID NOT NULL`, `trial_days INTEGER NOT NULL`, `auto_convert_to_paid BOOLEAN NOT NULL DEFAULT TRUE`, `trial_usage_included BOOLEAN NOT NULL DEFAULT TRUE`.
4. **Foreign Keys**: Logical `pricing_plan_version_id`.
5. **Unique Constraints**: `uq_trial_cfg_plan_ver UNIQUE (pricing_plan_version_id)`.
6. **Indexes**: Covered by unique index.
7. **Relationships**: `1:0..1` with `pricing_plan_versions`.
8. **Data Retention**: Permanent alongside plan version history.

### `subscriptions` (Conceptual: `Subscription`)
1. **Purpose**: Customer's commercial agreement pinned to an immutable `PricingPlanVersion` and single currency.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `pricing_plan_version_id UUID NOT NULL`, `currency CHAR(3) NOT NULL`, `status VARCHAR(20) NOT NULL` (`TRIALING | ACTIVE | PAUSED | PAST_DUE | SUSPENDED | CANCELLED | EXPIRED`), `seat_count INTEGER NOT NULL DEFAULT 1`, `current_period_start TIMESTAMPTZ NOT NULL`, `current_period_end TIMESTAMPTZ NOT NULL`, `trial_ends_at TIMESTAMPTZ`, `cancel_at_period_end BOOLEAN NOT NULL DEFAULT FALSE`, `cancelled_at TIMESTAMPTZ`, `paused_at TIMESTAMPTZ`, `version BIGINT NOT NULL`.
4. **Foreign Keys**: Logical `customer_id`, `pricing_plan_version_id`.
5. **Unique Constraints**: Optional policy index if 1 active subscription per customer/plan; allows multiple subscriptions over customer lifetime.
6. **Indexes**: `idx_subscriptions_customer_status (customer_id, status)`, `idx_subscriptions_rollover (status, current_period_end)`.
7. **Relationships**: `1:N` with `subscription_items`, `subscription_periods`, `subscription_changes`, `subscription_history`.
8. **Data Retention**: Permanent (`>= 7 years`) for billing auditability.

### `subscription_items` (Conceptual: `SubscriptionItem`)
1. **Purpose**: Tracks active seat quantities, price overrides, and effective sub-period intervals on a subscription.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `subscription_id UUID NOT NULL`, `charge_definition_id UUID NOT NULL`, `quantity INTEGER NOT NULL DEFAULT 1`, `override_unit_price NUMERIC(19,6)`, `active_from TIMESTAMPTZ NOT NULL`, `active_to TIMESTAMPTZ`.
4. **Foreign Keys**: `fk_sub_items_sub -> subscriptions(id) ON DELETE CASCADE`.
5. **Unique Constraints**: None.
6. **Indexes**: `idx_sub_items_sub_active (subscription_id, active_from, active_to)`.
7. **Relationships**: `N:1` with `subscriptions`.
8. **Data Retention**: Permanent (`>= 7 years`).

### `subscription_periods` (Conceptual: `SubscriptionPeriod`)
1. **Purpose**: Authoritative time-bounded billing window `[period_start, period_end)` and `72h` grace marker for a subscription.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `subscription_id UUID NOT NULL`, `pricing_plan_version_id UUID NOT NULL`, `period_start TIMESTAMPTZ NOT NULL`, `period_end TIMESTAMPTZ NOT NULL`, `grace_ends_at TIMESTAMPTZ NOT NULL`, `status VARCHAR(25) NOT NULL` (`OPEN | CLOSED_IN_GRACE | INVOICED | SETTLED`).
4. **Foreign Keys**: `fk_sub_periods_sub -> subscriptions(id)`.
5. **Unique Constraints**: `uq_sub_period_window UNIQUE (subscription_id, period_start, period_end)`.
6. **Indexes**: `idx_sub_periods_status_end (status, period_end)`.
7. **Relationships**: `N:1` with `subscriptions`.
8. **Data Retention**: Permanent (`>= 7 years`).

### `subscription_changes` (Conceptual: `SubscriptionChange`)
1. **Purpose**: Records immediate and scheduled end-of-period plan/seat modifications plus computed proration credits and charges.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `subscription_id UUID NOT NULL`, `change_type VARCHAR(30) NOT NULL`, `timing VARCHAR(20) NOT NULL` (`IMMEDIATE | END_OF_PERIOD`), `from_plan_version_id UUID`, `to_plan_version_id UUID`, `effective_at TIMESTAMPTZ NOT NULL`, `proration_credit_amount NUMERIC(19,4)`, `proration_charge_amount NUMERIC(19,4)`, `status VARCHAR(20) NOT NULL` (`PENDING | APPLIED | CANCELLED`), `idempotency_key VARCHAR(128)`, `applied_in_invoice_id UUID`.
4. **Foreign Keys**: `fk_sub_changes_sub -> subscriptions(id)`.
5. **Unique Constraints**: Partial unique `uq_sub_change_idem UNIQUE (subscription_id, idempotency_key) WHERE idempotency_key IS NOT NULL`.
6. **Indexes**: `idx_sub_changes_pending (status, effective_at) WHERE status = 'PENDING'`.
7. **Relationships**: `N:1` with `subscriptions`.
8. **Data Retention**: Permanent (`>= 7 years`).

### `subscription_history` (Conceptual: `SubscriptionHistory`)
1. **Purpose**: Immutable append-only state-transition log preserving every status and plan change with actor attribution.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `subscription_id UUID NOT NULL`, `from_status VARCHAR(20)`, `to_status VARCHAR(20) NOT NULL`, `from_plan_version_id UUID`, `to_plan_version_id UUID`, `reason VARCHAR(255)`, `changed_by_actor VARCHAR(120) NOT NULL`, `changed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `snapshot_json JSONB NOT NULL`.
4. **Foreign Keys**: `fk_sub_history_sub -> subscriptions(id)`.
5. **Unique Constraints**: None.
6. **Indexes**: `idx_sub_history_sub_ts (subscription_id, changed_at DESC)`.
7. **Relationships**: `N:1` with `subscriptions`.
8. **Data Retention**: Permanent append-only audit log (`>= 7 years`).

---

## 6. Invoicing Module (`invoicing`)

### `billing_runs` (Conceptual: `BillingRun`)
1. **Purpose**: Tracks each Spring Batch billing execution, snapshot cutoff timestamp, run mode, and aggregate counters.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `spring_batch_job_exec_id BIGINT`, `billing_period_key VARCHAR(40) NOT NULL`, `cutoff_timestamp TIMESTAMPTZ NOT NULL`, `run_mode VARCHAR(20) NOT NULL` (`DRAFT_ONLY | FINALIZE`), `status VARCHAR(25) NOT NULL` (`STARTED | PROCESSING | COMPLETED | PARTIALLY_COMPLETED | FAILED`), `total_customers INTEGER NOT NULL DEFAULT 0`, `processed_customers INTEGER NOT NULL DEFAULT 0`, `failed_customers INTEGER NOT NULL DEFAULT 0`, `started_at TIMESTAMPTZ NOT NULL`, `completed_at TIMESTAMPTZ`, `triggered_by VARCHAR(120) NOT NULL`.
4. **Foreign Keys**: Logical `spring_batch_job_exec_id` to `BATCH_JOB_EXECUTION`.
5. **Unique Constraints**: None (re-runs create distinct `billing_runs` rows or resume existing `id`).
6. **Indexes**: `idx_billing_runs_period_status (billing_period_key, status)`.
7. **Relationships**: `1:N` with `billing_run_customers`, `1:N` with `invoices`.
8. **Data Retention**: Permanent operational & financial execution log (`>= 7 years`).

### `billing_periods` (Conceptual: `BillingPeriod`)
1. **Purpose**: Invoicing module's canonical billing cycle projection synchronized from `SubscriptionPeriod` for billing closure and grace-window tracking.
2. **Primary Key**: `id UUID PK` (matches `subscription_periods.id` for 1:1 traceability).
3. **Important Attributes**: `subscription_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `period_start TIMESTAMPTZ NOT NULL`, `period_end TIMESTAMPTZ NOT NULL`, `grace_ends_at TIMESTAMPTZ NOT NULL`, `status VARCHAR(25) NOT NULL` (`OPEN | GRACE_WINDOW | FINALIZED_CLOSED`).
4. **Foreign Keys**: Logical `subscription_id`, `customer_id`.
5. **Unique Constraints**: `uq_billing_periods_sub_window UNIQUE (subscription_id, period_start, period_end)`.
6. **Indexes**: `idx_billing_periods_status_end (status, period_end)`.
7. **Relationships**: `1:N` with `billing_run_customers`, `1:N` with `invoices`.
8. **Data Retention**: Permanent (`>= 7 years`).

### `billing_run_customers` (Conceptual: `BillingRunCustomer`)
1. **Purpose**: Partitioned work-unit checkpoint table isolating per-customer failures and guaranteeing deterministic Spring Batch restartability.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `billing_run_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `subscription_id UUID NOT NULL`, `billing_period_id UUID NOT NULL`, `partition_id INTEGER NOT NULL`, `status VARCHAR(20) NOT NULL` (`PENDING | SUCCEEDED | FAILED | SKIPPED`), `invoice_id UUID`, `error_code VARCHAR(80)`, `error_message TEXT`, `attempt_count INTEGER NOT NULL DEFAULT 0`.
4. **Foreign Keys**: `fk_brc_run -> billing_runs(id)`, `fk_brc_period -> billing_periods(id)`.
5. **Unique Constraints**: `uq_brc_run_sub_period UNIQUE (billing_run_id, subscription_id, billing_period_id)`.
6. **Indexes**: `idx_brc_partition_status (billing_run_id, partition_id, status)`.
7. **Relationships**: `N:1` with `billing_runs` and `billing_periods`.
8. **Data Retention**: Retained alongside `billing_runs` (`>= 7 years` or 2 years operational retention).

### `invoices` (Conceptual: `Invoice`)
1. **Purpose**: Authoritative financial bill (`DRAFT -> FINALIZED` immutable lifecycle).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `invoice_number VARCHAR(50)`, `customer_id UUID NOT NULL`, `subscription_id UUID NOT NULL`, `billing_period_id UUID NOT NULL`, `pricing_plan_version_id UUID NOT NULL`, `billing_run_id UUID`, `invoice_type VARCHAR(20) NOT NULL` (`PERIODIC | ADJUSTMENT | PRORATION`), `currency CHAR(3) NOT NULL`, `status VARCHAR(20) NOT NULL` (`DRAFT | FINALIZED`), `settlement_status VARCHAR(20) NOT NULL` (`UNPAID | PAID`), `subtotal_amount NUMERIC(19,4) NOT NULL`, `tax_amount NUMERIC(19,4) NOT NULL`, `gross_total_amount NUMERIC(19,4) NOT NULL`, `credit_applied_amount NUMERIC(19,4) NOT NULL DEFAULT 0`, `amount_due NUMERIC(19,4) NOT NULL`, `tax_rate_snapshot NUMERIC(7,4) NOT NULL DEFAULT 0`, `tax_region_snapshot VARCHAR(40)`, `customer_snapshot JSONB NOT NULL`, `issued_at TIMESTAMPTZ`, `due_at TIMESTAMPTZ`, `finalized_at TIMESTAMPTZ`, `version BIGINT NOT NULL DEFAULT 0`.
4. **Foreign Keys**: `fk_invoices_period -> billing_periods(id)`, `fk_invoices_run -> billing_runs(id)`.
5. **Unique Constraints**:
   - `uq_invoices_number UNIQUE (invoice_number)` (assigned at finalization).
   - **`uq_finalized_periodic_invoice UNIQUE (subscription_id, billing_period_id) WHERE invoice_type = 'PERIODIC' AND status = 'FINALIZED'`** (Critical Uniqueness Rule #2; plus operational guard preventing duplicate `PERIODIC` `DRAFT` rows per `(subscription_id, billing_period_id)`).
6. **Indexes**: `idx_invoices_customer_issued (customer_id, issued_at DESC)`, `idx_invoices_status (status, settlement_status)`.
7. **Relationships**: `1:N` with `invoice_lines`, `invoice_adjustments`, `credit_notes`.
8. **Data Retention**: Strictly permanent / immutable (`>= 7–10 years` statutory retention).

### `invoice_lines` (Conceptual: `InvoiceLine`)
1. **Purpose**: Individual rated charge, proration, commitment top-up, or late-adjustment line item with embedded `calculation_breakdown` for 1-call transparency (QA5).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `invoice_id UUID NOT NULL`, `line_number INTEGER NOT NULL`, `line_type VARCHAR(30) NOT NULL`, `charge_definition_id UUID`, `metric_definition_id UUID`, `description VARCHAR(255) NOT NULL`, `quantity NUMERIC(24,6) NOT NULL`, `free_allowance_deducted NUMERIC(24,6) NOT NULL DEFAULT 0`, `billable_quantity NUMERIC(24,6) NOT NULL`, `unit_price NUMERIC(19,6)`, `line_amount NUMERIC(19,4) NOT NULL`, `taxable BOOLEAN NOT NULL DEFAULT TRUE`, `calculation_breakdown JSONB NOT NULL`.
4. **Foreign Keys**: `fk_inv_lines_invoice -> invoices(id) ON DELETE CASCADE`.
5. **Unique Constraints**: `uq_inv_line_num UNIQUE (invoice_id, line_number)`.
6. **Indexes**: `idx_inv_lines_invoice (invoice_id)`.
7. **Relationships**: `N:1` with `invoices`, `1:N` with `invoice_line_event_references`.
8. **Data Retention**: Strictly bound to parent `invoices` (`>= 7–10 years`).

### `invoice_line_event_references` (Conceptual: `InvoiceLineEventReference`)
1. **Purpose**: Links each usage/adjustment `InvoiceLine` to its exact `UsageAggregation` / `UsageAdjustment` snapshot, event count, and timestamp bounds for end-to-end event traceability.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `invoice_line_id UUID NOT NULL`, `usage_aggregation_id UUID`, `usage_adjustment_id UUID`, `event_count BIGINT NOT NULL`, `first_event_timestamp TIMESTAMPTZ`, `last_event_timestamp TIMESTAMPTZ`, `aggregation_snapshot JSONB NOT NULL`.
4. **Foreign Keys**: `fk_line_ref_line -> invoice_lines(id) ON DELETE CASCADE`.
5. **Unique Constraints**: None.
6. **Indexes**: `idx_line_ref_line_id (invoice_line_id)`, `idx_line_ref_agg_id (usage_aggregation_id)`.
7. **Relationships**: `N:1` with `invoice_lines`.
8. **Data Retention**: Strictly bound to parent `invoices` (`>= 7–10 years`).

### `invoice_adjustments` (Conceptual: `InvoiceAdjustment`)
1. **Purpose**: Post-finalization dispute debits/credits or manual adjustments linked to an original invoice and applied onto a subsequent invoice.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `original_invoice_id UUID NOT NULL`, `applied_on_invoice_id UUID`, `customer_id UUID NOT NULL`, `adjustment_type VARCHAR(30) NOT NULL` (`DISPUTE_CORRECTION | LATE_USAGE | MANUAL_DEBIT | MANUAL_CREDIT`), `amount NUMERIC(19,4) NOT NULL`, `currency CHAR(3) NOT NULL`, `reason TEXT NOT NULL`, `status VARCHAR(20) NOT NULL` (`PENDING | APPLIED | VOIDED`), `created_by VARCHAR(120) NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: `fk_inv_adj_orig -> invoices(id)`, `fk_inv_adj_applied -> invoices(id)`.
5. **Unique Constraints**: None.
6. **Indexes**: `idx_inv_adj_customer_status (customer_id, status)`.
7. **Relationships**: `N:1` with `invoices`.
8. **Data Retention**: Permanent (`>= 7–10 years`).

### `credit_notes` (Conceptual: `CreditNote`)
1. **Purpose**: Formal immutable credit document reversing/reducing disputed charges on a `FINALIZED` invoice and funding the customer's `CreditAccount`.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `credit_note_number VARCHAR(50) NOT NULL`, `invoice_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `currency CHAR(3) NOT NULL`, `amount NUMERIC(19,4) NOT NULL`, `tax_amount NUMERIC(19,4) NOT NULL`, `total_amount NUMERIC(19,4) NOT NULL`, `reason TEXT NOT NULL`, `status VARCHAR(20) NOT NULL` (`ISSUED | VOIDED`), `issued_at TIMESTAMPTZ NOT NULL`, `issued_by VARCHAR(120) NOT NULL`.
4. **Foreign Keys**: `fk_credit_notes_invoice -> invoices(id)`.
5. **Unique Constraints**: `uq_credit_notes_number UNIQUE (credit_note_number)`.
6. **Indexes**: `idx_credit_notes_invoice (invoice_id)`, `idx_credit_notes_customer (customer_id)`.
7. **Relationships**: `N:1` with `invoices`.
8. **Data Retention**: Permanent statutory financial document (`>= 7–10 years`).

### `budget_threshold_alerts` (Live Spend Alert Deduplication)
1. **Purpose**: Guarantees 50%, 80%, and 100% budget alerts fire at most once per `(customer_budget_id, billing_period_id, threshold_pct)` regardless of Redis eviction or worker restarts.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_budget_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `billing_period_id UUID NOT NULL`, `threshold_pct INTEGER NOT NULL` (`50 | 80 | 100`), `estimated_amount NUMERIC(19,4) NOT NULL`, `triggered_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: None (cross-module UUIDs).
5. **Unique Constraints**: `uq_budget_alert_once UNIQUE (customer_budget_id, billing_period_id, threshold_pct)`.
6. **Indexes**: `idx_budget_alerts_customer (customer_id, billing_period_id)`.
7. **Relationships**: Logical `N:1` with `customer_budgets` and `billing_periods`.
8. **Data Retention**: Retained `>= 2 years`.

---

## 7. Payments & Credit Ledger Module (`payments`)

### `credit_accounts` (Conceptual: `CreditAccount`)
1. **Purpose**: Authoritative prepaid & credit balance account per customer and currency.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `currency CHAR(3) NOT NULL`, `balance_amount NUMERIC(19,4) NOT NULL DEFAULT 0`, `version BIGINT NOT NULL DEFAULT 0`, `updated_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: Logical `customer_id`.
5. **Unique Constraints**: `uq_credit_account_customer_currency UNIQUE (customer_id, currency)` + `CHECK (balance_amount >= 0)`.
6. **Indexes**: Covered by unique constraint.
7. **Relationships**: `1:N` with `credit_transactions`.
8. **Data Retention**: Permanent (`>= 7–10 years`).

### `credit_transactions` (Conceptual: `CreditTransaction`)
1. **Purpose**: Append-only immutable ledger recording every debit and credit on a `CreditAccount`.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `credit_account_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `transaction_type VARCHAR(30) NOT NULL` (`PREPAID_TOPUP | INVOICE_APPLICATION | CREDIT_NOTE_GRANT | DISPUTE_CREDIT | EXPIRATION | REVERSAL`), `amount NUMERIC(19,4) NOT NULL` (positive credit, negative debit), `balance_after NUMERIC(19,4) NOT NULL`, `reference_type VARCHAR(30) NOT NULL`, `reference_id UUID NOT NULL`, `idempotency_key VARCHAR(128) NOT NULL`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`.
4. **Foreign Keys**: `fk_credit_tx_account -> credit_accounts(id)`.
5. **Unique Constraints**:
   - **`uq_credit_tx_invoice_operation UNIQUE (reference_type, reference_id, transaction_type)`** (Critical Uniqueness Rule #4 — prevents double credit application to the same invoice or double credit grant for the same credit note!).
   - `uq_credit_tx_account_idempotency UNIQUE (credit_account_id, idempotency_key)`.
6. **Indexes**: `idx_credit_tx_account_ts (credit_account_id, created_at DESC)`.
7. **Relationships**: `N:1` with `credit_accounts`.
8. **Data Retention**: Permanent immutable financial ledger (`>= 7–10 years`).

### `payments` (Conceptual: `Payment`)
1. **Purpose**: Tracks collection state for a finalized invoice (`amount_due > 0`).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `invoice_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `currency CHAR(3) NOT NULL`, `amount NUMERIC(19,4) NOT NULL`, `status VARCHAR(20) NOT NULL` (`PENDING | PROCESSING | SUCCEEDED | FAILED | CANCELLED`), `provider_name VARCHAR(40) NOT NULL DEFAULT 'MOCK_PROVIDER'`, `provider_payment_ref VARCHAR(120)`, `idempotency_key VARCHAR(128) NOT NULL`, `version BIGINT NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `settled_at TIMESTAMPTZ`.
4. **Foreign Keys**: Logical `invoice_id`, `customer_id`.
5. **Unique Constraints**: `uq_payments_invoice UNIQUE (invoice_id)` (one active payment receivable per invoice, with multiple attempts logged in `payment_attempts`).
6. **Indexes**: `idx_payments_customer_status (customer_id, status)`.
7. **Relationships**: `1:N` with `payment_attempts`, `1:0..1` with `dunning_records`.
8. **Data Retention**: Permanent (`>= 7–10 years`).

### `payment_attempts` (Conceptual: `PaymentAttempt`)
1. **Purpose**: Audit history of every synchronous/dunning/manual gateway call for a `Payment`.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `payment_id UUID NOT NULL`, `attempt_number INTEGER NOT NULL`, `status VARCHAR(20) NOT NULL` (`INITIATED | SUCCEEDED | FAILED`), `provider_response_code VARCHAR(50)`, `provider_message VARCHAR(255)`, `duration_ms INTEGER`, `attempted_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: `fk_pay_attempt_payment -> payments(id)`.
5. **Unique Constraints**: `uq_pay_attempt_num UNIQUE (payment_id, attempt_number)`.
6. **Indexes**: `idx_pay_attempt_payment (payment_id)`.
7. **Relationships**: `N:1` with `payments`.
8. **Data Retention**: Permanent (`>= 7 years`).

### `dunning_records` (Conceptual: `DunningRecord`)
1. **Purpose**: Persistent state tracker for overdue invoice collection (`PAST_DUE -> RETRYING -> SUSPENDED / RECOVERED`).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `payment_id UUID NOT NULL`, `invoice_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `subscription_id UUID NOT NULL`, `state VARCHAR(20) NOT NULL` (`PAST_DUE | RETRYING | SUSPENDED | RECOVERED | WRITTEN_OFF`), `current_step INTEGER NOT NULL DEFAULT 0`, `started_at TIMESTAMPTZ NOT NULL`, `resolved_at TIMESTAMPTZ`, `version BIGINT NOT NULL`.
4. **Foreign Keys**: `fk_dunning_payment -> payments(id)`.
5. **Unique Constraints**: `uq_dunning_payment UNIQUE (payment_id)`.
6. **Indexes**: `idx_dunning_customer_state (customer_id, state)`.
7. **Relationships**: `1:1` with `payments`, `1:N` with `payment_retries`.
8. **Data Retention**: Permanent (`>= 7 years`).

### `payment_retries` (Conceptual: `PaymentRetry`)
1. **Purpose**: Persistent retry schedule rows for Day 1, Day 3, and Day 7 dunning execution.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `dunning_record_id UUID NOT NULL`, `retry_day_offset INTEGER NOT NULL` (`1 | 3 | 7`), `scheduled_at TIMESTAMPTZ NOT NULL`, `executed_at TIMESTAMPTZ`, `status VARCHAR(20) NOT NULL` (`SCHEDULED | EXECUTED | CANCELLED`), `attempt_id UUID`.
4. **Foreign Keys**: `fk_retry_dunning -> dunning_records(id)`, `fk_retry_attempt -> payment_attempts(id)`.
5. **Unique Constraints**: `uq_retry_dunning_day UNIQUE (dunning_record_id, retry_day_offset)`.
6. **Indexes**: Partial `idx_payment_retries_due (scheduled_at) WHERE status = 'SCHEDULED'`.
7. **Relationships**: `N:1` with `dunning_records`.
8. **Data Retention**: Retained with `dunning_records` (`>= 7 years`).

---

## 8. Webhooks Module (`webhook`)

### `webhook_endpoints` (Conceptual: `WebhookEndpoint`)
1. **Purpose**: Registered customer HTTPS callback endpoints with encrypted HMAC-SHA256 secrets and event subscriptions.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `url VARCHAR(500) NOT NULL`, `signing_secret_encrypted TEXT NOT NULL`, `subscribed_events JSONB NOT NULL`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at TIMESTAMPTZ NOT NULL`, `updated_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: Logical `customer_id`.
5. **Unique Constraints**: None (customer may register multiple endpoints).
6. **Indexes**: `idx_wh_endpoints_customer_active (customer_id, active)`.
7. **Relationships**: `1:N` with `webhook_deliveries`.
8. **Data Retention**: Retained while active; soft-deleted or retained `1 year` after removal for delivery log integrity.

### `webhook_events` (Conceptual: `WebhookEvent`)
1. **Purpose**: Immutable canonical webhook payload snapshot derived from internal domain events (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `event_type VARCHAR(60) NOT NULL`, `source_event_id UUID NOT NULL`, `customer_id UUID NOT NULL`, `payload JSONB NOT NULL`, `occurred_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: Logical `customer_id`.
5. **Unique Constraints**: `uq_wh_events_source UNIQUE (source_event_id, event_type)`.
6. **Indexes**: `idx_wh_events_customer_ts (customer_id, occurred_at DESC)`.
7. **Relationships**: `1:N` with `webhook_deliveries`.
8. **Data Retention**: `180–365 days` operational log retention.

### `webhook_deliveries` (Conceptual: `WebhookDelivery`)
1. **Purpose**: Tracks logical delivery state per `(webhook_event_id, webhook_endpoint_id)` across automatic exponential backoff retries and manual replays.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `webhook_event_id UUID NOT NULL`, `webhook_endpoint_id UUID NOT NULL`, `status VARCHAR(25) NOT NULL` (`PENDING | DELIVERING | SUCCEEDED | FAILED_RETRYING | DEAD_LETTER`), `attempt_count INTEGER NOT NULL DEFAULT 0`, `next_retry_at TIMESTAMPTZ`, `last_http_status INTEGER`, `last_error TEXT`, `created_at TIMESTAMPTZ NOT NULL`, `delivered_at TIMESTAMPTZ`.
4. **Foreign Keys**: `fk_wh_deliv_event -> webhook_events(id)`, `fk_wh_deliv_endpoint -> webhook_endpoints(id)`.
5. **Unique Constraints**: **`uq_wh_delivery_event_endpoint UNIQUE (webhook_event_id, webhook_endpoint_id)`** (Critical Uniqueness Rule #3).
6. **Indexes**: Partial `idx_wh_deliv_due (next_retry_at) WHERE status IN ('PENDING', 'FAILED_RETRYING')`.
7. **Relationships**: `N:1` with `webhook_events` and `webhook_endpoints`; `1:N` with `webhook_attempts`.
8. **Data Retention**: `180–365 days`.

### `webhook_attempts` (Conceptual: `WebhookAttempt`)
1. **Purpose**: Immutable per-attempt HTTP dispatch audit log including HMAC signature metadata, status code, response snippet, and latency.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `webhook_delivery_id UUID NOT NULL`, `attempt_number INTEGER NOT NULL`, `trigger_type VARCHAR(20) NOT NULL` (`AUTOMATIC | BACKOFF_RETRY | MANUAL_REPLAY`), `request_headers JSONB NOT NULL`, `signature_header VARCHAR(128) NOT NULL`, `http_status INTEGER`, `response_body_snippet TEXT`, `latency_ms INTEGER`, `outcome VARCHAR(25) NOT NULL` (`SUCCESS | HTTP_ERROR | TIMEOUT | NETWORK_ERROR`), `attempted_at TIMESTAMPTZ NOT NULL`.
4. **Foreign Keys**: `fk_wh_attempts_deliv -> webhook_deliveries(id) ON DELETE CASCADE`.
5. **Unique Constraints**: `uq_wh_attempt_num UNIQUE (webhook_delivery_id, attempt_number)`.
6. **Indexes**: `idx_wh_attempts_deliv (webhook_delivery_id, attempt_number DESC)`.
7. **Relationships**: `N:1` with `webhook_deliveries`.
8. **Data Retention**: `90–180 days`.

---

## 9. Notifications Module (`notification`)

### `notification_templates` (Conceptual: `NotificationTemplate`)
1. **Purpose**: Reusable templated subject/body formats for alerts (`BUDGET_50`, `BUDGET_80`, `BUDGET_100`, `PAYMENT_FAILED`, `INVOICE_FINALIZED`).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `template_code VARCHAR(60) NOT NULL`, `channel VARCHAR(20) NOT NULL`, `subject_template VARCHAR(255) NOT NULL`, `body_template TEXT NOT NULL`, `active BOOLEAN NOT NULL DEFAULT TRUE`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: `uq_notif_template_code_channel UNIQUE (template_code, channel)`.
6. **Indexes**: Covered by unique index.
7. **Relationships**: `1:N` with `notifications`.
8. **Data Retention**: Permanent seed/config table.

### `notification_preferences` (Conceptual: `NotificationPreference`)
1. **Purpose**: Per-customer opt-in/out channel settings per event type.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `event_type VARCHAR(60) NOT NULL`, `channel VARCHAR(20) NOT NULL`, `enabled BOOLEAN NOT NULL DEFAULT TRUE`.
4. **Foreign Keys**: Logical `customer_id`.
5. **Unique Constraints**: `uq_notif_pref_cust_event_chan UNIQUE (customer_id, event_type, channel)`.
6. **Indexes**: `idx_notif_pref_customer (customer_id)`.
7. **Relationships**: Logical `N:1` with `customers`.
8. **Data Retention**: Retained with customer lifecycle.

### `notifications` (Conceptual: `Notification`)
1. **Purpose**: Deduplicated outbound notification record & dispatch log.
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `customer_id UUID NOT NULL`, `template_id UUID`, `event_type VARCHAR(60) NOT NULL`, `source_event_id UUID NOT NULL`, `channel VARCHAR(20) NOT NULL`, `recipient VARCHAR(255) NOT NULL`, `payload JSONB NOT NULL`, `status VARCHAR(20) NOT NULL` (`PENDING | SENT | FAILED | SUPPRESSED`), `sent_at TIMESTAMPTZ`.
4. **Foreign Keys**: `fk_notif_template -> notification_templates(id)`.
5. **Unique Constraints**: `uq_notif_dedup UNIQUE (source_event_id, channel, recipient)`.
6. **Indexes**: `idx_notif_customer_ts (customer_id, sent_at DESC)`.
7. **Relationships**: `N:1` with `notification_templates`.
8. **Data Retention**: `180 days`.

---

## 10. Infrastructure & Audit Tables (`shared`)

### `outbox_events` (Conceptual: `OutboxEvent`)
1. **Purpose**: Durable transactional outbox decoupling high-throughput usage ingestion (and future broker-ready publishing) from asynchronous metric aggregation.
2. **Primary Key**: `id UUID PK` (UUIDv7).
3. **Important Attributes**: `aggregate_type VARCHAR(50) NOT NULL`, `aggregate_id UUID NOT NULL`, `event_type VARCHAR(80) NOT NULL`, `payload JSONB NOT NULL`, `correlation_id VARCHAR(64)`, `status VARCHAR(20) NOT NULL` (`PENDING | PROCESSING | PUBLISHED | DEAD_LETTER`), `retry_count INTEGER NOT NULL DEFAULT 0`, `next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `published_at TIMESTAMPTZ`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: None.
6. **Indexes**: Partial `idx_outbox_pending (next_attempt_at, id) WHERE status = 'PENDING'`.
7. **Relationships**: Decoupled asynchronous message bus table.
8. **Data Retention**: `PUBLISHED` entries pruned after `7 days` via scheduled housekeeping (`DEAD_LETTER` retained `>= 90 days` for triage).

### `event_publication` (Conceptual: `EventPublication` — Spring Modulith Registry)
1. **Purpose**: Spring Modulith's standard JDBC transactional event publication log guaranteeing crash-safe `@ApplicationModuleListener` delivery for domain events (`InvoiceFinalizedEvent`, `UsageAggregatedEvent`, `PaymentFailedEvent`, `DunningEscalatedEvent`, `CreditNoteIssuedEvent`).
2. **Primary Key**: `id UUID PK`.
3. **Important Attributes**: `publication_date TIMESTAMPTZ NOT NULL`, `listener_id VARCHAR(512) NOT NULL`, `serialized_event TEXT NOT NULL`, `event_type VARCHAR(512) NOT NULL`, `completion_date TIMESTAMPTZ`.
4. **Foreign Keys**: None.
5. **Unique Constraints**: PK `(id)`.
6. **Indexes**: `idx_event_pub_incomplete (publication_date) WHERE completion_date IS NULL`.
7. **Relationships**: Managed natively by `spring-modulith-starter-jdbc`.
8. **Data Retention**: Completed publications pruned on a rolling `14-day` schedule via Spring Modulith `CompletedEventPublications`.

### `audit_logs` (Conceptual: `AuditLog`)
1. **Purpose**: Append-only security and financial compliance ledger tracking user/admin mutations across pricing, subscriptions, invoices, credit notes, credits, and webhooks.
2. **Primary Key**: `id UUID PK` (UUIDv7).
3. **Important Attributes**: `actor_user_id UUID`, `actor_role VARCHAR(40) NOT NULL`, `customer_id UUID`, `action VARCHAR(80) NOT NULL`, `entity_type VARCHAR(60) NOT NULL`, `entity_id UUID NOT NULL`, `before_state JSONB`, `after_state JSONB`, `ip_address VARCHAR(45)`, `correlation_id VARCHAR(64)`, `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`.
4. **Foreign Keys**: None (immune to entity deletion).
5. **Unique Constraints**: None.
6. **Indexes**: `idx_audit_entity (entity_type, entity_id, created_at DESC)`, `idx_audit_customer (customer_id, created_at DESC)`.
7. **Relationships**: Cross-cutting immutable audit trail.
8. **Data Retention**: `>= 7 years` (append-only; archived after 1 year to cold storage in production).
