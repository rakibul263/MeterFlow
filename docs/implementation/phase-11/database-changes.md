# Phase 11 — Database Changes (`V11__init_webhooks_and_simulation.sql`)

Created new versioned migration [V11__init_webhooks_and_simulation.sql](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/resources/db/migration/V11__init_webhooks_and_simulation.sql) without touching `V1`–`V10`.

## New Tables, Constraints, and Indexes

| Table | Purpose | Key Constraints & Indexes |
|---|---|---|
| `webhook_endpoints` | Tenant/customer webhook destinations | `pk_webhook_endpoints`, `idx_wh_endpoints_org_active` |
| `webhook_endpoint_event_subscriptions` | Event types per endpoint | `uq_wh_sub_ep_type`, `chk_wh_sub_event_type` (`invoice.finalised`, `payment.failed`, `usage.threshold_reached`) |
| `webhook_endpoint_secrets` | Versioned AES-256-GCM secrets | `uq_wh_secret_ep_ver`, partial unique active index `uq_wh_secret_one_active`, `chk_wh_secret_status` |
| `webhook_events` | Immutable canonical payload store | `uq_wh_event_org_src_type (organization_id, source_event_id, event_type)`, JSONB `payload` + verbatim `raw_payload` |
| `webhook_deliveries` | Outbound delivery state & lease | `uq_wh_delivery_event_ep`, `idx_wh_deliveries_due` (partial `PENDING`/`RETRY_SCHEDULED`), `idx_wh_deliveries_stale` (`PROCESSING` lease index) |
| `webhook_delivery_attempts` | Immutable attempt history | `uq_wh_deliv_attempt_num`, `chk_wh_att_trigger` (`AUTOMATIC`, `BACKOFF_RETRY`, `MANUAL_REPLAY`) |
| `webhook_replay_records` | Manual replay audit + idempotency | Partial unique `uq_wh_replay_org_idem`, `idx_wh_replay_deliv_ts` |
| `pricing_simulations` | Historical simulation header | `fk_psim_alt_ver -> pricing_plan_versions(id)`, `chk_psim_window`, `chk_psim_currency` (`BDT`/`USD`), `idx_psim_org_cust_ts`, `idx_psim_org_inv` |
| `pricing_simulation_lines` | Per-metric/bucket variance lines | `fk_psiml_sim` (`ON DELETE CASCADE`), `uq_psiml_sim_num`, `NUMERIC(19,4)` money / `NUMERIC(24,6)` quantities |
