# MeterFlow — Payment Notifications and Outbox Events

## 1. Dunning Stage In-App Notifications (`notification`)

[PaymentAndDunningNotificationListener.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/application/PaymentAndDunningNotificationListener.java) consumes Spring Modulith durable events via `@ApplicationModuleListener` and delegates to [NotificationService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/notification/application/NotificationService.java) for deduplicated persistence into `notifications` (`ON CONFLICT (organization_id, source_event_id, channel) DO NOTHING`):

| Domain Event (`payments::api`) | Persisted `notifications.event_type` | Trigger Stage |
|---|---|---|
| `PaymentSucceededEvent` | `PAYMENT_SUCCEEDED` | Payment settlement / review approval / dunning retry recovery |
| `PaymentFailedEvent` | `PAYMENT_FAILED` | Initial failure or failed Day 1 / Day 3 / Day 7 retry |
| `DunningRetryScheduledEvent` | `DUNNING_RETRY_SCHEDULED` | Creation of Day 1, Day 3, Day 7 schedule |
| `DunningRetryExecutedEvent` | `DUNNING_RETRY_EXECUTED` | Scheduled retry completion |
| `DunningEscalatedEvent` | `DUNNING_ESCALATED` | Escalation to `PAST_DUE` or Day 7 `SUSPENDED` |
| `DunningResolvedEvent` | `DUNNING_RESOLVED` | Recovery or write-off closure |
| `AccountPaymentStatusChangedEvent` | `ACCOUNT_PAYMENT_STATUS_CHANGED` | Standing transition across `ACTIVE`, `PAST_DUE`, `SUSPENDED` |

## 2. Transactional Outbox Contracts (`outbox_events`)

All state transitions enqueue atomic outbox records inside TX2 (deferred webhook HTTP delivery belongs strictly to Phase 11):
- `payment.succeeded`
- `payment.failed`
- `dunning.started`
- `dunning.suspended`
- `dunning.recovered`
- `dunning.written_off`
- `account.payment_status_changed`
