# Database Entity-Relationship Diagrams (ERD)

To preserve legibility without omitting any financial or operational relationship, MeterFlow's relational schema is organized into **5 domain ER sub-diagrams** plus a **cross-module financial bridge diagram** showing exact foreign-key and logical reference linkages across Spring Modulith boundaries.

> **Modulith Persistence Rule**: Foreign keys across tables inside the same module use standard relational `FOREIGN KEY` constraints; references across module boundaries store immutable `UUID` identifiers (verified via application facades/events, optionally backed by database FKs in the shared PostgreSQL instance where read consistency requires, while cross-module JPA entity associations remain strictly forbidden).

---

## 1. Cross-Module Financial & Billing Lineage Overview

```mermaid
erDiagram
    customers ||--o{ subscriptions : "owns"
    customers ||--o{ usage_events : "generates"
    customers ||--o{ invoices : "billed on"
    customers ||--|| credit_accounts : "holds balance per currency"
    pricing_plan_versions ||--o{ subscriptions : "governs"
    subscriptions ||--o{ subscription_periods : "opens/closes"
    subscription_periods ||--o| invoices : "produces periodic"
    usage_aggregations ||--o{ invoice_line_event_references : "backs"
    usage_adjustments ||--o{ invoice_line_event_references : "adjusts"
    invoices ||--o{ credit_transactions : "settled partially by"
    invoices ||--o{ payments : "collected via"
    invoices ||--o{ credit_notes : "corrected via"
```

---

## 2. Identity & Customer Sub-Schema

```mermaid
erDiagram
    users {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar full_name
        varchar status
        timestamptz created_at
    }
    roles {
        uuid id PK
        varchar name UK
        varchar description
    }
    user_roles {
        uuid user_id PK,FK
        uuid role_id PK,FK
    }
    customer_users {
        uuid id PK
        uuid user_id FK
        uuid customer_id
        boolean primary_contact
        timestamptz created_at
    }
    api_keys {
        uuid id PK
        uuid customer_id
        varchar key_prefix UK
        varchar key_hash
        jsonb scopes
        boolean active
        timestamptz expires_at
    }
    customers {
        uuid id PK
        varchar external_ref UK
        varchar legal_name
        char default_currency
        varchar status
        bigint version
        timestamptz created_at
    }
    customer_billing_profiles {
        uuid id PK
        uuid customer_id UK,FK
        varchar billing_email
        jsonb billing_address
        varchar mock_payment_token
        smallint billing_anchor_day
        integer payment_terms_days
    }
    customer_tax_profiles {
        uuid id PK
        uuid customer_id UK,FK
        varchar tax_region
        varchar tax_identifier
        boolean tax_exempt
        varchar exemption_certificate_ref
    }
    customer_budgets {
        uuid id PK
        uuid customer_id FK
        char currency
        numeric monthly_limit_amount
        boolean alert_50_enabled
        boolean alert_80_enabled
        boolean alert_100_enabled
        boolean active
    }

    users ||--o{ user_roles : "assigned"
    roles ||--o{ user_roles : "grants"
    users ||--o{ customer_users : "linked to"
    customers ||--o{ customer_users : "tenant members"
    customers ||--o{ api_keys : "authenticates ingestion"
    customers ||--|| customer_billing_profiles : "has"
    customers ||--|| customer_tax_profiles : "has"
    customers ||--o{ customer_budgets : "sets"
```

---

## 3. Metering & Aggregation Sub-Schema

```mermaid
erDiagram
    metric_definitions {
        uuid id PK
        varchar code UK
        varchar name
        varchar aggregation_type
        varchar value_property
        varchar unique_key_property
        boolean active
        bigint version
    }
    metric_filters {
        uuid id PK
        uuid metric_definition_id FK
        varchar filter_field
        varchar operator
        jsonb filter_value
    }
    usage_events {
        uuid id PK
        uuid customer_id
        varchar metric_code
        numeric quantity
        timestamptz event_timestamp
        timestamptz received_at
        varchar idempotency_key
        char payload_hash
        jsonb properties
        varchar processing_status
        boolean is_late
        uuid billing_period_id
    }
    usage_aggregations {
        uuid id PK
        uuid customer_id
        uuid metric_definition_id FK
        uuid subscription_id
        uuid billing_period_id
        timestamptz period_start
        timestamptz period_end
        numeric aggregated_value
        bigint event_count
        timestamptz latest_event_timestamp
        uuid latest_event_id
        bigint version
    }
    usage_aggregation_distinct_values {
        uuid aggregation_id PK,FK
        char distinct_key_hash PK
        varchar raw_distinct_value
    }
    usage_adjustments {
        uuid id PK
        uuid usage_event_id FK
        uuid customer_id
        uuid metric_definition_id FK
        uuid subscription_id
        uuid original_period_id
        numeric delta_quantity
        varchar status
        uuid target_invoice_id
        timestamptz created_at
    }
    idempotency_records {
        uuid id PK
        varchar scope_type
        uuid scope_id
        varchar idempotency_key
        char request_hash
        integer response_status
        jsonb response_snapshot
        timestamptz expires_at
    }

    metric_definitions ||--o{ metric_filters : "filtered by"
    metric_definitions ||--o{ usage_aggregations : "materializes"
    usage_aggregations ||--o{ usage_aggregation_distinct_values : "exact unique keys"
    usage_events ||--o| usage_adjustments : "triggers if late <=72h"
    metric_definitions ||--o{ usage_adjustments : "classifies"
```

---

## 4. Catalogue & Subscription Sub-Schema

```mermaid
erDiagram
    pricing_plans {
        uuid id PK
        varchar code UK
        varchar name
        char currency
        boolean active
    }
    pricing_plan_versions {
        uuid id PK
        uuid pricing_plan_id FK
        integer version_number
        varchar status
        varchar billing_cycle
        timestamptz effective_from
        timestamptz published_at
    }
    charge_definitions {
        uuid id PK
        uuid pricing_plan_version_id FK
        varchar charge_type
        varchar metric_code
        varchar display_name
        integer sort_order
        boolean proratable
        boolean taxable
    }
    charge_configurations {
        uuid id PK
        uuid charge_definition_id UK,FK
        numeric unit_price
        bigint package_size
        numeric package_price
        numeric seat_price
        jsonb config_json
    }
    pricing_tiers {
        uuid id PK
        uuid charge_definition_id FK
        integer tier_index
        numeric lower_bound
        numeric upper_bound
        numeric unit_price
        numeric flat_fee
    }
    free_allowances {
        uuid id PK
        uuid charge_definition_id UK,FK
        numeric allowance_units
        boolean rollover_allowed
    }
    minimum_commitments {
        uuid id PK
        uuid pricing_plan_version_id FK
        uuid charge_definition_id FK
        numeric minimum_amount
        char currency
        varchar scope
    }
    trial_configurations {
        uuid id PK
        uuid pricing_plan_version_id UK,FK
        integer trial_days
        boolean auto_convert_to_paid
        boolean trial_usage_included
    }
    tax_rules {
        uuid id PK
        varchar tax_region
        varchar tax_type
        numeric rate_percent
        timestamptz effective_from
        timestamptz effective_to
        boolean active
    }
    subscriptions {
        uuid id PK
        uuid customer_id
        uuid pricing_plan_version_id FK
        char currency
        varchar status
        integer seat_count
        timestamptz current_period_start
        timestamptz current_period_end
        timestamptz trial_ends_at
        boolean cancel_at_period_end
        bigint version
    }
    subscription_items {
        uuid id PK
        uuid subscription_id FK
        uuid charge_definition_id
        integer quantity
        numeric override_unit_price
        timestamptz active_from
        timestamptz active_to
    }
    subscription_periods {
        uuid id PK
        uuid subscription_id FK
        uuid pricing_plan_version_id
        timestamptz period_start
        timestamptz period_end
        timestamptz grace_ends_at
        varchar status
    }
    subscription_changes {
        uuid id PK
        uuid subscription_id FK
        varchar change_type
        varchar timing
        uuid from_plan_version_id
        uuid to_plan_version_id
        timestamptz effective_at
        numeric proration_credit_amount
        numeric proration_charge_amount
        varchar status
        varchar idempotency_key
    }
    subscription_history {
        uuid id PK
        uuid subscription_id FK
        varchar from_status
        varchar to_status
        uuid from_plan_version_id
        uuid to_plan_version_id
        varchar reason
        varchar changed_by
        timestamptz changed_at
    }

    pricing_plans ||--o{ pricing_plan_versions : "versions"
    pricing_plan_versions ||--o{ charge_definitions : "defines"
    pricing_plan_versions ||--o{ minimum_commitments : "enforces"
    pricing_plan_versions ||--o| trial_configurations : "offers"
    charge_definitions ||--|| charge_configurations : "parameterized by"
    charge_definitions ||--o{ pricing_tiers : "banded into"
    charge_definitions ||--o| free_allowances : "includes"
    pricing_plan_versions ||--o{ subscriptions : "binds"
    subscriptions ||--o{ subscription_items : "tracks items"
    subscriptions ||--o{ subscription_periods : "cycles through"
    subscriptions ||--o{ subscription_changes : "records changes"
    subscriptions ||--o{ subscription_history : "audits transitions"
```

---

## 5. Invoicing, Payments & Credit Ledger Sub-Schema

```mermaid
erDiagram
    billing_runs {
        uuid id PK
        bigint spring_batch_job_exec_id
        varchar billing_period_key
        timestamptz cutoff_timestamp
        varchar run_mode
        varchar status
        integer total_customers
        integer processed_customers
        integer failed_customers
    }
    billing_periods {
        uuid id PK
        uuid subscription_id
        uuid customer_id
        timestamptz period_start
        timestamptz period_end
        timestamptz grace_ends_at
        varchar status
    }
    billing_run_customers {
        uuid id PK
        uuid billing_run_id FK
        uuid customer_id
        uuid subscription_id
        uuid billing_period_id FK
        integer partition_id
        varchar status
        uuid invoice_id
    }
    invoices {
        uuid id PK
        varchar invoice_number UK
        uuid customer_id
        uuid subscription_id
        uuid billing_period_id FK
        uuid pricing_plan_version_id
        uuid billing_run_id FK
        varchar invoice_type
        char currency
        varchar status
        varchar settlement_status
        numeric subtotal_amount
        numeric tax_amount
        numeric gross_total_amount
        numeric credit_applied_amount
        numeric amount_due
        bigint version
    }
    invoice_lines {
        uuid id PK
        uuid invoice_id FK
        integer line_number
        varchar line_type
        uuid charge_definition_id
        numeric quantity
        numeric free_allowance_deducted
        numeric billable_quantity
        numeric unit_price
        numeric line_amount
        jsonb calculation_breakdown
    }
    invoice_line_event_references {
        uuid id PK
        uuid invoice_line_id FK
        uuid usage_aggregation_id
        uuid usage_adjustment_id
        bigint event_count
        timestamptz first_event_timestamp
        timestamptz last_event_timestamp
        jsonb aggregation_snapshot
    }
    invoice_adjustments {
        uuid id PK
        uuid original_invoice_id FK
        uuid applied_on_invoice_id FK
        varchar adjustment_type
        numeric amount
        char currency
        varchar reason
        varchar status
    }
    credit_notes {
        uuid id PK
        varchar credit_note_number UK
        uuid invoice_id FK
        uuid customer_id
        char currency
        numeric amount
        numeric tax_amount
        numeric total_amount
        varchar reason
        varchar status
    }
    budget_threshold_alerts {
        uuid id PK
        uuid customer_budget_id
        uuid billing_period_id
        integer threshold_pct
        timestamptz triggered_at
    }
    credit_accounts {
        uuid id PK
        uuid customer_id
        char currency
        numeric balance_amount
        bigint version
    }
    credit_transactions {
        uuid id PK
        uuid credit_account_id FK
        uuid customer_id
        varchar transaction_type
        numeric amount
        numeric balance_after
        varchar reference_type
        uuid reference_id
        varchar idempotency_key
        timestamptz created_at
    }
    payments {
        uuid id PK
        uuid invoice_id
        uuid customer_id
        char currency
        numeric amount
        varchar status
        varchar provider_payment_ref
        varchar idempotency_key
        bigint version
    }
    payment_attempts {
        uuid id PK
        uuid payment_id FK
        integer attempt_number
        varchar status
        varchar provider_response_code
        timestamptz attempted_at
    }
    dunning_records {
        uuid id PK
        uuid payment_id FK
        uuid invoice_id
        uuid customer_id
        uuid subscription_id
        varchar state
        integer current_step
        bigint version
    }
    payment_retries {
        uuid id PK
        uuid dunning_record_id FK
        integer retry_day_offset
        timestamptz scheduled_at
        timestamptz executed_at
        varchar status
        uuid attempt_id FK
    }

    billing_runs ||--o{ billing_run_customers : "partitions"
    billing_periods ||--o{ billing_run_customers : "targeted in"
    billing_runs ||--o{ invoices : "generates"
    billing_periods ||--o{ invoices : "billed for"
    invoices ||--o{ invoice_lines : "contains"
    invoice_lines ||--o{ invoice_line_event_references : "traces to"
    invoices ||--o{ invoice_adjustments : "adjusted by"
    invoices ||--o{ credit_notes : "credited via"
    credit_accounts ||--o{ credit_transactions : "ledger entries"
    payments ||--o{ payment_attempts : "executes"
    payments ||--o| dunning_records : "escalates on failure"
    dunning_records ||--o{ payment_retries : "schedules Day 1/3/7"
```

---

## 6. Webhooks, Notifications & Shared Infrastructure Sub-Schema

```mermaid
erDiagram
    webhook_endpoints {
        uuid id PK
        uuid customer_id
        varchar url
        text signing_secret_encrypted
        jsonb subscribed_events
        boolean active
    }
    webhook_events {
        uuid id PK
        varchar event_type
        uuid source_event_id
        uuid customer_id
        jsonb payload
        timestamptz occurred_at
    }
    webhook_deliveries {
        uuid id PK
        uuid webhook_event_id FK
        uuid webhook_endpoint_id FK
        varchar status
        integer attempt_count
        timestamptz next_retry_at
        integer last_http_status
    }
    webhook_attempts {
        uuid id PK
        uuid webhook_delivery_id FK
        integer attempt_number
        varchar trigger_type
        integer http_status
        integer latency_ms
        varchar outcome
        timestamptz attempted_at
    }
    notification_templates {
        uuid id PK
        varchar template_code UK
        varchar channel
        varchar subject_template
        text body_template
    }
    notification_preferences {
        uuid id PK
        uuid customer_id
        varchar event_type
        varchar channel
        boolean enabled
    }
    notifications {
        uuid id PK
        uuid customer_id
        uuid template_id FK
        varchar event_type
        uuid source_event_id
        varchar channel
        varchar status
        timestamptz sent_at
    }
    outbox_events {
        uuid id PK
        varchar aggregate_type
        uuid aggregate_id
        varchar event_type
        jsonb payload
        varchar status
        integer retry_count
        timestamptz next_attempt_at
        timestamptz created_at
    }
    audit_logs {
        uuid id PK
        uuid actor_user_id
        varchar actor_role
        uuid customer_id
        varchar action
        varchar entity_type
        uuid entity_id
        jsonb before_state
        jsonb after_state
        varchar correlation_id
        timestamptz created_at
    }
    event_publication {
        uuid id PK
        timestamptz publication_date
        varchar listener_id
        text serialized_event
        varchar event_type
        timestamptz completion_date
    }

    webhook_events ||--o{ webhook_deliveries : "fanned out to"
    webhook_endpoints ||--o{ webhook_deliveries : "receives"
    webhook_deliveries ||--o{ webhook_attempts : "logs attempts"
    notification_templates ||--o{ notifications : "renders"
```
