# MeterFlow — Phase 10 Observability and Auditability

## 1. Bounded-Cardinality Micrometer Metrics ([PaymentMetrics](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/PaymentMetrics.java))

| Metric Name | Type | Description |
|---|---|---|
| `meterflow.payment.initiated` | `Counter` | Total payment attempts initiated |
| `meterflow.payment.succeeded` | `Counter` | Total payments settled cleanly |
| `meterflow.payment.failed` | `Counter` | Total failed payment attempts |
| `meterflow.payment.requires_review` | `Counter` | Total timeout/uncertain attempts flagged `REQUIRES_REVIEW` |
| `meterflow.payment.execution.duration` | `Timer` | End-to-end duration across preparation, gateway call, and completion |
| `meterflow.dunning.started` | `Counter` | Dunning workflows created upon initial failure |
| `meterflow.dunning.retry.executed` | `Counter` | Scheduled Day 1 / Day 3 / Day 7 retry attempts executed |
| `meterflow.dunning.recovered` | `Counter` | Dunning records recovered via payment or credits |
| `meterflow.dunning.suspended` | `Counter` | Accounts suspended after Day 7 retry exhaustion |
| `meterflow.account.reactivated` | `Counter` | Customer payment accounts reactivated to `ACTIVE` |

## 2. Immutable Financial & Security Audit Trails

- **Attempt Log (`payment_attempts`)**: Sequential append-only record of every gateway call, duration, sanitized metadata, and trigger source (`INITIAL`, `MANUAL`, `DUNNING_DAY_1`, `DUNNING_DAY_3`, `DUNNING_DAY_7`, `MANUAL_REVIEW_RESOLUTION`).
- **Dunning History (`dunning_history`)**: Appends `DUNNING_STARTED`, `RETRY_SCHEDULED`, `RETRY_CLAIMED`, `RETRY_SUCCEEDED`, `RETRY_FAILED`, `RETRY_UNCERTAIN`, `RETRY_CANCELLED`, `ESCALATED_TO_SUSPENDED`, `MANUAL_RECOVERY`, `CREDIT_RECOVERY`, `WRITTEN_OFF`.
- **Account Standing History (`customer_payment_status_history`)**: Tracks every `ACTIVE <-> PAST_DUE <-> SUSPENDED` transition with trigger type, actor identity, and dunning reference.
- **Tenant Audit Log (`audit_logs`)**: Correlated security audit events via `AuditRecorder` + `CorrelationIdFilter`.
